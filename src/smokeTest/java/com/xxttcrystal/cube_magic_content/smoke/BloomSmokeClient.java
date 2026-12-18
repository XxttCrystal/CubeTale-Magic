package com.xxttcrystal.cube_magic_content.smoke;

import com.google.gson.GsonBuilder;
import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.entity.BloomFlower;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwave;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwaves;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.ShockwaveRenderer;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Focused check of the 花之绽放 flower model and the library shockwave effect only: builder/codec maths, flower
 * lifecycle (blooms, three waves, withers, discarded), server-sent waves reaching the client, and screenshots of the
 * flower stages plus a panel of wave variants (colour change, fixed colour, alpha, inward, smooth, vanilla sprite,
 * vertical). Report: {@code runs/bloom-smoke/bloom-smoke-report.json}.
 */
public final class BloomSmokeClient {
    private static final Vec3 FLOWER = new Vec3(0.5, -60, 4.5);
    private final List<Map<String, Object>> checks = new ArrayList<>();
    private final Map<String, Object> evidence = new LinkedHashMap<>();
    private final String worldName = "bloom-smoke-" + UUID.randomUUID();
    private final long deadline = System.nanoTime() + 240_000_000_000L;
    private boolean requested, finished, spawned, panel;
    private int tick, panelTick, wavesAtSpawn;
    private final List<Integer> shotAges = new ArrayList<>(List.of(3, 12, 14, 32, 53, 112));
    private int seenFlowerTicks;
    private boolean sawDiscard;

    public BloomSmokeClient() {
        NeoForge.EVENT_BUS.addListener(this::clientTick);
    }

    private void maths() {
        Shockwave out = Shockwave.builder().outward(1, 5).duration(20).color(0xFF0000, 0x0000FF).alpha(1, 0).build();
        check("outward radius eases from start to end", out.radius(0) == 1 && out.radius(1) == 5 && out.radius(0.5f) > 3, out.radius(0.5f));
        check("colour and alpha interpolate", out.argb(0) == 0xFFFF0000 && out.argb(1) == 0x000000FF
                && (out.argb(0.5f) >>> 24) > 100 && (out.argb(0.5f) >>> 24) < 155, Integer.toHexString(out.argb(0.5f)));
        Shockwave fixed = Shockwave.builder().color(0x55AA33).alpha(0.5f).build();
        check("fixed colour and alpha stay constant", fixed.argb(0) == fixed.argb(0.7f) && (fixed.argb(0) >>> 24) == 128,
                Integer.toHexString(fixed.argb(0.7f)));
        Shockwave in = Shockwave.builder().inward(4, 0.5f).easing(Shockwave.Easing.LINEAR).duration(10).build();
        check("inward wave shrinks", !in.outward() && in.radius(0) == 4 && in.radius(0.5f) == 2.25f && in.radius(1) == 0.5f, in.radius(0.5f));
        Shockwave fast = Shockwave.builder().outward(0, 6).speed(0.5f).build();
        check("speed derives duration", fast.duration() == 12, fast.duration());
        boolean rejected;
        try {
            Shockwave.builder().inward(1, 3);
            rejected = false;
        } catch (IllegalArgumentException e) {
            rejected = true;
        }
        check("inward with growing radius rejected", rejected, "");
        Shockwave sprite = Shockwave.builder().vanillaSonicBoom().additive().duration(8).build();
        check("sprite frames advance", sprite.frame(0).getPath().endsWith("sonic_boom_9.png")
                && sprite.frame(0.99f).getPath().endsWith("sonic_boom_12.png"), sprite.frames());
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        Shockwave.STREAM_CODEC.encode(buf, sprite);
        Shockwave back = Shockwave.STREAM_CODEC.decode(buf);
        buf.release();
        check("codec round trip", back.equals(sprite), back);
        FriendlyByteBuf buf2 = new FriendlyByteBuf(Unpooled.buffer());
        Shockwave.STREAM_CODEC.encode(buf2, BloomFlower.WAVE);
        check("codec round trip pixel wave", Shockwave.STREAM_CODEC.decode(buf2).equals(BloomFlower.WAVE), "");
        buf2.release();
        int small = ShockwaveRenderer.pixelCount(BloomFlower.WAVE, 0), large = ShockwaveRenderer.pixelCount(BloomFlower.WAVE, 1);
        evidence.put("bloomWavePixels", small + " -> " + large);
        check("pixel ring grows with radius", small > 0 && large > small * 2, small + " -> " + large);
        check("flower waves within life", BloomFlower.waveTick(BloomFlower.WAVES - 1) + BloomFlower.WAVE.duration()
                < BloomFlower.LIFETIME - BloomFlower.WITHER, BloomFlower.waveTick(BloomFlower.WAVES - 1));
    }

