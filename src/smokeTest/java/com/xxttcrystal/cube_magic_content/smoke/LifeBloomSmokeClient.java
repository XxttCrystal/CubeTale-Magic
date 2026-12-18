package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.entity.BloomFlower;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_magic_content.spell.LifeBloomSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageClassification;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.event.SpellEvent;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.ShockwaveRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.ClientSpellState;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellIcons;
import com.xxttcrystal.cube_tale_magic_lib.item.SpellText;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.DamageBranches;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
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
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Only Life Bloom and its new spherical indicator / persistent effect paths. No other spell is cast. */
public final class LifeBloomSmokeClient {
    private static final Vec3 POINT = new Vec3(0.5, -60, 4.5);
    private final List<Map<String, Object>> checks = new CopyOnWriteArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    private final List<Float> damage = new ArrayList<>(), healing = new ArrayList<>();
    private final List<CastEndReason> endings = new ArrayList<>();
    private final String world = "life-bloom-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 300_000_000_000L;
    private volatile boolean connected, done;
    private boolean requested, finished;
    private int index, ticks;
    private ServerPlayer player;
    private Pig enemy, ally, high, outside, corner;
    private BloomFlower flower;
    private BloomFlower orphanFlower;
    private Pig orphanAlly, orphanEnemy;
    private final List<Float> orphanDamage = new ArrayList<>(), orphanHealing = new ArrayList<>();
    private long recoveryDeadline;
    private volatile String probe;
    private int probeTicks;
    private record Step(String name, BooleanSupplier body) {}

