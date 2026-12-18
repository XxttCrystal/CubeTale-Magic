package com.xxttcrystal.cube_magic_content.smoke;

import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.entity.WaterRipple;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_magic_content.spell.RippleSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageClassification;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.event.SpellEvent;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellClientConfig;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellIcons;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellPreviewClient;
import com.xxttcrystal.cube_tale_magic_lib.item.ManaBraceletItem;
import com.xxttcrystal.cube_tale_magic_lib.item.SpellText;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.DamageBranches;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModItems;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import com.xxttcrystal.cube_tale_magic_lib.spell.SpellSlots;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellKnowledge;
import com.xxttcrystal.cube_tale_magic_lib.spell.knowledge.SpellStudy;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import top.theillusivec4.curios.api.CuriosApi;

/** Registered-spell extension of the focused ripple client. Never casts unrelated spells. */
final class RippleSpellSmokeClient {
    @FunctionalInterface interface Reporter { void check(String name, boolean ok, Object detail); }
    private static final ResourceLocation ID = ResourceLocation.parse("cube_magic_content:ripple");
    private static final ResourceLocation LEARNING = ResourceLocation.parse("cube_magic_content:study/ripple");
    private static final Vec3 START = new Vec3(-20.5, -60, 10.5);
    private final Reporter report;
    private final List<Step> steps = new ArrayList<>();
    private final List<Long> resolves = new ArrayList<>();
    private final List<CastEndReason> endings = new ArrayList<>();
    private final List<Hit> hits = new CopyOnWriteArrayList<>();
    private final List<Pig> targets = new ArrayList<>();
    private final Set<UUID> emitted = new HashSet<>();
    private volatile String probe;
    private volatile UUID visualWave;
    private volatile double visualTravel;
    private volatile int visualReflections;
    private int index, ticks, probeTicks, savedHitCount;
    private long started, channelStarted, endedAt;
    private ServerPlayer player;
    private Pig enemy, ally, outside, high;
    private WaterRipple wave;
    private boolean complete;
    private record Step(String name, BooleanSupplier body) {}
    private record Hit(UUID target, UUID wave, long tick, int age, String branch, float damage,
                       double physicalMultiplier, double waterMultiplier, boolean alreadyWet) {}

    RippleSpellSmokeClient(Reporter report) {
        this.report = report;
        NeoForge.EVENT_BUS.addListener((SpellEvent.Resolved event) -> {
            if (event.context().caster() != player || event.context().spell() != ContentSpells.RIPPLE.get()) return;
            resolves.add(now());
            for (var entity : waves()) emitted.add(entity.getUUID());
        });
        NeoForge.EVENT_BUS.addListener((SpellEvent.End event) -> {
            if (event.context().caster() == player && event.context().spell() == ContentSpells.RIPPLE.get()) {
                endings.add(event.reason()); endedAt = now();
            }
        });
        NeoForge.EVENT_BUS.addListener(this::damage);
        buildSteps();
    }

    private void check(String name, boolean ok, Object detail) { report.check(name, ok, detail); }
    private void close(String name, double value, double expected) {
        check(name, Math.abs(value - expected) < 0.001, value + " expected " + expected);
    }
    private void once(String name, Runnable body) { steps.add(new Step(name, () -> { body.run(); return true; })); }
    private void waitFor(String name, BooleanSupplier body) { steps.add(new Step(name, body)); }
    private void waitTicks(int count) { waitFor("wait " + count, () -> ticks >= count); }
    private void probe(String name) {
        waitFor("client " + name, () -> { if (ticks == 0) { probe = name; probeTicks = 0; } return probe == null; });
    }
    private ServerLevel level() { return player.serverLevel(); }
    private long now() { return level().getGameTime(); }
    private CastResult cast(int tier) { return SpellCaster.cast(player, ContentSpells.RIPPLE, CastSource.API, tier); }
    private List<WaterRipple> waves() { return level().getEntitiesOfClass(WaterRipple.class, player.getBoundingBox().inflate(100)); }