    private void spawnPanel(Minecraft mc) {
        var level = mc.level;
        int life = 60;
        // Row 1 (far): colour change, fixed colour translucent, additive, inward.
        Shockwaves.spawn(level, new Vec3(-3.5, -60, 9), Shockwave.builder().outward(0.2f, 2.2f).duration(life)
                .easing(Shockwave.Easing.LINEAR).color(0x98C440, 0xFD87CF).alpha(1).width(0.4f).pixel(8).build());
        Shockwaves.spawn(level, new Vec3(1, -60, 9), Shockwave.builder().outward(0.2f, 2.2f).duration(life)
                .easing(Shockwave.Easing.LINEAR).color(0x2CE3EB).alpha(0.45f).width(0.4f).pixel(8).edgeShading(false).build());
        Shockwaves.spawn(level, new Vec3(5.5, -60, 9), Shockwave.builder().inward(2.6f, 0.2f).duration(life)
                .easing(Shockwave.Easing.LINEAR).color(0xFFB040).alpha(1).width(0.4f).pixel(8).build());
        // Row 2 (near): smooth additive, vanilla sonic boom sprite, 16 px density, vertical ring facing the camera.
        Shockwaves.spawn(level, new Vec3(-3.5, -60, 5.5), Shockwave.builder().outward(0.2f, 2.2f).duration(life)
                .easing(Shockwave.Easing.LINEAR).color(0x7FB2FF).alpha(0.9f).width(0.5f).smooth().additive().build());
        Shockwaves.spawn(level, new Vec3(1, -60, 5.5), Shockwave.builder().outward(0.2f, 2.2f).duration(life)
                .easing(Shockwave.Easing.LINEAR).color(0xFFFFFF).alpha(1).vanillaSonicBoom().build());
        Shockwaves.spawn(level, new Vec3(5.5, -60, 5.5), Shockwave.builder().outward(0.2f, 2.2f).duration(life)
                .easing(Shockwave.Easing.LINEAR).color(0xE05050).alpha(1).width(0.3f).pixel(16).build());
        Shockwaves.spawn(level, new Vec3(1, -57.5, 12), new Vec3(0, 0, -1), Shockwave.builder().outward(0.2f, 1.6f)
                .duration(life).easing(Shockwave.Easing.LINEAR).color(0xB070FF).alpha(1).width(0.3f).pixel(8).build());
    }

