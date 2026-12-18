package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshotSource;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.ProjectileCombat;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageClassification;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.EffectDurations;
import com.xxttcrystal.cube_tale_magic_lib.registry.DamageBranches;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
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
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Wet-only real-client smoke: fire/physical evaporation components, lifetime and native particles. */
public final class WetSmokeClient {
    private record Step(String name, BooleanSupplier body) {}
    private final List<Map<String, Object>> checks = new CopyOnWriteArrayList<>();
    private final List<Step> steps = new ArrayList<>();
    private final List<LivingDamageEvent.Post> posts = new ArrayList<>();
    private final List<Pig> fixtures = new ArrayList<>();
    private final String world = "wet-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 180_000_000_000L;
    private volatile boolean connected, done, visualRequested, visualDone, steamRequested, steamDone, expiryRequested, expiryDone;
    private volatile int visualId = -1;
    private boolean requested, finished;
    private int index, ticks, incoming, visualTicks, maximumDrips, steamTicks, maximumClouds, expiryTicks, durationBefore;
    private ServerPlayer player;
    private Pig wet;
    private LivingEntity observing;

    public WetSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener((LivingIncomingDamageEvent event) -> {
            if (event.getEntity() == observing) incoming++;
        });
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post event) -> {
            if (event.getEntity() == observing) posts.add(event);
        });
        buildSteps();
    }

    private void once(String name, Runnable body) {
        steps.add(new Step(name, () -> { body.run(); return true; }));
    }

    private void buildSteps() {
        once("setup", () -> {
            player.setGameMode(GameType.SURVIVAL);
            player.serverLevel().setDayTime(6000);
            player.serverLevel().setWeatherParameters(6000, 0, false, false);
            player.serverLevel().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, player.server);
            player.serverLevel().getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION).set(false, player.server);
            for (int x = -4; x <= 4; x++) for (int z = -4; z <= 7; z++) {
                player.serverLevel().setBlockAndUpdate(new BlockPos(x, -61, z), Blocks.SMOOTH_SANDSTONE.defaultBlockState());
                for (int y = -60; y <= -56; y++)
                    player.serverLevel().setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
            }
            player.teleportTo(0.5, -60, -1.5);
            player.setYRot(0); player.setXRot(16);
            player.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
            player.setHealth(100);
            wet = pig();
            check("registered Wet uses dripping-water particle options", new MobEffectInstance(ContentEffects.WET, 100)
                    .getParticleOptions().getType() == ParticleTypes.DRIPPING_WATER, ContentEffects.WET);
        });
        once("fresh wet immediately extinguishes", () -> {
            wet.setRemainingFireTicks(100);
            wet.addEffect(new MobEffectInstance(ContentEffects.WET, 200, 0));
            check("applying Wet immediately clears existing fire", wet.getRemainingFireTicks() <= 0 && !wet.isOnFire(), wet.getRemainingFireTicks());
            close("extinguishing residual fire does not charge future burn ticks", wet.getHealth(), 100);
            close("initial residual-fire evaporation consumes one second", duration(wet), 180);
        });
        for (int i = 1; i <= 3; i++) {
            int attempt = i;
            once("ignite active wet " + i, () -> { durationBefore = duration(wet); wet.setRemainingFireTicks(39); });
            once("verify active extinguish " + i, () -> {
                check("active Wet extinguishes re-ignition on tick " + attempt, wet.getRemainingFireTicks() <= 0 && !wet.isOnFire(), wet.getRemainingFireTicks());
                close("merely clearing residual fire causes no synthetic hurt " + attempt, wet.getHealth(), 100);
                close("re-ignition consumes one second plus the natural tick " + attempt, duration(wet), durationBefore - 21);
                durationBefore = duration(wet);
            });
            once("verify no repeated burn consumption " + i, () ->
                    close("a clear subsequent tick only counts down naturally " + attempt, duration(wet), durationBefore - 1));
        }
        once("fire sources", () -> {
            for (var type : List.of(DamageTypes.IN_FIRE, DamageTypes.ON_FIRE, DamageTypes.LAVA,
                    DamageTypes.HOT_FLOOR, DamageTypes.CAMPFIRE, DamageTypes.FIREBALL, DamageTypes.UNATTRIBUTED_FIREBALL)) {
                reset(wet, true);
                var source = DamageHelper.source(player.serverLevel(), type);
                check(type.location() + " fixture belongs to vanilla fire tag", source.is(DamageTypeTags.IS_FIRE), source);
                hit(wet, source, 10);
                close(type.location() + " evaporates into five fire plus 6.25 physical", 100 - wet.getHealth(), 11.25);
                splitPosts(type.location().toString(), 5, 6.25);
                close(type.location() + " consumes two seconds from original ten damage exactly once", duration(wet), 460);
            }
        });
        once("physical resistance", () -> {
            reset(wet, true);
            set(wet, "physical_damage_resistance", 0.4);
            hit(wet, wet.damageSources().onFire(), 10);
            close("physical resistance reduces only the physical evaporation component", 100 - wet.getHealth(), 8.75);
            splitPosts("physical resistance", 5, 3.75);
            close("resistance does not lower original-damage lifetime consumption", duration(wet), 460);
            reset(wet, true);
            set(wet, "fire_damage_resistance", 0.4);
            hit(wet, wet.damageSources().onFire(), 10);
            close("fire resistance reduces only the remaining fire half", 100 - wet.getHealth(), 9.25);
            splitPosts("fire resistance", 3, 6.25);
            reset(wet, true);
            wet.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 200));
            hit(wet, wet.damageSources().onFire(), 10);
            close("vanilla fire immunity blocks the fire half while physical evaporation remains", 100 - wet.getHealth(), 6.25);
            check("fire immunity leaves exactly one physical Post", posts.size() == 1 && physicalPosts().size() == 1 && incoming == 1, posts.size() + "/" + incoming);
            close("fire-immune evaporation still consumes original-damage lifetime once", duration(wet), 460);
        });
        once("armor", () -> {
            reset(wet, true);
            wet.getAttribute(Attributes.ARMOR).setBaseValue(20);
            wet.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(8);
            hit(wet, wet.damageSources().onFire(), 10);
            // Vanilla protection factor: max(armor/5, armor - damage/(2+toughness/4)), capped at 20.
            double physical = 6.25 * (1 - (20 - 6.25 / 4) / 25);
            close("remaining on-fire half retains its armor bypass and physical component uses armor", 100 - wet.getHealth(), 5 + physical);
            splitPosts("armored evaporation", 5, physical);
        });
        once("unchanged non-fire", () -> {
            reset(wet, true);
            hit(wet, DamageHelper.source(player.serverLevel(), ModDamageTypes.PHYSICAL), 10);
            close("ordinary physical damage is not multiplied", 100 - wet.getHealth(), 10);
            check("ordinary physical has exactly one native damage sequence", posts.size() == 1 && incoming == 1, posts.size() + "/" + incoming);
            close("non-fire physical damage does not consume Wet duration", duration(wet), 500);
            reset(wet, true);
            hit(wet, DamageHelper.source(player.serverLevel(), ModDamageTypes.WATER), 10);
            close("Wet keeps its original water-vulnerability modifier", 100 - wet.getHealth(), 11);
            check("water stays water", posts.size() == 1 && posts.getFirst().getSource().is(ModDamageTypes.WATER), posts);
            close("water damage does not consume Wet duration", duration(wet), 500);
            reset(wet, true);
            hit(wet, DamageHelper.source(player.serverLevel(), ModDamageTypes.FIRE), 10);
            close("library fire element outside is_fire is not a burn conversion", 100 - wet.getHealth(), 10);
            check("library fire element keeps its own type", posts.size() == 1 && posts.getFirst().getSource().is(ModDamageTypes.FIRE), posts);
            close("library fire element outside is_fire does not consume Wet duration", duration(wet), 500);
        });
        once("source and snapshot", () -> {
            reset(wet, true);
            set(player, "physical_damage_multiplier", 2);
            set(player, "fire_damage_multiplier", 9);
            var snapshot = OffensiveSnapshot.capture(player);
            set(player, "physical_damage_multiplier", 5);
            var direct = EntityType.SMALL_FIREBALL.create(player.serverLevel());
            Objects.requireNonNull(direct).setPos(1.25, -59, 2.5);
            Vec3 raw = new Vec3(18.25, -59.25, 3.5);
            var source = DamageHelper.source(player.serverLevel(), DamageTypes.FIREBALL, DamageBranches.FIRE.getKey(),
                    direct, player, raw, snapshot);
            hit(wet, source, 10);
            close("each evaporation component applies its saved matching output", 100 - wet.getHealth(), 57.5);
            splitPosts("attributed snapshot fire", 45, 12.5);
            close("amplified damage still consumes time from the original ten damage", duration(wet), 460);
            var result = physicalPosts().getFirst().getSource();
            check("conversion preserves direct projectile and causing owner", result.getDirectEntity() == direct && result.getEntity() == player, result);
            check("conversion preserves fixed raw source position", raw.equals(result.sourcePositionRaw()), result.sourcePositionRaw());
            check("conversion preserves immutable offensive snapshot", result instanceof OffensiveSnapshotSource saved
                    && saved.offensiveSnapshot().equals(snapshot), result);
            check("native damage attribution reaches the causing player", wet.getLastHurtByMob() == player, wet.getLastHurtByMob());
            check("original caller source stays fire and keeps explicit fire branch", source.is(DamageTypes.FIREBALL)
                    && DamageClassification.isInBranch(source, DamageBranches.FIRE.getKey()), source);
            set(player, "physical_damage_multiplier", 1); set(player, "fire_damage_multiplier", 1);
        });
        once("converted direct projectile", () -> {
            reset(wet, true); reset(player, false);
            set(player, "projectile_damage_bonus", 2);
            set(player, "crit_chance", 1);
            set(player, "crit_damage_multiplier", 2);
            set(player, "life_steal", 3);
            player.setHealth(80);
            var projectile = Objects.requireNonNull(EntityType.SMALL_FIREBALL.create(player.serverLevel()));
            projectile.setOwner(player);
            ProjectileCombat.capture(projectile);
            var source = player.damageSources().fireball(projectile, player);
            hit(wet, source, 10);
            // Only the remaining original fire hit is direct: (10 * .5 * 2) * 2 + 10 * .5 * 1.25.
            close("direct fireball only applies projectile bonus and critical to the fire half", 100 - wet.getHealth(), 26.25);
            close("direct fireball grants life steal once rather than per component", player.getHealth(), 83);
            splitPosts("direct projectile evaporation", 20, 6.25);
            check("both fireball components retain projectile and owner", posts.size() == 2 && posts.stream().allMatch(event ->
                    event.getSource().getDirectEntity() == projectile && event.getSource().getEntity() == player), posts);
            close("projectile bonus and critical do not enlarge lifetime cost", duration(wet), 460);
            set(player, "projectile_damage_bonus", 1); set(player, "crit_chance", 0);
            set(player, "crit_damage_multiplier", 1.5); set(player, "life_steal", 0);
            player.setHealth(100);
        });
        once("immunity and hurt cooldown", () -> {
            reset(wet, true);
            wet.setInvulnerable(true);
            boolean accepted = hit(wet, wet.damageSources().onFire(), 10);
            check("entity invulnerability still rejects both evaporation components", !accepted && wet.getHealth() == 100 && posts.isEmpty(), wet.getHealth());
            close("rejected invulnerable hit does not consume Wet duration", duration(wet), 500);
            wet.setInvulnerable(false);
            reset(wet, true);
            hit(wet, wet.damageSources().onFire(), 10);
            float firstHealth = wet.getHealth();
            accepted = hit(wet, wet.damageSources().onFire(), 10);
            check("native hurt invulnerability frames still reject equal repeated fire", !accepted && wet.getHealth() == firstHealth && posts.isEmpty(), wet.getHealth());
            close("rejected repeated hit does not consume Wet twice", duration(wet), 460);
        });
        once("player chain", () -> {
            reset(player, true);
            player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 200));
            hit(player, player.damageSources().onFire(), 10);
            close("player fire immunity blocks fire half but keeps physical evaporation", 100 - player.getHealth(), 6.25);
            check("player chain emits only one accepted physical component", posts.size() == 1 && physicalPosts().size() == 1, posts);
            close("player evaporation duration is consumed once", duration(player), 460);
            reset(player, true);
            player.setGameMode(GameType.CREATIVE);
            boolean accepted = hit(player, player.damageSources().onFire(), 10);
            check("creative invulnerability still rejects both evaporation components", !accepted && player.getHealth() == 100 && posts.isEmpty(), player.getHealth());
            close("creative rejected hit does not consume Wet duration", duration(player), 500);
            player.setGameMode(GameType.SURVIVAL);
        });
        once("tier marker", () -> {
            for (int amplifier : List.of(0, 9)) {
                reset(wet, false);
                wet.addEffect(new MobEffectInstance(ContentEffects.WET, 200, amplifier));
                hit(wet, wet.damageSources().onFire(), 10);
                close("Wet " + (amplifier + 1) + " has the same fire conversion strength", 100 - wet.getHealth(), 11.25);
                splitPosts("tier " + (amplifier + 1), 5, 6.25);
                close("Wet " + (amplifier + 1) + " has the same original-damage lifetime cost", duration(wet), 160);
            }
        });
        once("fractional original damage", () -> {
            reset(wet, true);
            hit(wet, wet.damageSources().onFire(), 2.5F);
            splitPosts("fractional evaporation", 1.25, 1.5625);
            close("fractional original damage consumes 1.25 seconds", duration(wet), 475);
        });
        once("duration fallback and infinite lifetime", () -> {
            reset(wet, false);
            wet.addEffect(new MobEffectInstance(ContentEffects.WET, 200, 0));
            wet.addEffect(new MobEffectInstance(ContentEffects.WET, 20, 9));
            EffectDurations.shorten(wet, ContentEffects.WET, 30);
            var fallback = Objects.requireNonNull(wet.getEffect(ContentEffects.WET));
            check("duration loss promotes a surviving shortened hidden tier", fallback.getAmplifier() == 0
                    && fallback.getDuration() == 170, fallback);
            close("hidden promotion preserves fixed Wet modifiers", ModAttributes.value(wet, "water_damage_resistance"), -0.1);
            reset(wet, false);
            wet.addEffect(new MobEffectInstance(ContentEffects.WET, -1));
            hit(wet, wet.damageSources().onFire(), 10);
            splitPosts("infinite Wet reaction", 5, 6.25);
            check("infinite Wet keeps its native infinite lifetime after evaporation", duration(wet) == -1, duration(wet));
        });
        once("exhaust Wet duration", () -> {
            reset(wet, false);
            wet.addEffect(new MobEffectInstance(ContentEffects.WET, 30));
            hit(wet, wet.damageSources().onFire(), 10);
            splitPosts("last evaporation", 5, 6.25);
            close("duration consumption saturates at zero", duration(wet), 0);
            wet.invulnerableTime = 0;
            hit(wet, wet.damageSources().onFire(), 10);
            close("zero remaining duration cannot trigger another evaporation", 100 - wet.getHealth(), 21.25);
            check("zero duration next hit remains one original fire component", posts.size() == 1 && firePosts().size() == 1, posts);
        });
        once("native cleanup of exhausted effect", () -> {
            check("native effect tick removes exhausted Wet", !wet.hasEffect(ContentEffects.WET), wet.getActiveEffects());
            close("exhaustion restores Wet's original water modifier", ModAttributes.value(wet, "water_damage_resistance"), 0);
        });
        once("start expiry", () -> {
            reset(wet, false);
            wet.addEffect(new MobEffectInstance(ContentEffects.WET, 3));
        });
        steps.add(new Step("wait for native expiry", () -> ticks >= 5));
        once("expiry restores fire", () -> {
            check("Wet ends through the native effect lifetime", !wet.hasEffect(ContentEffects.WET), wet.getActiveEffects());
            close("expiry removes original water modifier", ModAttributes.value(wet, "water_damage_resistance"), 0);
            hit(wet, wet.damageSources().onFire(), 10);
            close("after expiry fire returns to its original damage", 100 - wet.getHealth(), 10);
            check("after expiry damage keeps the original fire type", posts.size() == 1 && posts.getFirst().getSource().is(DamageTypes.ON_FIRE), posts);
            wet.setRemainingFireTicks(39);
        });
        once("expiry permits ignition", () -> {
            check("after expiry fire remains on the next entity tick", wet.isOnFire() && wet.getRemainingFireTicks() > 0, wet.getRemainingFireTicks());
            wet.clearFire();
            reset(wet, false);
            wet.addEffect(new MobEffectInstance(ContentEffects.WET, 500));
            reset(player, false);
            player.addEffect(new MobEffectInstance(ContentEffects.WET, 500));
            visualId = wet.getId(); visualRequested = true;
        });
        steps.add(new Step("real-client particles", () -> visualDone));
        once("real-client evaporation", () -> {
            reset(wet, true); reset(player, true);
            hit(player, player.damageSources().onFire(), 10);
            splitPosts("client-bound player evaporation", 5, 6.25);
            close("player's evaporated lifetime before sync", duration(player), 460);
            hit(wet, wet.damageSources().onFire(), 10);
            visualId = wet.getId(); steamRequested = true;
        });
        steps.add(new Step("real-client steam and duration", () -> steamDone));
        once("real-client exhaustion", () -> {
            reset(player, false);
            player.addEffect(new MobEffectInstance(ContentEffects.WET, 30));
            hit(player, player.damageSources().onFire(), 10);
            close("player exhaustion clamps remaining duration at zero", duration(player), 0);
            expiryRequested = true;
        });
        steps.add(new Step("real-client exhausted cleanup", () -> expiryDone));
        once("complete", () -> {});
    }

    private Pig pig() {
        var pig = Objects.requireNonNull(EntityType.PIG.create(player.serverLevel()));
        pig.setNoAi(true); pig.setNoGravity(true); pig.setSilent(true); pig.setPos(0.5, -60, 2.5);
        pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100); pig.setHealth(100);
        check("live Wet fixture spawns", player.serverLevel().addFreshEntity(pig), pig);
        fixtures.add(pig); return pig;
    }

    private void reset(LivingEntity target, boolean applyWet) {
        target.removeAllEffects(); target.clearFire(); target.setInvulnerable(false);
        target.invulnerableTime = 0; target.hurtTime = 0;
        target.setHealth(100); target.setAbsorptionAmount(0);
        target.getAttribute(Attributes.ARMOR).setBaseValue(0);
        target.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(0);
        for (String path : List.of("physical_damage_resistance", "fire_damage_resistance", "water_damage_resistance",
                "magic_damage_resistance", "element_damage_resistance", "final_damage_resistance", "dodge_chance")) set(target, path, 0);
        if (applyWet) target.addEffect(new MobEffectInstance(ContentEffects.WET, 500));
    }

    private boolean hit(LivingEntity target, DamageSource source, float amount) {
        observing = target; posts.clear(); incoming = 0;
        try { return target.hurt(source, amount); }
        finally { observing = null; }
    }

    private List<LivingDamageEvent.Post> physicalPosts() {
        return posts.stream().filter(event -> event.getSource().is(ModDamageTypes.PHYSICAL)).toList();
    }

    private List<LivingDamageEvent.Post> firePosts() {
        return posts.stream().filter(event -> event.getSource().is(DamageTypeTags.IS_FIRE)).toList();
    }

    private void splitPosts(String name, double fire, double physical) {
        check(name + " produces exactly two incoming events and two component Posts", incoming == 2 && posts.size() == 2,
                incoming + "/" + posts.size());
        var flames = firePosts(); var impact = physicalPosts();
        check(name + " keeps one original fire type and one core physical type/branch", flames.size() == 1 && impact.size() == 1
                && DamageClassification.isInBranch(impact.getFirst().getSource(), DamageBranches.PHYSICAL.getKey()), posts);
        if (flames.size() == 1) close(name + " remaining fire component", flames.getFirst().getNewDamage(), fire);
        if (impact.size() == 1) close(name + " physical reaction component", impact.getFirst().getNewDamage(), physical);
    }

    private static int duration(LivingEntity target) {
        var effect = target.getEffect(ContentEffects.WET);
        return effect == null ? 0 : effect.getDuration();
    }

    private static void set(LivingEntity target, String path, double value) {
        Objects.requireNonNull(target.getAttribute(ModAttributes.get(path)), path).setBaseValue(value);
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!connected || done || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        player = event.getServer().getPlayerList().getPlayers().getFirst();
        if (player.tickCount < 60) return;
        try {
            var step = steps.get(index);
            if (step.body().getAsBoolean()) { index++; ticks = 0; if (index == steps.size()) done = true; }
            else if (++ticks > 180) throw new AssertionError("Timed out: " + step.name());
        } catch (Throwable error) {
            check("server fixture " + steps.get(index).name(), false, error);
            LogUtils.getLogger().error("Wet smoke server fixture", error); done = true;
        }
    }

    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return;
        var mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("Client deadline exceeded");
            if (!requested && mc.getOverlay() == null && mc.screen != null && (mc.screen instanceof TitleScreen
                    || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true; mc.options.pauseOnLostFocus = false; mc.options.onboardAccessibility = false; mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(world,
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.NORMAL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(31L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null) return;
            connected = true;
            if (visualRequested && !visualDone) observeParticles(mc);
            if (steamRequested && !steamDone) observeSteam(mc);
            if (expiryRequested && !expiryDone && ++expiryTicks >= 10) {
                check("exhausted Wet removal synchronizes to the real player", !mc.player.hasEffect(ContentEffects.WET), mc.player.getActiveEffects());
                check("exhausted Wet stops synchronized native effect particles", synchronizedParticles(mc.player).isEmpty(), synchronizedParticles(mc.player));
                expiryDone = true;
            }
            if (done) finish(mc);
        } catch (Throwable error) {
            check("client fixtures", false, error); LogUtils.getLogger().error("Wet smoke client fixture", error); finish(mc);
        }
    }

    private void observeParticles(Minecraft mc) throws Exception {
        mc.options.setCameraType(CameraType.FIRST_PERSON); mc.options.hideGui = false;
        mc.player.setYRot(0); mc.player.setXRot(16);
        if (!(mc.level.getEntity(visualId) instanceof Pig visible)) return;
        maximumDrips = Math.max(maximumDrips, particles(mc, "net.minecraft.client.particle.DripParticle"));
        if (++visualTicks < 80) return;
        check("Wet reaches the real player client", mc.player.hasEffect(ContentEffects.WET), mc.player.getActiveEffects());
        check("client effect instance selects dripping-water options", Objects.requireNonNull(mc.player.getEffect(ContentEffects.WET))
                .getParticleOptions().getType() == ParticleTypes.DRIPPING_WATER, mc.player.getActiveEffects());
        var synced = synchronizedParticles(visible);
        check("native entity-data particle options synchronize dripping water", !synced.isEmpty()
                && synced.stream().allMatch(p -> p.getType() == ParticleTypes.DRIPPING_WATER), synced);
        check("native effect ticks create visible drip particles", maximumDrips > 0, maximumDrips);
        try (var screenshot = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            screenshot.writeToFile(mc.gameDirectory.toPath().resolve("wet-dripping-water.png"));
        }
        visualDone = true;
    }

    private void observeSteam(Minecraft mc) throws Exception {
        mc.options.setCameraType(CameraType.FIRST_PERSON); mc.player.setYRot(0); mc.player.setXRot(16);
        maximumClouds = Math.max(maximumClouds, particles(mc, "net.minecraft.client.particle.PlayerCloudParticle"));
        if (++steamTicks < 8) return;
        int remaining = duration(mc.player);
        check("evaporation's shortened Wet lifetime synchronizes to the real player", remaining > 430 && remaining <= 460, remaining);
        check("evaporation creates native white cloud steam particles", maximumClouds > 0, maximumClouds);
        try (var screenshot = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            screenshot.writeToFile(mc.gameDirectory.toPath().resolve("wet-evaporation-steam.png"));
        }
        steamDone = true;
    }

    @SuppressWarnings("unchecked")
    private static List<ParticleOptions> synchronizedParticles(LivingEntity entity) throws Exception {
        var field = LivingEntity.class.getDeclaredField("DATA_EFFECT_PARTICLES"); field.setAccessible(true);
        return entity.getEntityData().get((EntityDataAccessor<List<ParticleOptions>>)field.get(null));
    }

    private static int particles(Minecraft mc, String classPrefix) throws Exception {
        var field = mc.particleEngine.getClass().getDeclaredField("particles"); field.setAccessible(true);
        var particles = (Map<?, ?>)field.get(mc.particleEngine);
        int count = 0;
        for (Object value : particles.values()) if (value instanceof Iterable<?> queue)
            for (Object particle : queue) {
                for (Class<?> type = particle.getClass(); type != null; type = type.getSuperclass()) {
                    if (type.getName().startsWith(classPrefix)) { count++; break; }
                }
            }
        return count;
    }

    private void close(String name, double actual, double expected) {
        check(name, Math.abs(actual - expected) < 0.001, actual + " expected " + expected);
    }

    private void check(String name, boolean ok, Object detail) {
        var result = new LinkedHashMap<String, Object>(); result.put("name", name); result.put("status", ok ? "passed" : "failed");
        if (!ok) result.put("detail", String.valueOf(detail)); checks.add(result);
        LogUtils.getLogger().info("Wet {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }

    private void finish(Minecraft mc) {
        finished = true;
        var report = new LinkedHashMap<String, Object>();
        report.put("status", done && index == steps.size() && checks.stream().allMatch(c -> c.get("status").equals("passed")) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("checks", checks);
        report.put("maximumNativeDripParticles", maximumDrips);
        report.put("maximumNativeCloudParticles", maximumClouds);
        report.put("notCovered", List.of("unrelated spells", "dedicated-server integration"));
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("wet-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("Wet smoke report", error); }
        if (mc.level != null) mc.level.disconnect(); mc.disconnect(); mc.stop();
    }
}