    public LifeBloomSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) -> {
            if (event.getSource().getDirectEntity() == flower && event.getEntity() == enemy) {
                damage.add(event.getNewDamage());
                check("pulse " + damage.size() + " uses wood branch",
                        DamageClassification.isInBranch(event.getSource(), DamageBranches.WOOD.getKey()), event.getSource());
            }
            if (event.getSource().getDirectEntity() == orphanFlower && event.getEntity() == orphanEnemy)
                orphanDamage.add(event.getNewDamage());
        });
        NeoForge.EVENT_BUS.addListener((LivingHealEvent event) -> {
            if (event.getEntity() == ally) healing.add(event.getAmount());
            if (event.getEntity() == orphanAlly) orphanHealing.add(event.getAmount());
        });
        NeoForge.EVENT_BUS.addListener((SpellEvent.End event) -> {
            if (event.context().spell() == ContentSpells.LIFE_BLOOM.get()) endings.add(event.reason());
        });
        buildSteps();
    }

    private void once(String name, Runnable action) { steps.add(new Step(name, () -> { action.run(); return true; })); }
    private void waitFor(String name, BooleanSupplier ready) { steps.add(new Step(name, ready)); }
    private void waitTicks(int count) { waitFor("wait " + count, () -> ticks >= count); }
    private void probe(String name) {
        steps.add(new Step("client " + name, () -> { if (ticks == 0) probe = name; return probe == null; }));
    }

    private void buildSteps() {
        once("setup and contract", () -> {
            player.teleportTo(0.5, -60, 0.5);
            player.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            player.serverLevel().getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, player.server);
            player.serverLevel().setDayTime(6000);
            player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
            player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0);
            Mana.set(player, 1000);
            var properties = ContentSpells.LIFE_BLOOM.get().properties();
            check("short chant and damage interrupt", properties.mode() == CastMode.CHANT_RELEASE
                    && properties.chantTicks() == 4 && properties.interrupt().interruptOnDamage(), properties);
            check("wood B levels 1 to 5", properties.primaryElement().equals(ElementTypes.WOOD.getKey())
                    && properties.rarity() == SpellRarity.B && properties.level() == 1 && properties.maxLevel() == 5, properties);
            check("three charges 3 s interval 15 s recharge", properties.maxCharges() == 3
                    && properties.castIntervalTicks() == 60 && properties.cooldownTicks() == 300, properties);
            close("level 1 mana 24", properties.manaCost(1), 24);
            close("level 5 mana 60", properties.manaCost(5), 60);
            var rule = ContentSpells.LIFE_BLOOM.get().targetRule();
            check("book spell, indicators only while chanting", !properties.noBook() && !ContentSpells.LIFE_BLOOM.get().previewIndicators()
                    && rule.indicators().size() == 2 && rule.indicators().get(0).shape() == SpellIndicator.Shape.SPHERE
                    && rule.indicators().get(0).radius() == 6 && rule.indicators().get(1).shape() == SpellIndicator.Shape.RING
                    && rule.indicators().get(1).anchor() == SpellIndicator.Anchor.CASTER && rule.indicators().get(1).radius() == 16, rule);
            check("ground targeting", rule.targeting().ground() && rule.targeting().kind() == SpellTarget.Kind.POSITION, rule.targeting());
            groundChecks();
            var entry = SpellStudy.server().entry(ContentSpells.LIFE_BLOOM.getId()).orElseThrow();
            check("natural affinity and missile prerequisite", entry.parents().equals(List.of(ContentSpells.MAGIC_MISSILE.getId()))
                    && SpellStudy.server().onPage(ResourceLocation.parse("cube_magic_content:natural_affinity")).stream()
                    .anyMatch(p -> p.entry().spell().equals(ContentSpells.LIFE_BLOOM.getId())), entry);
            check("unvisited lush caves blocks study", !SpellStudy.canLearn(player, ContentSpells.LIFE_BLOOM.getId()), "");
            biome("minecraft:lush_caves");
        });
        waitTicks(25);
        once("biome visit", () -> {
            check("actual lush cave visit unlocks study", SpellStudy.canLearn(player, ContentSpells.LIFE_BLOOM.getId()), "");
            biome("minecraft:plains");
            SpellKnowledge.forget(player, ContentSpells.MAGIC_MISSILE.getId());
            check("missing prerequisite still blocks study", !SpellStudy.canLearn(player, ContentSpells.LIFE_BLOOM.getId()), "");
            SpellKnowledge.learn(player, ContentSpells.MAGIC_MISSILE.getId(), SpellKnowledge.LearnSource.API);
        });
        waitTicks(25);
        once("persistent visit and interrupted cast", () -> {
            check("visit remains complete after leaving biome", SpellStudy.canLearn(player, ContentSpells.LIFE_BLOOM.getId()), "");
            player.getAdvancements().getOrStartProgress(player.server.getAdvancements()
                    .get(ResourceLocation.parse("cube_magic_content:study/life_bloom")));
            var result = cast(POINT, 1, CastSource.API);
            check("cast accepted but not resolved yet", result.succeeded() && SpellCaster.isCasting(player), result);
            check("chant has no initial resource cost", SpellCaster.charges(player, ContentSpells.LIFE_BLOOM).current() == 3
                    && Mana.get(player) == 1000, Mana.get(player));
            player.hurt(player.damageSources().magic(), 1);
            check("damage interrupts short chant", !SpellCaster.isCasting(player) && endings.contains(CastEndReason.INTERRUPTED_DAMAGE), endings);
            check("interruption retains mana and charges", Mana.get(player) == 1000
                    && SpellCaster.charges(player, ContentSpells.LIFE_BLOOM).current() == 3, Mana.get(player));
            check("point beyond 16 rejected", cast(player.getEyePosition().add(0, 0, 16.1), 1, CastSource.API)
                    .failureReason().filter(f -> f == CastFailure.TARGET_OUT_OF_RANGE).isPresent(), "");
            var board = player.serverLevel().getScoreboard();
            var team = board.addPlayerTeam("bloom_allies");
            team.setAllowFriendlyFire(true);
            board.addPlayerToTeam(player.getScoreboardName(), team);
            enemy = pig(POINT.add(0, 0, 2));
            ally = pig(POINT.add(-2, 0, 0));
            ally.setHealth(100);
            board.addPlayerToTeam(ally.getScoreboardName(), team);
            high = pig(POINT.add(0, 5.9, 0));
            outside = pig(POINT.add(0, 6.2, 0));
            corner = pig(POINT.add(5, 0, 5));
            player.setHealth(10);
            check("air point rejected", cast(POINT.add(0, 4, 0), 1, CastSource.API).failureReason()
                    .filter(f -> f == CastFailure.NO_GROUND).isPresent(), "");
            check("ground point accepted", cast(POINT, 1, CastSource.API).succeeded(), POINT);
        });
        waitTicks(6);
        once("first resolve", () -> {
            flower = player.serverLevel().getEntitiesOfClass(BloomFlower.class, player.getBoundingBox().inflate(20))
                    .stream().filter(f -> f.spellLevel() == 1).findFirst().orElseThrow();
            close("resolve spends 24 mana", Mana.get(player), 976);
            var charges = SpellCaster.charges(player, ContentSpells.LIFE_BLOOM);
            check("resolve spends one layer, separate timers", charges.current() == 2 && charges.intervalRemaining() > 50
                    && charges.rechargeRemaining() > 290, charges);
            recoveryDeadline = player.serverLevel().getGameTime() + charges.rechargeRemaining();
            check("interval prevents immediate recast", !cast(POINT, 1, CastSource.API).succeeded(), "");
            check("eight seconds and first pulse at 14 ticks", flower.lifetimeTicks() == 160 && flower.pulseTick(0) == 14
                    && damage.isEmpty(), flower.age());
        });
        waitFor("first pulse", () -> flower.age() >= 15);
        once("first pulse effects", () -> {
            check("first pulse hits once", damage.size() == 1, damage);
            close("level 1 first damage 12", damage.getFirst(), 12);
            close("level 1 first healing 3.75", healing.getFirst(), 3.75);
            close("ally is healed even with team friendly fire enabled", ally.getHealth(), 103.75);
            close("caster is healed instead of hurt", player.getHealth(), 13.75);
            close("sphere reaches upward", high.getHealth(), 988);
            close("above sphere is excluded", outside.getHealth(), 1000);
            close("AABB corner outside sphere is excluded", corner.getHealth(), 1000);
            player.getAttribute(ModAttributes.get("wood_damage_multiplier")).setBaseValue(3);
            player.getAttribute(ModAttributes.get("wood_power")).setBaseValue(9);
        });
        waitFor("second pulse", () -> flower.age() >= 29);
        once("linear decay and fixed snapshot", () -> {
            check("second pulse arrives", damage.size() == 2 && healing.size() == 2, damage);
            close("second damage is 91.25 percent of initial", damage.get(1), 10.95);
            close("second healing is 91.25 percent of initial", healing.get(1), 3.421875);
            var tag = flower.saveWithoutId(new CompoundTag());
            var copy = ContentEntities.BLOOM_FLOWER.get().create(player.serverLevel());
            copy.load(tag);
            check("save retains age and emitted waves", copy.age() == flower.age() && copy.pulsesEmitted() == 2
                    && copy.spellLevel() == 1, tag);
            close("save retains offensive snapshot", copy.offensiveSnapshot().value("wood_damage_multiplier"), 1);
            flower.discard();
            flower = copy;
            player.serverLevel().addFreshEntity(copy);
        });
        waitFor("third pulse", () -> flower.age() >= 43);
        once("loaded pulse continues decay", () -> {
            check("no replay after load", damage.size() == 3, damage);
            close("third damage is 82.5 percent, not multiplicative", damage.get(2), 9.9);
            close("third healing is 82.5 percent", healing.get(2), 3.09375);
        });
        waitFor("next cast ready", () -> SpellCaster.cooldown(player, ContentSpells.LIFE_BLOOM) == 0);
        once("second stored charge", () -> {
            check("spare layer usable while recharge continues", cast(new Vec3(-10, -60, 0.5), 1, CastSource.API).succeeded(), "");
        });
        waitTicks(6);
        once("recharge not reset", () -> {
            var charges = SpellCaster.charges(player, ContentSpells.LIFE_BLOOM);
            check("two charges consumed", charges.current() == 1, charges);
            check("casting preserves first recovery deadline", player.serverLevel().getGameTime() + charges.rechargeRemaining()
                    == recoveryDeadline, charges);
        });
        waitFor("third stored charge ready", () -> SpellCaster.cooldown(player, ContentSpells.LIFE_BLOOM) == 0);
        once("third stored charge", () -> check("third layer can be cast", cast(new Vec3(-10, -60, 0.5), 1, CastSource.API).succeeded(), ""));
        waitTicks(6);
        once("empty pool", () -> check("zero charges blocks a fourth cast", SpellCaster.charges(player, ContentSpells.LIFE_BLOOM).current() == 0
                && !cast(POINT, 1, CastSource.API).succeeded(), ""));
        waitFor("first flower expires", () -> flower.isRemoved());
        once("lifetime and waves", () -> {
            check("removed exactly at 160 ticks", flower.age() == 160, flower.age());
            check("level 1 emits eleven pulses", flower.pulsesEmitted() == 11 && damage.size() == 11, damage.size());
            close("final level 1 pulse retains 12.5 percent", damage.getLast(), 1.5);
        });
        waitFor("one layer recharges", () -> SpellCaster.charges(player, ContentSpells.LIFE_BLOOM).current() >= 1);
        once("sequential recovery", () -> {
            var charge = SpellCaster.charges(player, ContentSpells.LIFE_BLOOM);
            check("15 s recovers one layer and starts the next", charge.current() == 1 && charge.rechargeRemaining() > 290, charge);
            SpellCaster.clearCooldowns(player);
            player.getAttribute(ModAttributes.get("wood_damage_multiplier")).setBaseValue(1);
            player.getAttribute(ModAttributes.get("wood_power")).setBaseValue(1);
            player.teleportTo(0.5, -60, 0.5);
            for (var e : List.of(enemy, ally, high, outside, corner)) e.discard();
            damage.clear(); healing.clear();
            enemy = pig(POINT.add(0, 0, 2));
            ally = pig(POINT.add(-2, 0, 0));
            ally.setHealth(100);
            player.serverLevel().getScoreboard().addPlayerToTeam(ally.getScoreboardName(), player.getTeam());
            check("level 5 cast", cast(POINT, 5, CastSource.API).succeeded(), "");
        });
        waitTicks(6);
        once("level 5 resolve", () -> {
            flower = player.serverLevel().getEntitiesOfClass(BloomFlower.class, player.getBoundingBox().inflate(20))
                    .stream().filter(f -> f.spellLevel() == 5).findFirst().orElseThrow();
            close("all four resolves cost 132 mana", Mana.get(player), 868);
            check("level 5 interval six ticks, 26 pulses", flower.pulseIntervalTicks() == 6 && flower.pulseCount() == 26, flower.pulseCount());
        });
        waitFor("level 5 third pulse", () -> flower.age() >= 19);
        once("level 5 values", () -> {
            close("level 5 first pulse", damage.getFirst(), (5 + 7 * Math.sqrt(5)));
            close("level 5 second pulse", damage.get(1), (5 + 7 * Math.sqrt(5)) * 0.9625);
            close("level 5 third pulse", damage.get(2), (5 + 7 * Math.sqrt(5)) * 0.925);
            close("level 5 first healing", healing.getFirst(), (1.875 * (1 + Math.sqrt(5))));
            close("level 5 second healing", healing.get(1), (1.875 * (1 + Math.sqrt(5))) * 0.9625);
            var originPoint = new Vec3(-10, -60, 0.5);
            var owner = pig(originPoint);
            orphanAlly = pig(originPoint.add(-2, 0, 0)); orphanAlly.setHealth(100);
            orphanEnemy = pig(originPoint.add(2, 0, 0));
            var board = player.serverLevel().getScoreboard();
            var team = board.addPlayerTeam("bloom_orphans");
            board.addPlayerToTeam(owner.getScoreboardName(), team);
            board.addPlayerToTeam(orphanAlly.getScoreboardName(), team);
            owner.getAttribute(ModAttributes.get("wood_damage_multiplier")).setBaseValue(2);
            var context = new SpellCastContext(owner, ContentSpells.LIFE_BLOOM, CastSource.COMMAND, 9192, null, null);
            context.pipelineSetLevel(3);
            orphanFlower = ContentEntities.BLOOM_FLOWER.get().create(player.serverLevel());
            orphanFlower.moveTo(originPoint.x, originPoint.y, originPoint.z, 0, 0);
            orphanFlower.activate(context);
            owner.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            player.serverLevel().addFreshEntity(orphanFlower);
            player.getAbilities().mayfly = true; player.getAbilities().flying = true; player.onUpdateAbilities();
            player.teleportTo(-3, -53, -1);
        });
        probe("flower");
        probe("idle");
        once("real chant with indicators", () -> {
            SpellCaster.clearCooldowns(player);
            player.getAbilities().flying = false;
            player.onUpdateAbilities();
            player.teleportTo(0.5, -60, -6);
            // Hold the 0.2 s chant long enough to look at it; cancelled before it resolves.
            player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(30);
            check("probe chant starts", cast(POINT, 1, CastSource.API).succeeded() && SpellCaster.isCasting(player), "");
        });
        probe("sphere");
        once("end probe chant", () -> {
            SpellCaster.cancel(player);
            player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(1);
        });
        waitTicks(4);
        probe("cleared");
        waitFor("orphan first pulse", () -> orphanFlower.age() >= 11);
        once("orphan snapshot and allies", () -> {
            close("owner absent still uses captured output multiplier", orphanDamage.getFirst(), 2 * (5 + 7 * Math.sqrt(3)));
            close("owner absent still heals its saved team", orphanHealing.getFirst(), (1.875 * (1 + Math.sqrt(3))));
        });
        waitFor("level 5 expiry", () -> flower.isRemoved());
        once("full level 5 lifecycle", () -> {
            check("level 5 emits all 26 pulses", damage.size() == 26 && flower.pulsesEmitted() == 26, damage.size());
            close("last level 5 pulse is 6.25 percent", damage.getLast(), (5 + 7 * Math.sqrt(5)) * 0.0625);
        });
        waitFor("boundary pulse at 160", () -> orphanFlower.isRemoved());
        once("boundary and offline lifecycle", () -> {
            check("level 3 includes final pulse at 160 ticks", orphanFlower.age() == 160 && orphanDamage.size() == 16, orphanDamage.size());
            close("orphan complete healing follows linear decay", orphanAlly.getHealth(), 100 + 8.5 * (1.875 * (1 + Math.sqrt(3))));
            close("orphan full damage follows captured multiplier", orphanEnemy.getHealth(), 1000 - 17 * (5 + 7 * Math.sqrt(3)));
        });
        once("complete", () -> done = true);
    }

    /** Look-ray ground selection on a flat world plus a stone wall: floor, wall side, sky. */
    private void groundChecks() {
        var level = player.serverLevel();
        var spec = ContentSpells.LIFE_BLOOM.get().targetRule().targeting();
        player.teleportTo(0.5, -60, 0.5);
        player.setYRot(0); player.setXRot(60);
        var floor = TargetSelector.acquire(player, spec);
        check("looking down picks the floor", floor.position(level).map(p -> Math.abs(p.y + 60) < 1e-6).orElse(false), floor);
        player.setXRot(-60);
        var sky = TargetSelector.acquire(player, spec);
        check("looking at the sky finds no ground", sky == SpellTarget.NONE
                && TargetSelector.validate(player, spec, sky, false).equals(Optional.of(CastFailure.NO_GROUND)), sky);
        var wall = new net.minecraft.core.BlockPos(0, -58, 10);
        level.setBlockAndUpdate(wall, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
        var side = new net.minecraft.world.phys.BlockHitResult(new Vec3(0.5, -57.5, 10), net.minecraft.core.Direction.NORTH, wall, false);
        var dropped = TargetSelector.groundPoint(level, side, 16);
        check("wall side drops to the floor below", dropped != null && Math.abs(dropped.y + 60) < 1e-6
                && Math.abs(dropped.z - 9.9) < 1e-6, dropped);
        var top = new net.minecraft.world.phys.BlockHitResult(new Vec3(0.5, -57, 10.5), net.minecraft.core.Direction.UP, wall, false);
        check("block top is ground", TargetSelector.groundPoint(level, top, 16) != null
                && TargetSelector.onGround(level, new Vec3(0.5, -57, 10.5)), "");
        level.removeBlock(wall, false);
        player.setXRot(0);
    }

    private CastResult cast(Vec3 point, int level, CastSource source) {
        return SpellCaster.cast(player, ContentSpells.LIFE_BLOOM, source, new SpellTarget.PositionTarget(point), level);
    }

    private Pig pig(Vec3 point) {
        var pig = EntityType.PIG.create(player.serverLevel());
        pig.setNoAi(true); pig.setNoGravity(true);
        pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        pig.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        pig.setHealth(1000); pig.moveTo(point.x, point.y, point.z, 0, 0);
        player.serverLevel().addFreshEntity(pig);
        return pig;
    }

    private void biome(String id) {
        player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(4),
                "fillbiome -4 -64 -4 4 -52 4 " + id);
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!connected || done || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        player = event.getServer().getPlayerList().getPlayers().getFirst();
        if (player.tickCount < 60) return;
        try {
            var step = steps.get(index);
            if (step.body().getAsBoolean()) { index++; ticks = 0; }
            else if (++ticks > 400) throw new AssertionError("Timeout: " + step.name());
        } catch (Throwable error) {
            check("server step " + index, false, error);
            LogUtils.getLogger().error("Life Bloom smoke server", error);
            done = true;
        }
    }

    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return;
        var mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("Client timeout");
            if (!requested && mc.getOverlay() == null && mc.screen != null && (mc.screen instanceof TitleScreen
                    || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true;
                mc.options.pauseOnLostFocus = false; mc.options.onboardAccessibility = false;
                mc.options.hideGui = false; mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.PEACEFUL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT),
                        new WorldOptions(13L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null) return;
            connected = true;
            if ("idle".equals(probe) || "cleared".equals(probe)) {
                check(probe.equals("idle") ? "selected but idle shows no indicator" : "indicator removed after the chant ends", ClientSpellState.markers().stream()
                        .noneMatch(m -> m.entityId() == mc.player.getId()), ClientSpellState.markers());
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                probe = null;
            } else if (probe != null) {
                boolean sphere = probe.equals("sphere");
                mc.player.setYRot(sphere ? 0 : -32.5f);
                mc.player.setXRot(sphere ? 50 : 35);
                if (sphere && probeTicks == 0) mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                if (++probeTicks >= (sphere ? 8 : 4)) {
                    if (sphere) check("chant marker shows both indicators", ClientSpellState.markers().stream()
                            .anyMatch(m -> m.entityId() == mc.player.getId() && m.spell() == ContentSpells.LIFE_BLOOM.get()),
                            ClientSpellState.markers());
                    if (!sphere) {
                        check("flower and waves reach client", !mc.level.getEntitiesOfClass(BloomFlower.class,
                                mc.player.getBoundingBox().inflate(32)).isEmpty() && ShockwaveRenderer.addedCount() > 0, "");
                        check("dedicated flower icon", SpellIcons.texture(ContentSpells.LIFE_BLOOM.get()).getNamespace()
                                .equals("cube_magic_content"), SpellIcons.texture(ContentSpells.LIFE_BLOOM.get()));
                        String description = SpellText.description(ContentSpells.LIFE_BLOOM.get(), SpellText.Values.REGISTERED,
                                mc.player).orElseThrow().getString();
                        check("description resolves all four values", !description.contains("%s") && description.contains("8.75"), description);
                    }
                    try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                        image.writeToFile(mc.gameDirectory.toPath().resolve("life-bloom-" + probe + ".png"));
                    }
                    probe = null; probeTicks = 0;
                }
            }
            if (done) finish(mc);
        } catch (Throwable error) {
            check("client failure", false, error);
            LogUtils.getLogger().error("Life Bloom smoke client", error);
            finish(mc);
        }
    }

    private void close(String name, double actual, double expected) { check(name, Math.abs(actual - expected) < 0.002, actual + " expected " + expected); }
    private void check(String name, boolean ok, Object detail) {
        var result = new LinkedHashMap<String, Object>();
        result.put("name", name); result.put("status", ok ? "passed" : "failed");
        if (!ok) result.put("detail", String.valueOf(detail));
        checks.add(result);
        LogUtils.getLogger().info("Life Bloom {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }

    private void finish(Minecraft mc) {
        finished = true;
        var report = new LinkedHashMap<String, Object>();
        report.put("status", done && checks.stream().allMatch(c -> c.get("status").equals("passed")) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("checks", checks);
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("life-bloom-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("Life Bloom report", error); }
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect(); mc.stop();
    }
}