    private void clientTick(ClientTickEvent.Post event) {
        if (finished) return;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (System.nanoTime() > deadline) throw new AssertionError("timeout");
            if (!requested && mc.getOverlay() == null && mc.screen != null && (mc.screen instanceof TitleScreen
                    || mc.screen.getClass().getSimpleName().equals("AccessibilityOnboardingScreen"))) {
                requested = true;
                mc.options.pauseOnLostFocus = false;
                mc.options.onboardAccessibility = false;
                mc.options.hideGui = true;
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                mc.options.save();
                mc.createWorldOpenFlows().createFreshLevel(worldName,
                        new LevelSettings(worldName, GameType.CREATIVE, false, Difficulty.PEACEFUL, false,
                                new GameRules(), WorldDataConfiguration.DEFAULT),
                        new WorldOptions(13L, false, false),
                        a -> a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(), new TitleScreen());
            }
            var server = mc.getSingleplayerServer();
            if (mc.level == null || mc.player == null || server == null || mc.screen != null) return;
            tick++;
            if (tick == 1) {
                maths();
                server.execute(() -> {
                    ServerLevel level = server.overworld();
                    level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
                    level.setDayTime(6000);
                    var player = server.getPlayerList().getPlayers().getFirst();
                    player.getAbilities().flying = true;
                    player.teleportTo(level, 0.5, -57.6, -1.2, 0, 32);
                    player.onUpdateAbilities();
                });
            }
            mc.player.setYRot(0);
            mc.player.setXRot(32);
            if (tick == 60) {
                wavesAtSpawn = ShockwaveRenderer.addedCount();
                server.execute(() -> {
                    ServerLevel level = server.overworld();
                    BloomFlower flower = ContentEntities.BLOOM_FLOWER.get().create(level);
                    flower.moveTo(FLOWER.x, FLOWER.y, FLOWER.z, 0, 0);
                    level.addFreshEntity(flower);
                });
            }
            BloomFlower flower = mc.level.getEntitiesOfClass(BloomFlower.class, mc.player.getBoundingBox().inflate(16))
                    .stream().findFirst().orElse(null);
            if (flower != null) {
                spawned = true;
                seenFlowerTicks++;
                if (!shotAges.isEmpty() && flower.age() >= shotAges.getFirst()) {
                    int age = shotAges.removeFirst();
                    shot(mc, "bloom-flower-age-" + age + ".png");
                    evidence.put("shot age " + age, "wavesLive=" + ShockwaveRenderer.activeCount() + " radii=" + ShockwaveRenderer.radii(0));
                }
            } else if (spawned && !panel) {
                sawDiscard = true;
                int waves = ShockwaveRenderer.addedCount() - wavesAtSpawn;
                check("flower seen on the client for its life", seenFlowerTicks >= BloomFlower.LIFETIME - 5
                        && seenFlowerTicks <= BloomFlower.LIFETIME + 25, seenFlowerTicks);
                check("server sent two rings per wave, three waves", waves == BloomFlower.WAVES * 2, waves);
                check("all stage screenshots taken", shotAges.isEmpty(), shotAges);
                check("flower removed after withering", sawDiscard, "");
                panel = true;
                ShockwaveRenderer.clear();
                spawnPanel(mc);
                check("client-side spawn adds waves", ShockwaveRenderer.activeCount() == 7, ShockwaveRenderer.activeCount());
            }
            if (panel && ++panelTick == 30) {
                evidence.put("panel radii", ShockwaveRenderer.radii(0).toString());
                shot(mc, "shockwave-panel.png");
            }
            if (panel && panelTick == 75) {
                check("panel waves expired", ShockwaveRenderer.activeCount() == 0, ShockwaveRenderer.activeCount());
                finish(mc);
            }
        } catch (Throwable error) {
            check("client fatal", false, error.toString());
            LogUtils.getLogger().error("Bloom smoke failure", error);
            finish(mc);
        }
    }

    private void check(String name, boolean ok, Object detail) {
        var entry = new LinkedHashMap<String, Object>();
        entry.put("name", name);
        entry.put("status", ok ? "passed" : "failed");
        if (!ok) entry.put("detail", String.valueOf(detail));
        checks.add(entry);
        LogUtils.getLogger().info("Bloom smoke {}: {} {}", ok ? "PASS" : "FAIL", name, ok ? "" : detail);
    }

    private static void shot(Minecraft mc, String file) throws Exception {
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(mc.gameDirectory.toPath().resolve(file));
        }
    }

    private void finish(Minecraft mc) {
        if (finished) return;
        finished = true;
        var report = new LinkedHashMap<String, Object>();
        boolean passed = !checks.isEmpty() && checks.stream().allMatch(c -> c.get("status").equals("passed")) && panelTick >= 75;
        report.put("status", passed ? "passed" : "failed");
        report.put("completedAt", Instant.now().toString());
        report.put("checks", checks);
        report.put("evidence", evidence);
        try (var w = Files.newBufferedWriter(mc.gameDirectory.toPath().resolve("bloom-smoke-report.json"), StandardCharsets.UTF_8)) {
            new GsonBuilder().setPrettyPrinting().create().toJson(report, w);
        } catch (Exception e) {
            LogUtils.getLogger().error("bloom report", e);
        }
        if (mc.level != null) mc.level.disconnect();
        mc.disconnect();
        mc.stop();
    }
}
