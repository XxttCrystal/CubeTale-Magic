package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.mana.Mana;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.registry.Spells;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Focused real-client fixtures for ripple foundations and the registered spell. */
public final class RippleSmokeClient {
    // Development fixture isolates staged-channel timing; the registered spell is exercised below.
    public static final net.neoforged.neoforge.registries.DeferredRegister<Spell> SPELLS =
            net.neoforged.neoforge.registries.DeferredRegister.create(Spells.REGISTRY_KEY, ContentSmokeMod.ID);
    private static final List<Long> RESOLVES = new ArrayList<>();
    private static final List<CastEndReason> ENDINGS = new ArrayList<>();
    private static final net.neoforged.neoforge.registries.DeferredHolder<Spell, Spell> PROBE = SPELLS.register("channel_probe", () ->
            new Spell(SpellProperties.builder(CastMode.CONTINUOUS).warmupTicks(4).chantTicks(160).resolveInterval(15)
                    .interrupt(SpellInterruptRules.DEFAULT.withDamage(true)).channelInterrupt(SpellInterruptRules.NONE)
                    .manaCost(30).manaCostPerLevel(6).cooldown(300).level(1, 10).build()) {
                @Override public TargetRule targetRule() { return TargetRule.NONE; }
                @Override public void onResolve(SpellCastContext context) { RESOLVES.add(context.level().getGameTime()); }
                @Override public void onComplete(SpellCastContext context, CastEndReason reason) { ENDINGS.add(reason); }
            });
    static final net.neoforged.neoforge.registries.DeferredHolder<Spell, Spell> CHARGE = SPELLS.register("input_charge_probe", () ->
            new Spell(SpellProperties.builder(CastMode.CHARGE_HOLD).chantTicks(20).minCharge(0)
                    .manaCost(5).cooldown(40).interrupt(SpellInterruptRules.NONE).build()) {
                @Override public TargetRule targetRule() { return TargetRule.NONE; }
                @Override public void onResolve(SpellCastContext context) {}
            });
    private final List<Map<String, Object>> checks = new CopyOnWriteArrayList<>();
    private final String world = "ripple-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 240_000_000_000L;
    private volatile boolean connected, done;
    private boolean requested, finished;
    private int stage, ticks;
    private long castStarted, channelStarted;
    private Pig wet;
    private final RippleSpellSmokeClient formal = new RippleSpellSmokeClient(this::check);
    private final TapChannelInputSmokeClient inputs = new TapChannelInputSmokeClient(this::check);

