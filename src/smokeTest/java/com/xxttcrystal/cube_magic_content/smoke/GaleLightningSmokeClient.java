package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.client.GaleLightningEffects;
import com.xxttcrystal.cube_magic_content.effect.GaleAccelerationEffect;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_magic_content.spell.GaleLightningFormulas;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageClassification;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellClientConfig;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellIcons;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellPreviewClient;
import com.xxttcrystal.cube_tale_magic_lib.item.ManaBraceletItem;
import com.xxttcrystal.cube_tale_magic_lib.item.SpellText;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.*;
import com.xxttcrystal.cube_tale_magic_lib.spell.ActiveSpellSlots;
import com.xxttcrystal.cube_tale_magic_lib.spell.SpellSlots;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellKnowledge;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellStudy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import top.theillusivec4.curios.api.CuriosApi;

/** Focused real-client check of 疾风掣电 only. Does not cast any other registered spell. */
public final class GaleLightningSmokeClient {
    private static final ResourceLocation ID = ResourceLocation.parse("cube_magic_content:gale_lightning");
    private static final ResourceLocation LEARNING = ResourceLocation.parse("cube_magic_content:study/gale_lightning");
    private static final Vec3 START = new Vec3(0.5, -60, 0.5);
    private final List<Map<String, Object>> checks = new CopyOnWriteArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    private final List<Float> hits = new CopyOnWriteArrayList<>();
    private final String world = "gale-lightning-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 300_000_000_000L;
    private volatile boolean connected, done;
    private volatile String probe;
    private boolean requested, finished;
    private int index, ticks, probeTicks;
    private ServerPlayer player;
    private Pig enemy, ally, outside, beyond;
    private double baseSpeed, previousSpeed;
    private long started;
    private Vec3 before, expected, aimedContact;
    private volatile Vec3 clientLanding;
    private volatile float aimedYaw, aimedPitch;
    private record Step(String name, BooleanSupplier body) {}

