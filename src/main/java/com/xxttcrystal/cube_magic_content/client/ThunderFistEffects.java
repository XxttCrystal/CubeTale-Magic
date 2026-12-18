package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.network.ThunderFistPayload;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.PixelLightningRenderer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * 奔雷连拳 lightning: one-pixel square-section blocks joined into jagged strands. Layers use independent colours,
 * opacity and spacing from the local client config. The path grows, re-jitters each tick and fades as before.
 */
@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT)
public final class ThunderFistEffects {
    private static final int LIFETIME = 7, GROW = 2, MAX = 48;
    private static final double SEGMENT_LENGTH = 0.75;
    private static final ArrayDeque<Burst> BURSTS = new ArrayDeque<>();
    private static ClientLevel burstLevel;

    private record Burst(int entityId, Vec3 from, List<Vec3> ends, int seed, long start) {}

    private ThunderFistEffects() {}

    public static void add(ThunderFistPayload payload) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        if (burstLevel != level) {
            BURSTS.clear();
            burstLevel = level;
        }
        if (BURSTS.size() >= MAX) BURSTS.removeFirst();
        BURSTS.addLast(new Burst(payload.entityId(), payload.from(), List.copyOf(payload.ends()), payload.seed(), level.getGameTime()));
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (burstLevel != minecraft.level) {
            BURSTS.clear();
            burstLevel = minecraft.level;
        }
        if (minecraft.level == null) {
            BURSTS.clear();
            return;
        }
        long now = minecraft.level.getGameTime();
        BURSTS.removeIf(burst -> now - burst.start() > LIFETIME || now < burst.start());
        if (BURSTS.isEmpty()) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        Matrix4f matrix = pose.last().pose();
        MultiBufferSource.BufferSource buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer consumer = buffers.getBuffer(PixelLightningRenderer.renderType());
        var style = ThunderFistVisualConfig.style();
        for (Burst burst : BURSTS) {
            float age = now - burst.start() + partial;
            float reach = Math.min(1, age / GROW);
            float fade = Math.max(0, (age - GROW) / (LIFETIME - GROW));
            if (fade >= 1) continue;
            // Re-rolled each tick so the current flickers instead of standing still.
            long tick = now - burst.start();
            // The local caster in first person sees the strands begin a little ahead, so they never cover the view.
            boolean own = minecraft.options.getCameraType().isFirstPerson() && minecraft.player != null
                    && minecraft.player.getId() == burst.entityId();
            for (int i = 0; i < burst.ends().size(); i++) {
                RandomSource random = RandomSource.create(burst.seed() * 31L + i * 977L + tick * 7919L);
                Vec3 end = burst.ends().get(i);
                Vec3 from = own ? burst.from().lerp(end, Math.min(0.45, 0.9 / Math.max(0.9, end.distanceTo(burst.from())))) : burst.from();
                List<Vec3> points = strand(from, end, reach, 0.13, random);
                PixelLightningRenderer.draw(consumer, matrix, camera, points, style, 1 - fade);
            }
        }
        pose.popPose();
        buffers.endBatch(PixelLightningRenderer.renderType());
    }

    /** Jagged points from {@code a} towards {@code b}, cut at {@code reach} (0..1); the ends stay pinned. */
    private static List<Vec3> strand(Vec3 a, Vec3 b, float reach, double jitter, RandomSource random) {
        Vec3 axis = b.subtract(a);
        double length = axis.length();
        int steps = Math.max(1, (int) Math.ceil(length / SEGMENT_LENGTH));
        List<Vec3> points = new ArrayList<>(steps + 1);
        points.add(a);
        for (int s = 1; s <= steps; s++) {
            double t = (double) s / steps;
            if (t > reach + 1e-6) {
                points.add(a.add(axis.scale(reach)));
                break;
            }
            Vec3 p = a.add(axis.scale(t));
            if (s < steps) p = p.add((random.nextDouble() - 0.5) * 2 * jitter, (random.nextDouble() - 0.5) * 2 * jitter,
                    (random.nextDouble() - 0.5) * 2 * jitter);
            points.add(p);
        }
        return points;
    }
}