    private void buildSteps() {
        once("formal registration and study", () -> {
            SpellCaster.cancel(player); SpellCaster.clearCooldowns(player); player.removeAllEffects();
            player.teleportTo(START.x, START.y, START.z); player.setNoGravity(true);
            player.setYRot(0); player.setXRot(0); player.setHealth(20);
            level().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            level().getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, player.server);
            player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
            player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0); Mana.set(player, 1000);
            var spell = ContentSpells.RIPPLE.get(); var props = spell.properties();
            check("formal ripple has four tick warmup and eight second repeated channel", props.mode() == CastMode.CONTINUOUS
                    && props.warmupTicks() == 4 && props.chantTicks() == 160 && props.resolveInterval() == 15, props);
            check("formal warmup takes damage interrupts and channel has empty rules", props.interrupt().interruptOnDamage()
                    && props.channelInterrupt().equals(SpellInterruptRules.NONE), props);
            check("formal water D rarity spans levels one through ten", props.primaryElement().equals(ElementTypes.WATER.getKey())
                    && props.rarity() == SpellRarity.D && props.level() == 1 && props.maxLevel() == 10, props);
            check("formal fifteen second cooldown without stored charges", props.cooldownTicks() == 300 && !props.hasCharges(), props);
            check("indicators expose no reflected path", spell.targetRule().indicators().stream().noneMatch(i ->
                    i.shape() == SpellIndicator.Shape.PATH || i.shape() == SpellIndicator.Shape.TETHER), spell.targetRule());
            powers(2, 3, 1, 1);
            for (int tier = 1; tier <= 10; tier++) {
                var env = SpellFormula.Env.of(player, spell, tier);
                close("formal level " + tier + " per-wave mana formula", props.manaCost(tier), (30 + 5.4 * (tier - 1)) / 11);
                close("formal level " + tier + " physical formula", RippleSpell.PHYSICAL_DAMAGE.evaluate(env), 11.25 + Math.sqrt(tier) - 1);
                close("formal level " + tier + " water formula", RippleSpell.WATER_DAMAGE.evaluate(env), 1.875 + Math.sqrt(tier) - 1);
            }
            var entry = SpellStudy.server().entry(ID).orElseThrow();
            check("water bucket study has no prerequisite spell", entry.parents().isEmpty()
                    && entry.requirement().equals(Optional.of(LEARNING)), entry);
            check("fresh player needs to obtain a water bucket", !SpellStudy.canLearn(player, ID), entry);
            player.getInventory().add(new ItemStack(Items.WATER_BUCKET));
            prepareTerrain();
        });
        waitTicks(5);
        once("real water bucket unlock and free interrupted warmup", () -> {
            check("obtaining a water bucket unlocks ripple study", SpellStudy.canLearn(player, ID), "");
            player.getInventory().clearContent();
            check("water bucket unlock persists after removing bucket", SpellStudy.canLearn(player, ID), "");
            SpellKnowledge.learn(player, ID, 10, SpellKnowledge.LearnSource.API); SpellKnowledge.setLevel(player, ID, 1);
            SpellSlots.set(player, 0, Optional.of(ID)); SpellSlots.select(player, 0);
            CuriosApi.getCuriosInventory(player).orElseThrow().getStacksHandler(ManaBraceletItem.SLOT).orElseThrow()
                    .getStacks().setStackInSlot(0, new ItemStack(ModItems.MANA_BRACELET.get()));
            reset(1000); check("formal warmup starts before any payment", cast(1).succeeded(), "");
            close("formal chant leaves all mana intact", Mana.get(player), 1000);
            player.invulnerableTime = 0; player.hurt(player.damageSources().generic(), 1);
            check("real damage interrupts formal warmup without emitting a wave", !SpellCaster.isCasting(player)
                    && endings.equals(List.of(CastEndReason.INTERRUPTED_DAMAGE)) && waves().isEmpty(), endings);
            close("interrupted formal warmup remains free", Mana.get(player), 1000);
            close("interrupted formal warmup has no cooldown", SpellCaster.cooldown(player, ContentSpells.RIPPLE), 0);
            reset(1000);
            check("formal unpaid warmup can be released", cast(1).succeeded() && SpellCaster.release(player)
                    && endings.equals(List.of(CastEndReason.RELEASED_EARLY)) && waves().isEmpty(), endings);
            close("releasing formal warmup is free", Mana.get(player), 1000);
            reset(1000);
        });
        waitTicks(12);
        probe("availability");
        once("start full formal channel", () -> { reset(1000); powers(1, 1, 1, 1); started = now(); check("formal channel accepts cast", cast(1).succeeded(), ""); });
        waitFor("formal first emitted wave", () -> !resolves.isEmpty());
        once("formal first shot payment and interruption policy", () -> {
            channelStarted = resolves.getFirst();
            close("formal first wave is immediate after four tick chant", channelStarted - started, 4);
            close("formal first wave spends one eleventh of thirty mana", Mana.get(player), 1000 - 30.0 / 11);
            check("formal channel has one real ripple entity at first shot", emitted.size() == 1 && waves().size() == 1, emitted);
            close("no channel movement slow", player.getAttributeValue(Attributes.MOVEMENT_SPEED), player.getAttribute(Attributes.MOVEMENT_SPEED).getBaseValue());
            player.invulnerableTime = 0; player.hurt(player.damageSources().generic(), 1);
            player.teleportTo(player.getX() + 2, player.getY(), player.getZ());
            check("formal channel continues through damage and displacement", SpellCaster.isCasting(player) && endings.isEmpty(), endings);
            close("channel cooldown waits for completion", SpellCaster.cooldown(player, ContentSpells.RIPPLE), 0);
        });
        waitFor("formal complete channel", () -> !SpellCaster.isCasting(player));
        once("formal channel cadence and complete cost", () -> {
            check("formal channel completes exactly once after eight seconds", endings.equals(List.of(CastEndReason.COMPLETED))
                    && endedAt - channelStarted == 160, endings + " at " + (endedAt - channelStarted));
            check("formal eight seconds emits eleven different ripple entities", resolves.size() == 11 && emitted.size() == 11, resolves + " / " + emitted);
            check("formal waves all use fifteen real tick intervals", java.util.stream.IntStream.range(1, resolves.size())
                    .allMatch(i -> resolves.get(i) - resolves.get(i - 1) == 15), resolves);
            close("formal full channel pays thirty mana spread across eleven pulses", Mana.get(player), 970);
            check("formal cooldown begins after channel ends", SpellCaster.cooldown(player, ContentSpells.RIPPLE) >= 299
                    && SpellCaster.cooldown(player, ContentSpells.RIPPLE) <= 300, SpellCaster.cooldown(player, ContentSpells.RIPPLE));
            reset(6); started = now(); check("funded first pulse starts low-mana channel", cast(1).succeeded(), "");
        });
        waitFor("formal channel runs out of mana", () -> !SpellCaster.isCasting(player));
        once("formal failed pulse emits nothing and cannot overdraw", () -> {
            check("insufficient later payment ends formal channel with mana reason", endings.equals(List.of(CastEndReason.INTERRUPTED_MANA)), endings);
            check("only two paid pulses emit before third pulse fails", resolves.size() == 2 && emitted.size() == 2
                    && endedAt - started == 34, resolves + " elapsed " + (endedAt - started));
            close("insufficient per-wave mana leaves unpaid remainder instead of overdrawing", Mana.get(player), 6 - 60.0 / 11);
            check("mana interruption retains normal cooldown", SpellCaster.cooldown(player, ContentSpells.RIPPLE) >= 299, SpellCaster.cooldown(player, ContentSpells.RIPPLE));
            reset(1000); check("release channel starts", cast(1).succeeded(), "");
        });
        waitFor("release channel first pulse", () -> resolves.size() == 1);
        once("formal release after first paid pulse", () -> {
            check("releasing formal channel ends once and preserves emitted wave", SpellCaster.release(player)
                    && endings.equals(List.of(CastEndReason.COMPLETED)) && waves().size() == 1, endings);
            close("release pays only one eleventh of full channel total", Mana.get(player), 1000 - 30.0 / 11);
            close("released formal channel starts cooldown", SpellCaster.cooldown(player, ContentSpells.RIPPLE), 300);
            reset(30.0 / 11 - 0.01); check("less than first pulse cost rejects cast", cast(1).failureReason().equals(Optional.of(CastFailure.NOT_ENOUGH_MANA))
                    && !SpellCaster.isCasting(player) && waves().isEmpty(), "");
            reset(1000); check("level ten formal channel starts", cast(10).succeeded(), "");
        });
        waitFor("level ten first pulse", () -> resolves.size() == 1);
        once("formal maximum level cost", () -> {
            close("maximum level pulse spends one eleventh of 78.6 mana", Mana.get(player), 1000 - 78.6 / 11);
            check("maximum level wave comes from one paid resolution", waves().size() == 1 && resolves.size() == 1, waves());
            SpellCaster.release(player); reset(1000);
            powers(2, 3, 2, 3);
            enemy = pig(START.add(0, 0, 4)); ally = pig(START.add(0, 0, 4));
            outside = pig(START.add(5, 0, 4)); high = pig(START.add(0, 3, 4));
            var board = level().getScoreboard(); var team = board.addPlayerTeam("ripple_allies");
            team.setAllowFriendlyFire(false); board.addPlayerToTeam(player.getScoreboardName(), team);
            board.addPlayerToTeam(ally.getScoreboardName(), team);
            wave = launch(1);
            check("real ripple preserves its owner and launch snapshot", wave.owner() == player
                    && wave.offensiveSnapshot().value("water_power") == 2 && wave.offensiveSnapshot().value("spell_power") == 3, wave.offensiveSnapshot());
            check("real wave refuses caster and friendly team before damage", !wave.canDamage(player) && !wave.canDamage(ally) && wave.canDamage(enemy), "");
            close("ripple full fan is thirty five degrees", Math.toDegrees(Math.acos(Math.max(-1, Math.min(1,
                    wave.directions().getFirst().dot(wave.directions().getLast()))))), 35);
            powers(9, 9, 9, 9);
        });
        waitFor("real mixed physical and water hurt", () -> targetHits(enemy).size() >= 2);
        once("first ripple contact damage and wet", () -> {
            var own = targetHits(enemy);
            check("one contact makes exactly one physical and one water hurt event", own.size() == 2
                    && own.get(0).branch().equals("physical") && own.get(1).branch().equals("water"), own);
            close("physical component uses launch formula and physical multiplier", own.getFirst().damage(), 22.5);
            close("water component uses launch formula and water multiplier", own.get(1).damage(), 5.625);
            check("both components use same immutable offensive snapshot", own.stream().allMatch(h ->
                    h.physicalMultiplier() == 2 && h.waterMultiplier() == 3 && !h.alreadyWet()), own);
            var wet = enemy.getEffect(ContentEffects.WET);
            check("contact applies wet I for nine seconds after both damage components", wet != null && wet.getAmplifier() == 0
                    && wet.getDuration() >= 178 && wet.getDuration() <= 180, wet);
            close("protected friendly team takes no damage", ally.getHealth(), 1000);
            check("protected friendly team receives no wet", !ally.hasEffect(ContentEffects.WET), ally.getActiveEffects());
            close("outside fan takes no damage", outside.getHealth(), 1000);
            close("high target takes no damage", high.getHealth(), 1000);
            savedHitCount = own.size();
            var saved = wave.saveWithoutId(new CompoundTag());
            var restored = Objects.requireNonNull(ContentEntities.WATER_RIPPLE.get().create(level())); restored.load(saved);
            check("wave save retains launch owner age travelled and lifetime", restored.owner() == player && restored.age() == wave.age()
                    && Math.abs(restored.travelled() - wave.travelled()) < 0.001
                    && restored.remainingLifetimeTicks() == wave.remainingLifetimeTicks(), saved);
            check("wave save retains sample positions and normalized directions", sameVectors(restored.points(), wave.points())
                    && sameVectors(restored.directions(), wave.directions()), saved);
            check("wave save retains launch output snapshot despite changed owner powers", restored.offensiveSnapshot().equals(wave.offensiveSnapshot()), saved);
            wave.discard(); wave = restored; level().addFreshEntity(wave);
        });
        waitTicks(3);
        once("restored contact must not replay", () -> check("restoring active contact cannot replay either damage component", targetHits(enemy).size() == savedHitCount, targetHits(enemy)));
        waitFor("flat ripple six block radius", () -> wave.age() >= 20);
        once("flat six block expansion and fixed speed", () -> {
            close("flat ripple travels point three blocks per tick", wave.travelled(), wave.age() * 0.3);
            close("flat centre sample radius matches travelled distance", middle(wave).subtract(START).horizontalDistance(), wave.travelled());
            double width = wave.points().getFirst().distanceTo(wave.points().getLast());
            close("fan width expands continuously with radius", width, 2 * wave.travelled() * Math.sin(Math.toRadians(17.5)));
            visualWave = wave.getUUID(); visualTravel = wave.travelled(); visualReflections = wave.reflectionCount();
        });
        probe("wave-flat");
        waitFor("twenty four block expiry", () -> wave.isRemoved());
        once("flat lifetime and range", () -> {
            close("real wave expires after eighty ticks", wave.age(), 80);
            close("real wave expires at exactly twenty four cumulative blocks", wave.travelled(), 24);
            close("real wave has no remaining lifetime at expiry", wave.remainingLifetimeTicks(), 0);
            check("flat wave does not repeat hits while passing through once", targetHits(enemy).size() == savedHitCount, targetHits(enemy));
            clearTargets(); reset(1000); powers(1, 1, 1, 1);
            for (int x = -29; x <= -12; x++) level().setBlockAndUpdate(new BlockPos(x, -60, 14), Blocks.STONE.defaultBlockState());
            wave = launch(1);
        });
        waitFor("real wave crosses full block step", () -> wave.age() >= 17);
        once("entity crosses and descends step", () -> {
            check("real wave crosses full one block obstacle without reflecting", middle(wave).z > 15
                    && wave.reflectionCount() == 0, middle(wave) + " / " + wave.reflectionCount());
            close("real wave follows lower floor after descending", middle(wave).y, START.y + 0.0001);
            for (int x = -29; x <= -12; x++) level().setBlockAndUpdate(new BlockPos(x, -60, 14), Blocks.AIR.defaultBlockState());
            reset(1000); powers(2, 3, 2, 3); hits.clear();
            enemy = pig(START.add(0, 0, 4));
            wall(18); wall(8); wave = launch(1);
            powers(9, 9, 9, 9);
        });
        waitFor("real wave reflects and returns to enemy", () -> targetHits(enemy).size() >= 4 && wave.reflectionCount() > 0);
        once("repeat contact after wall reflection", () -> {
            var own = targetHits(enemy);
            var episodes = own.stream().collect(java.util.stream.Collectors.groupingBy(Hit::tick));
            check("same ripple leaves then reflects into the same enemy", episodes.size() >= 2
                    && own.stream().map(Hit::wave).distinct().count() == 1, own);
            check("all sampling nodes share one damage pair per contact", episodes.values().stream().allMatch(e ->
                    e.size() == 2 && e.get(0).branch().equals("physical") && e.get(1).branch().equals("water")), episodes);
            close("reflected physical damage keeps original snapshot", own.get(2).damage(), 22.5);
            close("returning water damage benefits from existing wet resistance", own.get(3).damage(), 6.1875);
            check("wet is refreshed on returning contact", enemy.getEffect(ContentEffects.WET) != null
                    && enemy.getEffect(ContentEffects.WET).getDuration() >= 178, enemy.getActiveEffects());
            check("reflections consume the same movement budget", Math.abs(wave.travelled() - wave.age() * 0.3) < 0.001, wave.travelled());
            visualWave = wave.getUUID(); visualTravel = wave.travelled(); visualReflections = wave.reflectionCount();
        });
        probe("wave-reflected");
        waitFor("second wall reflection", () -> wave.travelled() > 18
                && wave.directions().get(wave.directions().size() / 2).z > 0.9);
        once("multiple reflections remain alive within range", () -> check("wave reflects from another wall before range expires", !wave.isRemoved()
                && wave.travelled() < 24, wave.age() + " / " + wave.reflectionCount()));
        waitFor("reflected ripple expires", () -> wave.isRemoved());
        once("reflected range and repeated-hit accounting", () -> {
            close("repeated reflection preserves twenty four block total range", wave.travelled(), 24);
            var own = targetHits(enemy);
            check("reflected ripple re-hits on a later distinct contact", own.size() >= 4 && own.size() % 2 == 0, own);
            var episodes = own.stream().collect(java.util.stream.Collectors.groupingBy(Hit::tick));
            check("each reflection contact remains one ordinary physical-water pair", episodes.values().stream().allMatch(e -> e.size() == 2), episodes);
            clearTargets(); wallClear(18); wallClear(8); reset(1000);
            player.addEffect(new MobEffectInstance(ContentEffects.WET, 180, 0)); complete = true;
        });
    }

    private void reset(double mana) {
        SpellCaster.cancel(player); SpellCaster.clearCooldowns(player);
        for (var entity : waves()) entity.discard();
        player.removeAllEffects(); player.setHealth(20); player.invulnerableTime = 0;
        player.teleportTo(START.x, START.y, START.z); player.setDeltaMovement(Vec3.ZERO); player.setYRot(0); player.setXRot(0);
        player.getAttribute(ModAttributes.get("charge_speed")).setBaseValue(1);
        player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(1);
        Mana.set(player, mana); resolves.clear(); endings.clear(); emitted.clear();
    }
    private void powers(double water, double spellPower, double physicalMultiplier, double waterMultiplier) {
        player.getAttribute(ModAttributes.get("water_power")).setBaseValue(water);
        player.getAttribute(ModAttributes.get("spell_power")).setBaseValue(spellPower);
        player.getAttribute(ModAttributes.get("physical_damage_multiplier")).setBaseValue(physicalMultiplier);
        player.getAttribute(ModAttributes.get("water_damage_multiplier")).setBaseValue(waterMultiplier);
    }
    private WaterRipple launch(int tier) {
        var context = new SpellCastContext(player, ContentSpells.RIPPLE, CastSource.API, 7900 + index, null, null);
        context.pipelineSetLevel(tier); return WaterRipple.launch(context);
    }
    private static Vec3 middle(WaterRipple entity) { var points = entity.points(); return points.get(points.size() / 2); }
    private static boolean sameVectors(List<Vec3> first, List<Vec3> second) {
        return first.size() == second.size() && java.util.stream.IntStream.range(0, first.size())
                .allMatch(i -> first.get(i).distanceToSqr(second.get(i)) < 1e-12);
    }
    private Pig pig(Vec3 position) {
        var result = Objects.requireNonNull(EntityType.PIG.create(level()));
        result.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000); result.setHealth(1000);
        result.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        result.setNoAi(true); result.setNoGravity(true); result.moveTo(position.x, position.y, position.z, 0, 0);
        level().addFreshEntity(result); targets.add(result); return result;
    }
    private void clearTargets() { targets.forEach(Pig::discard); targets.clear(); }
    private List<Hit> targetHits(Pig target) { return hits.stream().filter(h -> h.target().equals(target.getUUID())).toList(); }
    private void damage(LivingDamageEvent.Post event) {
        if (!(event.getSource().getDirectEntity() instanceof WaterRipple entity) || event.getSource().getEntity() != player) return;
        String branch = event.getSource().is(ModDamageTypes.PHYSICAL)
                && DamageClassification.isInBranch(event.getSource(), DamageBranches.PHYSICAL.getKey()) ? "physical"
                : event.getSource().is(ModDamageTypes.WATER)
                && DamageClassification.isInBranch(event.getSource(), DamageBranches.WATER.getKey()) ? "water" : "unexpected";
        hits.add(new Hit(event.getEntity().getUUID(), entity.getUUID(), now(), entity.age(), branch, event.getNewDamage(),
                entity.offensiveSnapshot().value("physical_damage_multiplier"), entity.offensiveSnapshot().value("water_damage_multiplier"),
                event.getEntity().hasEffect(ContentEffects.WET)));
    }
    private void prepareTerrain() {
        for (int x = -31; x <= -10; x++) for (int z = 5; z <= 37; z++) {
            level().getChunk(new BlockPos(x, -60, z));
            level().setBlockAndUpdate(new BlockPos(x, -61, z), Blocks.STONE.defaultBlockState());
            for (int y = -60; y <= -55; y++) level().setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
        }
    }
    private void wall(int z) {
        for (int x = -30; x <= -11; x++) for (int y = -60; y <= -58; y++)
            level().setBlockAndUpdate(new BlockPos(x, y, z), Blocks.STONE.defaultBlockState());
    }
    private void wallClear(int z) {
        for (int x = -30; x <= -11; x++) for (int y = -60; y <= -58; y++)
            level().setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
    }

    boolean tick(ServerPlayer player) {
        this.player = player;
        if (complete) return true;
        var step = steps.get(index);
        try {
            if (step.body().getAsBoolean()) { index++; ticks = 0; }
            else if (++ticks > 220) throw new AssertionError("Timeout: " + step.name());
        } catch (Throwable error) {
            check("formal server step " + step.name(), false, error);
            LogUtils.getLogger().error("Formal ripple smoke server step {}", step.name(), error);
            throw new AssertionError("Formal ripple smoke step failed: " + step.name(), error);
        }
        return complete;
    }

    void clientTick(Minecraft mc) throws Exception {
        if (player == null || probe == null || mc.player == null || mc.level == null) return;
        mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.hideGui = false; mc.options.fov().set(85);
        mc.player.setYRot(0); mc.player.setXRot(probe.equals("availability") ? 35 : 18);
        SpellClientConfig.setShowDefaultIndicators(probe.equals("availability"));
        if (++probeTicks < 8) return;
        if (probe.equals("availability")) {
            var preview = SpellPreviewClient.current().orElseThrow();
            check("registered ripple preview reaches client without reflected trajectory", preview.spell() == ContentSpells.RIPPLE.get()
                    && preview.spell().targetRule().indicators().stream().noneMatch(i -> i.shape() == SpellIndicator.Shape.PATH), preview);
            check("ripple spell icon is present and resolves its own texture", SpellIcons.texture(ContentSpells.RIPPLE.get()).getNamespace().equals("cube_magic_content")
                    && mc.getResourceManager().getResource(SpellIcons.texture(ContentSpells.RIPPLE.get())).isPresent(), SpellIcons.texture(ContentSpells.RIPPLE.get()));
            check("water bucket study entry reaches client", SpellStudy.client().entry(ID).isPresent(), "");
            var description = SpellText.description(ContentSpells.RIPPLE.get(), SpellText.Values.REGISTERED, mc.player).orElseThrow().getString();
            check("ripple description substitutes both damage formulas", !description.contains("%s") && !description.contains("{0}"), description);
            textChecks();
        } else {
            var entity = mc.level.getEntitiesOfClass(WaterRipple.class, mc.player.getBoundingBox().inflate(50)).stream()
                    .filter(w -> w.getUUID().equals(visualWave)).findFirst().orElseThrow();
            check(probe + " real ripple geometry reaches client", entity.points().size() > 2 && entity.points().size() == entity.directions().size(), entity.points());
            check(probe + " owner and original offensive snapshot reach client", entity.owner() == mc.player
                    && entity.offensiveSnapshot().value("physical_damage_multiplier") == 2, entity.offensiveSnapshot());
            check(probe + " client travel remains close to the authoritative movement", entity.travelled() >= visualTravel - 1
                    && entity.travelled() <= visualTravel + 4, entity.travelled() + " / " + visualTravel);
            check(probe + " reflection state synchronizes", entity.reflectionCount() >= visualReflections, entity.reflectionCount());
            check(probe + " entity has a dedicated ripple renderer", mc.getEntityRenderDispatcher().getRenderer(entity).getClass()
                    .getSimpleName().equals("WaterRippleRenderer"), mc.getEntityRenderDispatcher().getRenderer(entity));
        }
        try (var screenshot = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            screenshot.writeToFile(mc.gameDirectory.toPath().resolve("ripple-" + probe + ".png"));
        }
        probe = null; probeTicks = 0;
    }

    private void textChecks() {
        var spell = ContentSpells.RIPPLE.get();
        String key = "spell.cube_tale_magic_lib.";
        var eightSeconds = Component.translatable(key + "seconds", "8");
        var expected = Component.translatable(key + "chant.then_channel",
                Component.translatable(key + "seconds", "0.2"), eightSeconds).getString();
        var actual = SpellText.chant(spell, SpellText.Scale.REGISTERED).getString();
        check("spell details distinguish point two second opening and eight second channel", actual.equals(expected), actual);
        expected = Component.translatable(key + "chant.then_channel",
                Component.translatable(key + "seconds", "0.1"), eightSeconds).getString();
        actual = SpellText.chant(spell, new SpellText.Scale(1, 0.5, 1)).getString();
        check("spell details scale only warmup and preserve fixed channel duration", actual.equals(expected), actual);
        expected = Component.translatable(key + "chant.instant_then_channel", eightSeconds).getString();
        actual = SpellText.chant(spell, new SpellText.Scale(1, 0, 1)).getString();
        check("zero chant multiplier details still show eight second channel", actual.equals(expected), actual);
        var opening = Component.translatable(key + "interrupt.damage").append(" · ")
                .append(Component.translatable(key + "interrupt.slow", 50));
        expected = Component.translatable(key + "interrupt.phases", opening,
                Component.translatable(key + "interrupt.none")).getString();
        actual = SpellText.interrupt(spell).getString();
        check("spell details separate damage-interrupting opening from empty channel rules", actual.equals(expected), actual);
        var ordinary = new Spell(SpellProperties.builder(CastMode.CONTINUOUS).chantTicks(160)
                .interrupt(SpellInterruptRules.DEFAULT.withDamage(true)).channelInterrupt(SpellInterruptRules.NONE).build()) {
            @Override public TargetRule targetRule() { return TargetRule.NONE; }
            @Override public void onResolve(SpellCastContext context) {}
        };
        actual = SpellText.interrupt(ordinary).getString();
        check("single phase channel details use its explicit empty channel rules", actual.equals(
                Component.translatable(key + "interrupt.none").getString()), actual);
        actual = SpellText.mana(spell, SpellText.Scale.REGISTERED, 1).getString();
        expected = Component.translatable(key + "mana.per_pulse", SpellText.number(30.0 / 11), "0.75").getString();
        check("spell details show divided pulse mana per point seven five seconds", actual.equals(expected), actual);
    }
}