    public RippleSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        NeoForge.EVENT_BUS.addListener(this::clientTick);
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!connected || done || event.getServer().getPlayerList().getPlayers().isEmpty()) return;
        ServerPlayer player = event.getServer().getPlayerList().getPlayers().getFirst();
        if (player.tickCount < 60) return;
        try {
            if (stage == 0) {
                terrain(player.serverLevel());
                wet = EntityType.PIG.create(player.serverLevel());
                Objects.requireNonNull(wet).setPos(0.5, -60, 2.5); wet.setNoAi(true);
                player.serverLevel().addFreshEntity(wet);
                wet.getAttribute(ModAttributes.get("water_damage_resistance")).setBaseValue(0.4);
                wet.getAttribute(ModAttributes.get("lightning_damage_resistance")).setBaseValue(0.4);
                wet.getAttribute(ModAttributes.get("crit_chance")).setBaseValue(0.5);
                wet.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.2);
                wet.addEffect(new MobEffectInstance(ContentEffects.WET, 180, 0));
                wetValues("wet I", true);
                wet.removeEffect(ContentEffects.WET); wetValues("removed wet I", false);
                wet.addEffect(new MobEffectInstance(ContentEffects.WET, 180, 9));
                wetValues("wet X has the same strength", true);
                wet.removeEffect(ContentEffects.WET); wetValues("removed wet X", false);
                wet.addEffect(new MobEffectInstance(ContentEffects.WET, 5, 0));
                stage++; ticks = 0;
            } else if (stage == 1 && ++ticks >= 7) {
                check("wet expires through the native effect tick", !wet.hasEffect(ContentEffects.WET), wet.getActiveEffects());
                wetValues("expired wet", false);
                wet.addEffect(new MobEffectInstance(ContentEffects.WET, 180, 0));
                player.teleportTo(0.5, -60, 0.5);
                player.setYRot(0); player.setXRot(25);
                player.addEffect(new MobEffectInstance(ContentEffects.WET, 180, 0));
                player.serverLevel().setDayTime(6000);
                stage++; ticks = 0;
            } else if (stage == 2 && ++ticks >= 30) {
                player.removeEffect(ContentEffects.WET);
                player.getAttribute(ModAttributes.get("max_mana")).setBaseValue(1000);
                player.getAttribute(ModAttributes.get("mana_regen")).setBaseValue(0); Mana.set(player, 1000);
                check("warmup probe starts", SpellCaster.cast(player, PROBE, CastSource.API, 1).succeeded(), "");
                check("opening phase is a warmup", SpellCaster.activeCast(player).orElseThrow().channelWarmup(), "");
                player.invulnerableTime = 0; player.hurt(player.damageSources().generic(), 1);
                check("damage interrupts only the opening warmup", !SpellCaster.isCasting(player)
                        && ENDINGS.equals(List.of(CastEndReason.INTERRUPTED_DAMAGE)) && RESOLVES.isEmpty(), ENDINGS);
                close("interrupted warmup is free", Mana.get(player), 1000);
                check("interrupted warmup has no cooldown", SpellCaster.cooldown(player, PROBE) == 0, "");
                RESOLVES.clear(); ENDINGS.clear(); stage++; ticks = 0;
            } else if (stage == 3) {
                if (ticks++ == 0) {
                    castStarted = player.serverLevel().getGameTime();
                    check("second warmup starts", SpellCaster.cast(player, PROBE, CastSource.API, 1).succeeded(), "");
                } else if (ticks >= 5) {
                    var context = SpellCaster.activeCast(player).orElseThrow();
                    check("four ticks enter the real channel with an immediate first resolve", context.channeling()
                            && RESOLVES.size() == 1 && RESOLVES.getFirst() - castStarted == 4, RESOLVES);
                    close("channel begins with one payment", Mana.get(player), 970);
                    close("empty channel rules remove warmup movement slow", player.getAttributeValue(Attributes.MOVEMENT_SPEED),
                            player.getAttribute(Attributes.MOVEMENT_SPEED).getBaseValue());
                    player.invulnerableTime = 0; player.hurt(player.damageSources().generic(), 1);
                    player.teleportTo(player.getX() + 2, player.getY(), player.getZ());
                    check("damage and movement leave the channel active", SpellCaster.isCasting(player) && ENDINGS.isEmpty(), ENDINGS);
                    channelStarted = RESOLVES.getFirst(); stage++; ticks = 0;
                }
            } else if (stage == 4) {
                if (!SpellCaster.isCasting(player)) {
                    check("full eight second channel ends exactly once", ENDINGS.equals(List.of(CastEndReason.COMPLETED))
                            && player.serverLevel().getGameTime() - channelStarted == 160, ENDINGS);
                    check("first shot plus ten intervals gives eleven resolves", RESOLVES.size() == 11, RESOLVES);
                    for (int i = 1; i < RESOLVES.size(); i++) close("resolve interval " + i, RESOLVES.get(i) - RESOLVES.get(i - 1), 15);
                    close("full channel charges each of eleven resolves", Mana.get(player), 670);
                    close("cooldown starts after channel completion", SpellCaster.cooldown(player, PROBE), 300);
                    SpellCaster.clearCooldowns(player); Mana.set(player, 1000); RESOLVES.clear(); ENDINGS.clear();
                    player.getAttribute(ModAttributes.get("charge_speed")).setBaseValue(1000);
                    player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(2);
                    check("accelerated warmup starts", SpellCaster.cast(player, PROBE, CastSource.API, 1).succeeded(), "");
                    castStarted = player.serverLevel().getGameTime(); stage++; ticks = 0;
                } else if (++ticks > 180) throw new AssertionError("channel did not end");
            } else if (stage == 5 && ++ticks >= 1) {
                check("warmup respects charge speed and chant multiplier", RESOLVES.size() == 1
                        && RESOLVES.getFirst() - castStarted == 1 && SpellCaster.activeCast(player).orElseThrow().channeling(), RESOLVES);
                stage++; ticks = 0;
            } else if (stage == 6 && ++ticks >= 16) {
                check("channel cadence stays on real ticks after accelerated warmup", RESOLVES.size() == 2
                        && RESOLVES.get(1) - RESOLVES.getFirst() == 15, RESOLVES);
                check("release stops the paid channel", SpellCaster.release(player) && !SpellCaster.isCasting(player)
                        && ENDINGS.equals(List.of(CastEndReason.COMPLETED)), ENDINGS);
                close("released channel keeps both pulse payments", Mana.get(player), 940);
                close("released channel receives normal cooldown", SpellCaster.cooldown(player, PROBE), 300);
                SpellCaster.clearCooldowns(player); Mana.set(player, 1000); RESOLVES.clear(); ENDINGS.clear();
                player.getAttribute(ModAttributes.get("charge_speed")).setBaseValue(1);
                player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(1);
                check("release test warmup starts", SpellCaster.cast(player, PROBE, CastSource.API, 1).succeeded(), "");
                check("release can end an unpaid warmup", SpellCaster.release(player) && ENDINGS.equals(List.of(CastEndReason.RELEASED_EARLY))
                        && RESOLVES.isEmpty(), ENDINGS);
                close("released warmup remains free", Mana.get(player), 1000);
                close("released warmup has no cooldown", SpellCaster.cooldown(player, PROBE), 0);
                RESOLVES.clear(); ENDINGS.clear();
                player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(0);
                castStarted = player.serverLevel().getGameTime();
                check("zero warmup multiplier starts the channel immediately", SpellCaster.cast(player, PROBE, CastSource.API, 1).succeeded()
                        && RESOLVES.equals(List.of(castStarted)) && SpellCaster.activeCast(player).orElseThrow().channeling(), RESOLVES);
                close("zero warmup multiplier still pays for its first pulse", Mana.get(player), 970);
                check("zero warmup does not complete the eight second channel", SpellCaster.isCasting(player), "");
                SpellCaster.release(player);
                player.getAttribute(ModAttributes.get("chant_time_multiplier")).setBaseValue(1);
                player.addEffect(new MobEffectInstance(ContentEffects.WET, 180, 0));
                stage++; ticks = 0;
            } else if (stage == 7 && ++ticks >= 10) {
                stage++; ticks = 0;
            } else if (stage == 8 && formal.tick(player)) {
                stage++;
            } else if (stage == 9 && inputs.tick(player)) {
                player.addEffect(new MobEffectInstance(ContentEffects.WET, 180, 0));
                stage++; done = true;
            }
        } catch (Throwable error) {
            check("server fixtures", false, error); LogUtils.getLogger().error("Ripple fixtures", error); done = true;
        }
    }

    private void terrain(ServerLevel level) {
        // Explicit test terrain loading is confined to this fixture. The runtime motion never loads chunks.
        for (int x = 10; x <= 24; x++) for (int z = -3; z <= 3; z++) {
            level.getChunk(new BlockPos(x, -60, z));
            for (int y = -60; y <= -55; y++) level.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(x, -61, z), Blocks.STONE.defaultBlockState());
        }
        var flat = travel(level, new Vec3(12.5, -59.9999, 0.5), new Vec3(1, 0, 0), 24);
        close("flat motion advances six blocks", flat.position().x, 18.5);
        check("flat motion does not reflect", flat.reflections() == 0 && !flat.stopped(), flat);

        for (int z = -2; z <= 2; z++) level.setBlockAndUpdate(new BlockPos(16, -60, z), Blocks.STONE.defaultBlockState());
        var step = travel(level, new Vec3(15, -59.9999, 0.5), new Vec3(1, 0, 0), 6);
        close("one full block is crossed", step.position().x, 16.5);
        close("one full block uses its actual top", step.position().y, -58.9999);
        check("one full block does not reflect", step.reflections() == 0, step);
        var down = travel(level, step.position(), step.direction(), 6);
        close("one block descent returns to the lower ground", down.position().y, -59.9999);
        for (int z = -2; z <= 2; z++) level.setBlockAndUpdate(new BlockPos(16, -59, z), Blocks.STONE.defaultBlockState());
        var wall = travel(level, new Vec3(15, -59.9999, 0.5), new Vec3(1, 0, 0), 12);
        check("two block wall reflects and keeps the remaining distance", wall.direction().x < -0.99
                && wall.reflections() == 1 && wall.position().x < 15 && !wall.stopped(), wall);
        close("wall reflection remains at the lower ground", wall.position().y, -59.9999);
        var inside = SurfaceWaveMotion.advance(level, new Vec3(15.96, -59.9999, 0.5), new Vec3(1, 0, 0), 0.25, 0.08, 0.5, 1);
        check("embedded wave samples stop instead of tunnelling", inside.stopped() && inside.segments().isEmpty(), inside);

        for (int z = -2; z <= 2; z++) {
            level.setBlockAndUpdate(new BlockPos(16, -59, z), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(15, -59, z), Blocks.STONE.defaultBlockState());
        }
        var roof = travel(level, new Vec3(15, -59.9999, 0.5), new Vec3(1, 0, 0), 8);
        check("overhead obstruction prevents stepping through the ceiling", roof.reflections() == 1 && roof.position().x < 16, roof);
        for (int z = -2; z <= 2; z++) {
            level.setBlockAndUpdate(new BlockPos(15, -59, z), Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(new BlockPos(16, -60, z), Blocks.STONE_SLAB.defaultBlockState());
        }
        var slab = travel(level, new Vec3(15, -59.9999, 0.5), new Vec3(1, 0, 0), 6);
        close("half slab uses half-block top", slab.position().y, -59.4999);
        check("half slab is not a wall", slab.reflections() == 0, slab);
        level.setBlockAndUpdate(new BlockPos(16, -60, 0), Blocks.STONE_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, net.minecraft.core.Direction.NORTH).setValue(StairBlock.HALF, Half.BOTTOM));
        var lowStair = travel(level, new Vec3(15, -59.9999, 0.75), new Vec3(1, 0, 0), 6);
        close("stair low side remains on the half-height tread", lowStair.position().y, -59.4999);
        var stair = travel(level, new Vec3(15, -59.9999, 0.25), new Vec3(1, 0, 0), 6);
        check("stair high side can try more than the first half-block top", stair.reflections() == 0 && stair.position().x > 16.4, stair);
        close("stair high side reaches full height", stair.position().y, -58.9999);
        var above = SurfaceWaveMotion.advance(level, new Vec3(12.5, level.getMaxBuildHeight() - 1.2, 0.5),
                new Vec3(1, 0, 0), 0.25, 0.08, 0.5, 1);
        check("unused step space above the world does not block horizontal travel", !above.stopped()
                && above.position().x > 12.7, above);
        Vec3 reflected = SurfaceWaveMotion.reflect(new Vec3(0.6, 0, 0.8), new Vec3(-1, 0, 0));
        close("oblique reflection preserves the tangent", reflected.z, 0.8);
        close("oblique reflection reverses the normal component", reflected.x, -0.6);
    }

    private SurfaceWaveMotion.Result travel(ServerLevel level, Vec3 start, Vec3 direction, int count) {
        int reflections = 0; boolean stopped = false;
        var segments = new ArrayList<SurfaceWaveMotion.Segment>();
        for (int i = 0; i < count && !stopped; i++) {
            var next = SurfaceWaveMotion.advance(level, start, direction, 0.25, 0.08, 0.5, 1);
            start = next.position(); direction = next.direction(); reflections += next.reflections();
            stopped = next.stopped(); segments.addAll(next.segments());
        }
        return new SurfaceWaveMotion.Result(start, direction, segments, reflections, stopped);
    }

    private void wetValues(String name, boolean active) {
        close(name + " water resistance", ModAttributes.value(wet, "water_damage_resistance"), active ? 0.3 : 0.4);
        close(name + " lightning resistance", ModAttributes.value(wet, "lightning_damage_resistance"), active ? 0.2 : 0.4);
        close(name + " speed", wet.getAttributeValue(Attributes.MOVEMENT_SPEED), active ? 0.19 : 0.2);
        close(name + " critical chance", ModAttributes.value(wet, "crit_chance"), active ? 0.4 : 0.5);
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
                        new LevelSettings(world, GameType.SURVIVAL, false, Difficulty.PEACEFUL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT), new WorldOptions(29L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            if (mc.level == null || mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null) return;
            connected = true;
            formal.clientTick(mc);
            inputs.clientTick(mc);
            if (done) {
                check("wet effect and custom icon reach the real client", mc.player.hasEffect(ContentEffects.WET)
                        && mc.getResourceManager().getResource(net.minecraft.resources.ResourceLocation.parse(
                                "cube_magic_content:textures/mob_effect/wet.png")).isPresent(), mc.player.getActiveEffects());
                try (var screenshot = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                    screenshot.writeToFile(mc.gameDirectory.toPath().resolve("ripple-wet.png"));
                }
                finish(mc);
            }
        } catch (Throwable error) { check("client fixtures", false, error); LogUtils.getLogger().error("Ripple client", error); finish(mc); }
    }

    private void close(String name, double actual, double expected) { check(name, Math.abs(actual - expected) < 0.001, actual + " expected " + expected); }
    private void check(String name, boolean ok, Object detail) {
        var result = new LinkedHashMap<String, Object>(); result.put("name", name); result.put("status", ok ? "passed" : "failed");
        if (!ok) result.put("detail", String.valueOf(detail)); checks.add(result);
        LogUtils.getLogger().info("Ripple {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }
    private void finish(Minecraft mc) {
        finished = true;
        var report = new LinkedHashMap<String, Object>(); report.put("status", done && stage == 10
                && checks.stream().allMatch(c -> c.get("status").equals("passed")) ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString()); report.put("checks", checks);
        report.put("notCovered", List.of("unrelated spells", "dedicated-server integration"));
        try (var writer = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("ripple-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, writer);
        } catch (Exception error) { LogUtils.getLogger().error("Ripple smoke report", error); }
        if (mc.level != null) mc.level.disconnect(); mc.disconnect(); mc.stop();
    }
}