    public GaleLightningSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) -> {
            if (event.getEntity() != enemy || event.getSource().getEntity() != player) return;
            hits.add(event.getNewDamage());
            check("dash standard hurt event uses lightning branch", DamageClassification.isInBranch(
                    event.getSource(), DamageBranches.LIGHTNING.getKey()), event.getSource());
        });
        buildSteps();
    }

    private Holder.Reference<Spell> spell() { return Spells.REGISTRY.getHolder(ID).orElseThrow(); }
    private Holder.Reference<SpellChain> chain() { return Spells.CHAIN_REGISTRY.getHolder(ID).orElseThrow(); }
    private long now() { return player.serverLevel().getGameTime(); }
    private CastResult cast() { return SpellCaster.castChain(player, chain(), CastSource.API); }
    private void once(String name, Runnable body) { steps.add(new Step(name, () -> { body.run(); return true; })); }
    private void waitFor(String name, BooleanSupplier body) { steps.add(new Step(name, body)); }
    private void waitTicks(int count) { waitFor("wait " + count, () -> ticks >= count); }
    private void probe(String name) { waitFor("client " + name, () -> { if (ticks == 0) probe = name; return probe == null; }); }

    private void buildSteps() {
        once("registration, formulas and fresh study", () -> {
            player.teleportTo(START.x, START.y, START.z);
            player.setNoGravity(true);
            var level = player.serverLevel();
            level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            level.getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, player.server);
            level.setDayTime(6000);
            player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
            player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0);
            Mana.set(player, 1000);
            var props = spell().value().properties();
            check("registered instant self spell with no interrupt or slowdown", props.mode() == CastMode.INSTANT
                    && props.interrupt().equals(SpellInterruptRules.NONE)
                    && spell().value().targetRule().targeting().kind() == SpellTarget.Kind.SELF, props);
            check("lightning A grade levels one to ten", props.primaryElement().equals(ElementTypes.LIGHTNING.getKey())
                    && props.rarity() == SpellRarity.A && props.level() == 1 && props.maxLevel() == 10, props);
            check("twelve second cooldown without charges", props.cooldownTicks() == 240 && props.maxCharges() == 0, props);
            var linked = chain().value();
            check("same spell holder for exactly two segments", linked.nodes().size() == 2 && linked.maxSegments() == 2
                    && linked.nodes().stream().allMatch(n -> n.spell().value() == spell().value()), linked);
            check("fifteen second recast window with no minimum and split cost", !linked.upfrontMana()
                    && linked.node(1).advance() == SpellChain.Advance.MANUAL && linked.node(1).ticks() == 300
                    && linked.node(1).minTicks() == 0 && linked.node(1).next() == SpellChain.END
                    && linked.effectiveCooldown() == 240, linked);
            for (int tier = 1; tier <= 10; tier++) {
                close("level " + tier + " mana formula", props.manaCost(tier), 20 + 4.5 * (tier - 1));
                var env = SpellFormula.Env.of(player, spell().value(), tier);
                close("level " + tier + " dash formula", GaleLightningFormulas.DASH_DISTANCE.evaluate(env), 9 + tier);
            }
            player.getAttribute(ModAttributes.get("wind_power")).setBaseValue(2);
            player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(3);
            player.getAttribute(ModAttributes.get("lightning_power")).setBaseValue(4);
            var env = SpellFormula.Env.of(player, spell().value(), 10);
            close("duration scales with wind and spell power", GaleLightningFormulas.WIND_DURATION.evaluate(env), 18.75);
            close("damage scales with lightning and spell power", GaleLightningFormulas.DAMAGE.evaluate(env), 5.5 * (1 + Math.sqrt(6)));
            powers(1, 1, 1);
            var entry = SpellStudy.server().entry(ID).orElseThrow();
            check("study is loaded on thunder page with fists prerequisite", entry.page().equals(ResourceLocation.parse(
                    "cube_magic_content:thunder_punishment")) && entry.parents().equals(List.of(ContentSpells.THUNDER_RUSH_FISTS.getId()))
                    && entry.requirement().equals(Optional.of(LEARNING)), entry);
            check("fresh player cannot study", !SpellStudy.canLearn(player, ID), "");
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 40, 0));
        });
        waitTicks(3);
        once("speed one is insufficient", () -> {
            var entry = SpellStudy.server().entry(ID).orElseThrow();
            check("speed I does not fulfill speed II achievement", !SpellStudy.requirementDone(player, entry), entry);
            player.removeEffect(MobEffects.MOVEMENT_SPEED);
            player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 40, 1));
        });
        waitTicks(3);
        once("historical speed two and missing prerequisite", () -> {
            player.removeEffect(MobEffects.MOVEMENT_SPEED);
            check("actual speed II grants persistent learning achievement", SpellStudy.requirementDone(player,
                    SpellStudy.server().entry(ID).orElseThrow()), "");
            check("speed II alone cannot bypass prerequisite", !SpellStudy.canLearn(player, ID), "");
            SpellKnowledge.learn(player, ContentSpells.THUNDER_RUSH_FISTS.getId(), SpellKnowledge.LearnSource.API);
            check("both prerequisites allow study after speed II expires", SpellStudy.canLearn(player, ID), "");
            SpellKnowledge.learn(player, ID, 10, SpellKnowledge.LearnSource.API);
            SpellKnowledge.setLevel(player, ID, 1);
            SpellSlots.set(player, 0, Optional.of(ID)); SpellSlots.select(player, 0);
            var bracelet = CuriosApi.getCuriosInventory(player).orElseThrow().getStacksHandler(ManaBraceletItem.SLOT).orElseThrow();
            bracelet.getStacks().setStackInSlot(0, new ItemStack(ModItems.MANA_BRACELET.get()));
            baseSpeed = player.getAttributeValue(Attributes.MOVEMENT_SPEED);
            player.setYRot(0); player.setXRot(0);
            enemy = pig(START.add(0, 0, 3));
            ally = pig(START.add(0, 0, 5));
            outside = pig(START.add(1.4, 0, 4));
            beyond = pig(START.add(0, 0, 12));
            var board = level().getScoreboard(); var team = board.addPlayerTeam("gale_allies");
            team.setAllowFriendlyFire(false); board.addPlayerToTeam(player.getScoreboardName(), team);
            board.addPlayerToTeam(ally.getScoreboardName(), team);
        });
        waitTicks(12);
        probe("availability");
        once("first segment", () -> {
            Mana.set(player, 15);
            check("head readiness refuses less than eighty percent", SpellCaster.chainReadiness(player, chain(),
                    CastSource.API, CastOptions.DEFAULT, false).failureReason().equals(Optional.of(CastFailure.NOT_ENOUGH_MANA)), "");
            Mana.set(player, 16);
            check("head readiness accepts exactly eighty percent", SpellCaster.chainReadiness(player, chain(),
                    CastSource.API, CastOptions.DEFAULT, false).succeeded(), "");
            check("first instant segment succeeds", cast().succeeded() && !SpellCaster.isCasting(player), "");
            started = now();
            close("exactly sixteen mana starts level one first stage", Mana.get(player), 0);
            var effect = player.getEffect(ContentEffects.GALE_ACCELERATION);
            check("fifteen seconds includes acceleration period", effect != null && effect.getDuration() == 300, effect);
            close("first starts at ordinary speed", player.getAttributeValue(Attributes.MOVEMENT_SPEED), baseSpeed);
            check("first waits for second and starts no cooldown", SpellCaster.chainStatus(player).filter(s ->
                    s.node() == 1 && s.segments() == 1 && s.remainingTicks() == 300).isPresent()
                    && SpellCaster.cooldown(player, spell()) == 0 && SpellCaster.chainCooldown(player, chain()) == 0, SpellCaster.chainStatus(player));
            var rejected = cast();
            check("zero mana rejects second stage", rejected.failureReason().equals(Optional.of(CastFailure.NOT_ENOUGH_MANA)), rejected);
            check("second readiness also requires its twenty percent", SpellCaster.chainReadiness(player, chain(),
                    CastSource.API, CastOptions.DEFAULT, false).failureReason().equals(Optional.of(CastFailure.NOT_ENOUGH_MANA)), "");
            check("rejected second retains wind and pending chain", player.hasEffect(ContentEffects.GALE_ACCELERATION)
                    && SpellCaster.chainStatus(player).isPresent() && SpellCaster.chainCooldown(player, chain()) == 0, SpellCaster.chainStatus(player));
            previousSpeed = baseSpeed;
        });
        probe("wind-slow");
        probe("preview-insufficient");
        waitFor("ramp increases every tick", () -> {
            double speed = player.getAttributeValue(Attributes.MOVEMENT_SPEED);
            if (speed <= previousSpeed) throw new AssertionError("Speed did not increase per tick: " + speed + " <= " + previousSpeed);
            previousSpeed = speed;
            return now() - started >= 80;
        });
        once("half ramp", () -> {
            check("half ramp remains between ordinary and maximum", previousSpeed > baseSpeed * 1.5
                    && previousSpeed < baseSpeed * 1.8, previousSpeed);
            close("ramp follows elapsed ticks", previousSpeed,
                    baseSpeed * ContentEffects.GALE_ACCELERATION.get().multiplierAt((int) (now() - started - 1)));
        });
        waitFor("maximum speed", () -> now() - started >= 165);
        once("plateau", () -> close("at eight seconds speed is 2.25x", player.getAttributeValue(Attributes.MOVEMENT_SPEED), baseSpeed * 2.25));
        probe("wind-full");
        once("fund remaining twenty percent", () -> Mana.set(player, 4));
        probe("preview-open");
        once("dash settlement", () -> {
            before = player.position(); expected = SpellMovement.traceToSurface(player, player.getLookAngle(), 10).end();
            check("second succeeds after funding exactly four mana", cast().succeeded(), "");
            close("second pays level one remaining four mana", Mana.get(player), 0);
            close("full level one distance", player.position().distanceTo(before), 10);
            check("actual landing equals safe trace", player.position().distanceTo(expected) < 0.0002, player.position() + " / " + expected);
            check("dash clears wind and completes chain", !player.hasEffect(ContentEffects.GALE_ACCELERATION)
                    && SpellCaster.chainStatus(player).isEmpty(), SpellCaster.chainStatus(player));
            close("dash restores ordinary speed", player.getAttributeValue(Attributes.MOVEMENT_SPEED), baseSpeed);
            check("cooldown begins at chain completion", SpellCaster.chainCooldown(player, chain()) == 240
                    && SpellCaster.cooldown(player, spell()) == 240, SpellCaster.chainCooldown(player, chain()));
            close("crossed enemy receives eleven damage", enemy.getHealth(), 989);
            check("enemy hurt exactly once through standard chain", hits.size() == 1, hits);
            close("team ally excluded", ally.getHealth(), 1000);
            close("outside unexpanded body corridor excluded", outside.getHealth(), 1000);
            close("beyond actual endpoint excluded", beyond.getHealth(), 1000);
        });
        probe("dash");
        waitTicks(20);
        probe("cleared");
        once("three dimensional immediate recast at level ten", () -> {
            discardTargets(); reset(START.add(8, 4, 0), 10);
            player.setYRot(0); player.setXRot(-30);
            check("level ten first succeeds", cast().succeeded(), "");
            close("level ten first stage pays 80%", Mana.get(player), 951.6);
            before = player.position(); expected = SpellMovement.traceToSurface(player, player.getLookAngle(), 19).end();
            check("second is accepted immediately without minimum delay", cast().succeeded(), "");
            close("level ten full three dimensional length", player.position().distanceTo(before), 19);
            close("look elevation changes landing height", player.getY() - before.y, 9.5);
            check("three dimensional landing equals trace", player.position().distanceTo(expected) < 0.0002, player.position());
            close("level ten second stage pays the balance", Mana.get(player), 939.5);
        });
        waitTicks(20);
        once("wall setup", () -> {
            reset(START.add(8, 0, 0), 10); player.setYRot(0); player.setXRot(0);
            for (int x = 6; x <= 10; x++) for (int y = -60; y <= -56; y++)
                level().setBlockAndUpdate(new BlockPos(x, y, 6), Blocks.STONE.defaultBlockState());
            enemy = pig(START.add(8, 0, 3)); beyond = pig(START.add(8, 0, 8)); hits.clear();
            check("wall first succeeds", cast().succeeded(), ""); Mana.set(player, 12.1);
        });
        waitTicks(12);
        probe("preview-wall");
        once("wall dash", () -> {
            before = player.position(); var path = SpellMovement.traceToSurface(player, player.getLookAngle(), 19); expected = path.end();
            check("trace reports wall obstruction", path.blocked() && path.distance() < 6, path);
            check("wall second succeeds", cast().succeeded(), "");
            close("fractional exact-balance dash spends the remaining mana", Mana.get(player), 0);
            check("body stops clear of wall at previewed point", player.position().distanceTo(expected) < 0.0002
                    && player.getBoundingBox().maxZ < 6 && level().noCollision(player), player.position());
            close("enemy before wall receives one hit", enemy.getHealth(), 989);
            check("wall path enemy receives only one standard hurt", hits.size() == 1, hits);
            close("enemy behind wall untouched", beyond.getHealth(), 1000);
        });
        probe("dash-wall");
        waitTicks(20);
        surfaceSteps();
        once("natural expiry setup", () -> {
            discardTargets(); reset(START.add(-8, 0, 0), 1); player.setYRot(0); player.setXRot(0);
            powers(0.1, 1, 1); check("short duration first succeeds", cast().succeeded(), ""); started = now();
            var effect = player.getEffect(ContentEffects.GALE_ACCELERATION);
            check("low strength expires before the chain window closes", effect != null && effect.getDuration() == 249, effect);
            powers(1, 1, 1);
        });
        waitFor("natural acceleration expiry", () -> !player.hasEffect(ContentEffects.GALE_ACCELERATION));
        once("expired boost leaves manual window", () -> {
            close("natural expiry restores native speed", player.getAttributeValue(Attributes.MOVEMENT_SPEED), baseSpeed);
            check("effect expiry keeps chain window open without cooldown", SpellCaster.chainStatus(player).isPresent()
                    && SpellCaster.chainCooldown(player, chain()) == 0, SpellCaster.chainStatus(player));
        });
        waitFor("fifteen second chain timeout", () -> SpellCaster.chainStatus(player).isEmpty());
        once("timeout cooldown", () -> {
            check("window ends after fifteen seconds", now() - started >= 300 && now() - started <= 302, now() - started);
            check("timeout starts twelve second cooldown", SpellCaster.chainCooldown(player, chain()) >= 239
                    && SpellCaster.chainCooldown(player, chain()) <= 240, SpellCaster.chainCooldown(player, chain()));
            close("timeout only charges first eighty percent", Mana.get(player), 984);
            var rejected = cast();
            check("new chain blocked by timeout cooldown", rejected.failureReason().equals(Optional.of(CastFailure.ON_COOLDOWN)), rejected);
        });
        once("split fees respect mana cost multiplier", () -> {
            reset(START.add(-8, 4, 0), 1); player.setXRot(0);
            player.getAttribute(ModAttributes.get("mana_cost_multiplier")).setBaseValue(1.5); Mana.set(player, 24);
            check("scaled first accepts exactly twenty four mana", cast().succeeded() && Mana.get(player) == 0, Mana.get(player));
            var rejected = cast();
            check("scaled second rejects insufficient mana", rejected.failureReason().equals(Optional.of(CastFailure.NOT_ENOUGH_MANA)), rejected);
            Mana.set(player, 6);
            check("scaled second accepts exactly six mana", cast().succeeded() && Mana.get(player) == 0, Mana.get(player));
            player.getAttribute(ModAttributes.get("mana_cost_multiplier")).setBaseValue(1);
        });
        once("ordinary removal", () -> {
            reset(START.add(-8, 0, 0), 1); check("removal first succeeds", cast().succeeded(), "");
        });
        waitTicks(10);
        once("remove effect with vanilla cure", () -> {
            check("removal test actually accelerated", player.getAttributeValue(Attributes.MOVEMENT_SPEED) > baseSpeed, "");
            player.removeAllEffects();
            close("ordinary removal restores base speed", player.getAttributeValue(Attributes.MOVEMENT_SPEED), baseSpeed);
            SpellCaster.cancel(player); player.setNoGravity(false);
        });
        once("complete", () -> done = true);
    }

    /** World collision and actual casts complement the library's isolated geometry checks. */
    private void surfaceSteps() {
        surfaceCase("block", Blocks.STONE.defaultBlockState(), new Vec3(-15.5, -59, 6.5), false, () -> {
            close("top block feet reach its true upper face", player.getY(), -59);
            close("top block keeps aimed horizontal point", player.getZ(), aimedContact.z);
        });
        surfaceCase("slab", Blocks.STONE_SLAB.defaultBlockState(), new Vec3(-15.5, -59.5, 6.5), true, () -> {
            close("bottom slab uses half block collision height", player.getY(), -59.5);
            close("bottom slab keeps aimed horizontal point", player.getZ(), aimedContact.z);
        });
        surfaceCase("stairs", Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH),
                new Vec3(-15.5, -59.5, 6.15), false, () -> {
            close("stairs land on the visible lower tread", player.getY(), -59.5);
            check("stairs upper tread remains outside full body", player.getBoundingBox().maxZ < 6.5, player.getBoundingBox());
        });
        surfaceCase("stairs-tight", Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH),
                new Vec3(-15.5, -59.5, 6.4), false, () -> {
            close("narrow stair tread keeps its own collision height", player.getY(), -59.5);
            check("narrow stair tread adjusts feet clear of the higher step", player.getZ() < 6.2
                    && player.getBoundingBox().maxZ < 6.5, player.getBoundingBox());
        });
        surfaceCase("edge", Blocks.STONE.defaultBlockState(), new Vec3(-15.02, -59, 6.5), false, () -> {
            close("top edge retains the aimed point instead of falling short", player.getX(), aimedContact.x);
            close("top edge lands above support", player.getY(), -59);
        });
        once("surface ceiling setup", () -> {
            prepareSurface(Blocks.STONE.defaultBlockState(), false);
            level().setBlockAndUpdate(new BlockPos(-16, -58, 6), Blocks.STONE.defaultBlockState());
            aimAt(new Vec3(-15.5, -59, 6.5)); startSurfacePreview();
        });
        waitTicks(12); probe("preview-surface-ceiling");
        once("surface ceiling falls back to the farthest safe point", () -> {
            var planar = SpellMovement.trace(player, horizontalLook(), 19);
            var safe = SpellMovement.traceToSurface(player, player.getLookAngle(), 19);
            check("descending fallback no longer stays at the departure point", safe.distance() > 1, safe);
            check("descending fallback uses the direction's horizontal projection",
                    safe.end().distanceTo(planar.end()) < 0.0002, safe.end() + " / " + planar.end());
            check("descending fallback keeps the departure height",
                    Math.abs(safe.end().y - player.getY()) < 0.0002, safe.end());
            before = player.position();
            castSurface("ceiling");
            check("ceiling cast moves the caster instead of blinking in place",
                    player.position().distanceTo(before) > 1 && player.position().distanceTo(safe.end()) < 0.0002,
                    player.position() + " / " + safe.end());
            check("ceiling cast remains before obstructed target",
                    player.getBoundingBox().maxZ < 6 && level().noCollision(player), player.position());
        });
        once("surface out of range setup", () -> {
            prepareSurface(Blocks.AIR.defaultBlockState(), false);
            level().setBlockAndUpdate(new BlockPos(-16, -60, 21), Blocks.STONE.defaultBlockState());
            aimAt(new Vec3(-15.5, -59, 21.5)); startSurfacePreview();
        });
        waitTicks(12); probe("preview-surface-range");
        once("surface out of range falls back to the farthest safe point", () -> {
            var planar = SpellMovement.trace(player, horizontalLook(), 19);
            var safe = SpellMovement.traceToSurface(player, player.getLookAngle(), 19);
            check("unreachable top never extends the maximum range", safe.distance() <= 19.0001, safe);
            check("unreachable top no longer leaves the caster in place", safe.distance() > 18.5, safe);
            check("unreachable top uses the direction's horizontal projection",
                    safe.end().distanceTo(planar.end()) < 0.0002, safe.end() + " / " + planar.end());
            before = player.position(); castSurface("range");
            check("actual out of range dash covers the full nineteen block range",
                    player.position().distanceTo(before) > 18.5
                            && player.position().distanceTo(before) <= 19.0001, player.position());
            check("out of range landing keeps the departure height and stays body clear",
                    Math.abs(player.getY() - before.y) < 0.0002 && level().noCollision(player), player.position());
            level().setBlockAndUpdate(new BlockPos(-16, -60, 21), Blocks.AIR.defaultBlockState());
        });
        once("surface other obstruction setup", () -> {
            prepareSurface(Blocks.STONE.defaultBlockState(), false);
            // Eye ray sees the requested top, but the rising body corridor hits this separate block first.
            level().setBlockAndUpdate(new BlockPos(-16, -60, 3), Blocks.STONE.defaultBlockState());
            aimAt(new Vec3(-15.5, -59, 6.5)); startSurfacePreview();
        });
        waitTicks(12); probe("preview-surface-obstacle");
        once("surface other obstruction stays solid", () -> {
            var planar = SpellMovement.trace(player, horizontalLook(), 19);
            var safe = SpellMovement.traceToSurface(player, player.getLookAngle(), 19);
            check("obstruction fallback does not blink in place", safe.distance() > 1, safe);
            check("obstruction fallback uses the direction's horizontal projection",
                    safe.end().distanceTo(planar.end()) < 0.0002, safe.end() + " / " + planar.end());
            before = player.position();
            castSurface("obstacle");
            check("obstruction fallback moves up to the separate block instead of staying put",
                    player.position().distanceTo(before) > 1 && player.position().distanceTo(before) < 3, player.position());
            check("surface assistance never bypasses a separate obstruction", player.getBoundingBox().maxZ < 3
                    && level().noCollision(player), player.position());
        });
        once("clear surface scene", () -> prepareSurface(Blocks.AIR.defaultBlockState(), false));
    }

    private void surfaceCase(String name, BlockState support, Vec3 aim, boolean elevated, Runnable landingCheck) {
        once("surface " + name + " setup", () -> {
            prepareSurface(support, elevated); aimAt(aim); startSurfacePreview();
        });
        waitTicks(12); probe("preview-surface-" + name);
        once("surface " + name + " dash", () -> {
            castSurface(name); landingCheck.run();
        });
    }

    /** The zero-length fallback retries the aim direction without its vertical component. */
    private Vec3 horizontalLook() {
        Vec3 look = player.getLookAngle();
        return new Vec3(look.x, 0, look.z).normalize();
    }

    private void prepareSurface(BlockState support, boolean elevated) {
        discardTargets();
        for (int x = -18; x <= -13; x++) for (int y = -60; y <= -55; y++) for (int z = 2; z <= 8; z++)
            level().setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
        level().setBlockAndUpdate(new BlockPos(-16, -60, 6), support);
        reset(new Vec3(-15.5, elevated ? -57 : -60, 0.5), 10);
        clientLanding = null;
    }

    private void aimAt(Vec3 point) {
        Vec3 direction = point.subtract(player.getEyePosition());
        aimedYaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
        aimedPitch = (float) -Math.toDegrees(Math.atan2(direction.y, direction.horizontalDistance()));
        player.setYRot(aimedYaw); player.setXRot(aimedPitch);
    }

    private void startSurfacePreview() {
        check("surface first segment succeeds", cast().succeeded(), ""); Mana.set(player, 12.1);
    }

    private void castSurface(String name) {
        // Vanilla view vectors use a trigonometric lookup table; compare against its actual ray contact,
        // rather than the ideal point used to calculate the requested float pitch.
        Vec3 eye = player.getEyePosition();
        aimedContact = level().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(
                19 + eye.distanceTo(player.position()))), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player)).getLocation();
        var path = SpellMovement.traceToSurface(player, player.getLookAngle(), 19);
        check(name + " client landing and server agree before cast", clientLanding != null
                && path.end().distanceTo(clientLanding) < 0.002, path.end() + " / " + clientLanding);
        check(name + " second segment succeeds", cast().succeeded(), "");
        check(name + " actual blink reaches previewed feet position", player.position().distanceTo(path.end()) < 0.0002, player.position() + " / " + path);
        check(name + " destination fits full player body", level().noCollision(player), player.getBoundingBox());
        close(name + " second segment retains twenty percent fee", Mana.get(player), 0);
    }

    private net.minecraft.server.level.ServerLevel level() { return player.serverLevel(); }
    private void powers(double wind, double lightning, double spellPower) {
        player.getAttribute(ModAttributes.get("wind_power")).setBaseValue(wind);
        player.getAttribute(ModAttributes.get("lightning_power")).setBaseValue(lightning);
        player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(spellPower);
    }
    private void reset(Vec3 location, int tier) {
        SpellCaster.cancel(player); SpellCaster.clearCooldowns(player); player.removeAllEffects();
        player.teleportTo(location.x, location.y, location.z); player.setDeltaMovement(Vec3.ZERO);
        SpellKnowledge.setLevel(player, ID, tier); Mana.set(player, 1000); powers(1, 1, 1);
    }
    private void discardTargets() {
        for (var target : List.of(enemy, ally, outside, beyond)) if (target != null) target.discard();
    }
    private Pig pig(Vec3 point) {
        var pig = EntityType.PIG.create(level());
        pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000); pig.setHealth(1000);
        pig.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        pig.setNoAi(true); pig.setNoGravity(true); pig.moveTo(point.x, point.y, point.z, 0, 0);
        level().addFreshEntity(pig); return pig;
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!connected || done || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        player = event.getServer().getPlayerList().getPlayers().getFirst(); if (player.tickCount < 60) return;
        try {
            var step = steps.get(index);
            if (step.body().getAsBoolean()) { index++; ticks = 0; }
            else if (++ticks > 400) throw new AssertionError("Timeout: " + step.name());
        } catch (Throwable error) {
            check("server step " + index, false, error); LogUtils.getLogger().error("Gale Lightning smoke server", error); done = true;
        }
    }
    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return;
        var mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("Client deadline exceeded");
            if (!requested && mc.getOverlay() == null && mc.screen != null && (mc.screen instanceof TitleScreen
                    || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true; mc.options.pauseOnLostFocus = false; mc.options.onboardAccessibility = false;
                mc.options.hideGui = false; mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.PEACEFUL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(23L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null) return;
            connected = true; if (probe != null) clientProbe(mc); if (done) finish(mc);
        } catch (Throwable error) {
            check("client failure", false, error); LogUtils.getLogger().error("Gale Lightning smoke client", error); finish(mc);
        }
    }

    private void clientProbe(Minecraft mc) throws Exception {
        boolean dash = probe.startsWith("dash"), wind = probe.startsWith("wind");
        if (probeTicks == 0) {
            if (dash && collection("BURSTS").isEmpty()) return;
            mc.options.setCameraType(wind ? CameraType.THIRD_PERSON_FRONT : CameraType.FIRST_PERSON);
            if (dash) sideCamera(mc);
            mc.options.hideGui = wind || dash;
            SpellClientConfig.setShowDefaultIndicators(probe.startsWith("preview") || probe.equals("availability"));
        }
        if (!dash) {
            boolean surface = probe.startsWith("preview-surface");
            mc.player.setYRot(surface ? aimedYaw : 0); mc.player.setXRot(surface ? aimedPitch : 0);
        }
        if (++probeTicks < (dash ? 2 : 6)) return;
        if (probe.equals("availability")) {
            close("spell bar uses first stage eighty percent cost", hudManaCost(mc), 16);
            CreativeModeTabs.tryRebuildTabContents(mc.player.connection.enabledFeatures(), true, mc.level.registryAccess());
            var stacks = ModItems.SPELL_TAB.get().getDisplayItems().stream().filter(s -> ModItems.spellOf(s)
                    .filter(h -> h.value() == spell().value()).isPresent()).toList();
            check("creative tab exposes codex and both cores at maximum level", stacks.size() == 3
                    && stacks.stream().allMatch(s -> ModItems.spellLevel(s) == 10), stacks);
            check("creative search includes all three gale spell items", ModItems.SPELL_TAB.get().getSearchTabDisplayItems()
                    .stream().filter(s -> ModItems.spellOf(s).filter(h -> h.value() == spell().value()).isPresent()).count() == 3, "");
            check("dedicated spell and effect textures resolve", mc.getResourceManager().getResource(SpellIcons.texture(spell().value())).isPresent()
                    && mc.getResourceManager().getResource(ResourceLocation.parse("cube_magic_content:textures/mob_effect/gale_acceleration.png")).isPresent(), "");
            check("client receives study tree and selected spell", SpellStudy.client().entry(ID).isPresent()
                    && SpellSlots.get(mc.player).spell(0).equals(Optional.of(ID)), "");
            var description = SpellText.description(spell().value(), SpellText.Values.REGISTERED, mc.player).orElseThrow().getString();
            check("formula description renders without placeholders", !description.contains("%s") && !description.contains("{0}"), description);
        } else if (probe.equals("preview-insufficient")) {
            check("insufficient second stage mana hides landing preview", SpellPreviewClient.current().isEmpty(), "");
            close("spell bar uses second stage twenty percent cost", hudManaCost(mc), 4);
        } else if (probe.startsWith("preview")) {
            var preview = SpellPreviewClient.current().orElseThrow();
            var actual = preview.target().position(mc.level).orElseThrow();
            double range = 9 + SpellCaster.level(mc.player, spell().value());
            var path = SpellMovement.traceToSurface(mc.player, mc.player.getLookAngle(), range);
            check(probe + " uses actual full body landing with second stage cost only", preview.spell() == spell().value()
                    && actual.distanceTo(path.end()) < 0.0002
                    && Math.abs(Mana.get(mc.player) - spell().value().properties().manaCost(SpellCaster.level(mc.player, spell().value())) * 0.2) < 0.001,
                    actual + " / " + path + " mana " + Mana.get(mc.player));
            if (!probe.startsWith("preview-surface"))
                check(probe + " expected collision result", path.blocked() == probe.equals("preview-wall"), path);
            check(probe + " includes a three dimensional path and endpoint ring", preview.spell().targetRule().indicators().stream()
                    .anyMatch(i -> i.shape() == SpellIndicator.Shape.PATH)
                    && preview.spell().targetRule().indicators().stream().anyMatch(i -> i.shape() == SpellIndicator.Shape.RING), preview.spell().targetRule());
            if (probe.startsWith("preview-surface")) clientLanding = actual;
            close(probe + " spell bar agrees with affordable second fee", hudManaCost(mc), Mana.get(mc.player));
        } else if (wind) {
            var modifier = mc.player.getAttribute(Attributes.MOVEMENT_SPEED).getModifier(GaleAccelerationEffect.MODIFIER_ID);
            check(probe + " receives synchronized acceleration", modifier != null
                    && (probe.equals("wind-full") ? Math.abs(modifier.amount() - 1.25) < 0.0002 : modifier.amount() > 0 && modifier.amount() < 0.5), modifier);
            check(probe + " real wind geometry has rendered", !collection("WIND_MOTION").isEmpty(), collection("WIND_MOTION"));
        } else if (dash) {
            var bursts = collection("BURSTS");
            check(probe + " actual dash payload reaches client", !bursts.isEmpty(), bursts);
            if (!bursts.isEmpty()) {
                Object burst = bursts.iterator().next(); var model = burst.getClass().getDeclaredMethod("model"); model.setAccessible(true);
                check(probe + " captures real entity model for afterimages", model.invoke(burst) != null, burst);
            }
        } else if (probe.equals("cleared")) {
            check("dash visuals expire without stale bursts", collection("BURSTS").isEmpty(), collection("BURSTS"));
        }
        try (var shot = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            shot.writeToFile(mc.gameDirectory.toPath().resolve("gale-lightning-" + probe + ".png"));
        }
        mc.setCameraEntity(mc.player);
        mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.hideGui = false;
        probe = null; probeTicks = 0;
    }

    /** Separate side view keeps the full path visible instead of placing the camera against the arrival wall. */
    private void sideCamera(Minecraft mc) throws Exception {
        Object burst = collection("BURSTS").iterator().next();
        var fromMethod = burst.getClass().getDeclaredMethod("from"); fromMethod.setAccessible(true);
        var toMethod = burst.getClass().getDeclaredMethod("to"); toMethod.setAccessible(true);
        Vec3 from = (Vec3) fromMethod.invoke(burst), to = (Vec3) toMethod.invoke(burst);
        Vec3 middle = from.lerp(to, 0.5).add(0, 0.9, 0), eye = middle.add(-8, 2.4, -1);
        Vec3 direction = middle.subtract(eye);
        var observer = EntityType.ARMOR_STAND.create(mc.level);
        observer.moveTo(eye.x, eye.y - observer.getEyeHeight(), eye.z,
                (float) Math.toDegrees(Math.atan2(-direction.x, direction.z)),
                (float) -Math.toDegrees(Math.atan2(direction.y, direction.horizontalDistance())));
        observer.xo = observer.xOld = observer.getX(); observer.yo = observer.yOld = observer.getY();
        observer.zo = observer.zOld = observer.getZ();
        observer.yRotO = observer.getYRot(); observer.xRotO = observer.getXRot();
        mc.setCameraEntity(observer);
    }

    /** Test-only observation avoids adding diagnostics to production render code. */
    private double hudManaCost(Minecraft mc) throws Exception {
        var method = com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellBarHud.class.getDeclaredMethod(
                "manaCost", net.minecraft.world.entity.player.Player.class, ActiveSpellSlots.Entry.class, Spell.class);
        method.setAccessible(true);
        return (double) method.invoke(null, mc.player, ActiveSpellSlots.entry(mc.player, ActiveSpellSlots.selected(mc.player)).orElseThrow(), spell().value());
    }

    /** Test-only observation avoids adding diagnostics to production render code. */
    private Collection<?> collection(String name) throws Exception {
        var field = GaleLightningEffects.class.getDeclaredField(name); field.setAccessible(true); Object value = field.get(null);
        return value instanceof Map<?, ?> map ? map.values() : (Collection<?>) value;
    }
    private void close(String name, double actual, double expected) { check(name, Math.abs(actual - expected) < 0.001,
            actual + " expected " + expected); }
    private void check(String name, boolean ok, Object detail) {
        var result = new LinkedHashMap<String, Object>(); result.put("name", name); result.put("status", ok ? "passed" : "failed");
        if (!ok) result.put("detail", String.valueOf(detail)); checks.add(result);
        LogUtils.getLogger().info("Gale Lightning {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }
    private void finish(Minecraft mc) {
        finished = true;
        var report = new LinkedHashMap<String, Object>();
        report.put("status", done && checks.stream().allMatch(c -> c.get("status").equals("passed")) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("completedSteps", index); report.put("totalSteps", steps.size());
        report.put("checks", checks); report.put("notCovered", List.of("dedicated-server integration", "unrelated spells", "cross-process persistence"));
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("gale-lightning-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("Gale Lightning smoke report", error); }
        if (mc.level != null) mc.level.disconnect(); mc.disconnect(); mc.stop();
    }
}
