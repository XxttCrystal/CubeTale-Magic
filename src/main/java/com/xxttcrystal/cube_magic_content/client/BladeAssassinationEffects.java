package com.xxttcrystal.cube_magic_content.client;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.network.BladeAssassinationPayload;
import com.xxttcrystal.cube_magic_content.spell.BladeAssassinationSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.PixelLightning;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.ScreenFlash;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.BladeTrailRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.PixelLightningRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.ScreenFlashRenderer;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Client-side 3D VFX for Blade Assassination:
 * - On cast: a dramatic sweeping three-claw dragon swipe tearing through the air in front of the caster,
 *   paired with three crackling dark-violet lightning arcs along the claw lanes.
 * - On hit: three crisp parallel diagonal claw-rend slashes across the victim with a short void spark.
 */
@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT)
public final class BladeAssassinationEffects {
    private static final int CAST_DURATION = 10;
    private static final int HIT_DURATION = 8;

    private static final ScreenFlash CAST_FLASH = new ScreenFlash(1, 5, 0, 0xAA4CFF, 0.13f, 0f);
    private static final PixelLightning CLAW_SPARK = new PixelLightning(List.of(
            new PixelLightning.Layer(0xB54AFF, 0.94f, 0),
            new PixelLightning.Layer(0xDC8CFF, 0.58f, 0),
            new PixelLightning.Layer(0x691FB5, 0.28f, 0.5)
    ));
    private static final PixelLightning CENTER_SPARK = new PixelLightning(List.of(
            new PixelLightning.Layer(0xBF55FF, 0.96f, 0),
            new PixelLightning.Layer(0x9633EF, 0.62f, 0),
            new PixelLightning.Layer(0x8C2AE0, 0.30f, 0.5)
    ));

    private static final List<ActiveEffect> ACTIVE = new ArrayList<>();

    private BladeAssassinationEffects() {}

    public static void add(BladeAssassinationPayload payload) {
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var level = mc.level;
        var rng = new Random(payload.seed());

        Vec3 forward = Vec3.directionFromRotation(payload.pitch(), payload.yaw()).normalize();
        Vec3 right = Vec3.directionFromRotation(0f, payload.yaw() + 90f).normalize();
        Vec3 up = right.cross(forward);
        up = up.lengthSqr() > 1e-8 ? up.normalize() : new Vec3(0, 1, 0);

        if (payload.kind() == BladeAssassinationPayload.KIND_CAST) {
            if (mc.player != null && mc.player.getId() == payload.casterId()) {
                ScreenFlashRenderer.add(CAST_FLASH);
            }
            Vec3 swipeOrigin = payload.origin().add(0, 1.12, 0);

            // Three lightning crackles fanning along the three claw lanes.
            List<List<Vec3>> bolts = new ArrayList<>(3);
            for (int lane = -1; lane <= 1; lane++) {
                Vec3 dir = BladeAssassinationSpell.direction(payload.pitch(), payload.yaw(), lane);
                Vec3 start = swipeOrigin.add(dir.scale(0.65)).add(right.scale(lane * 0.34)).add(up.scale(0.18 - Math.abs(lane) * 0.12));
                Vec3 end = swipeOrigin.add(dir.scale(3.35 + (lane == 0 ? 0.65 : 0.0))).add(up.scale(-0.15 + lane * 0.14));
                bolts.add(jaggedArc(start, end, 6, 0.24, rng));
            }
            ACTIVE.add(new ActiveEffect(level.dimension(), payload.kind(), swipeOrigin, forward, right, up,
                    0, CAST_DURATION, payload.seed(), bolts));

            // Burst of claw-swipe particles sweeping right-to-left across the front arc.
            for (int i = 0; i < 22; i++) {
                double t = i / 21.0;
                double ang = (t - 0.5) * Math.toRadians(104);
                Vec3 dir = forward.scale(Math.cos(ang)).add(right.scale(Math.sin(ang)));
                double yOff = (0.5 - t) * 0.95 + (rng.nextDouble() - 0.5) * 0.38;
                Vec3 pos = swipeOrigin.add(dir.scale(1.55 + rng.nextDouble() * 0.65)).add(up.scale(yOff));
                level.addParticle(i % 3 == 0 ? ParticleTypes.DRAGON_BREATH : ParticleTypes.WITCH,
                        pos.x, pos.y, pos.z,
                        forward.x * 0.16 + (rng.nextDouble() - 0.5) * 0.04,
                        forward.y * 0.16 + (rng.nextDouble() - 0.5) * 0.04,
                        forward.z * 0.16 + (rng.nextDouble() - 0.5) * 0.04);
            }
        } else {
            // Short diagonal rend spark across the hit point.
            Vec3 slashAxis = right.scale(payload.lane() == 1 ? -0.78 : 0.78).add(up.scale(0.62)).normalize();
            Vec3 s0 = payload.origin().subtract(slashAxis.scale(0.95));
            Vec3 s1 = payload.origin().add(slashAxis.scale(0.95));
            List<List<Vec3>> bolts = List.of(jaggedArc(s0, s1, 5, 0.16, rng));

            ACTIVE.add(new ActiveEffect(level.dimension(), payload.kind(), payload.origin(), forward, right, up,
                    payload.lane(), HIT_DURATION, payload.seed(), bolts));

            for (int i = 0; i < 10; i++) {
                double along = (i / 9.0 - 0.5) * 1.4;
                Vec3 p = payload.origin().add(slashAxis.scale(along))
                        .add(forward.scale((rng.nextDouble() - 0.5) * 0.25));
                level.addParticle(i % 2 == 0 ? ParticleTypes.DRAGON_BREATH : ParticleTypes.CRIT,
                        p.x, p.y, p.z,
                        slashAxis.x * 0.08, slashAxis.y * 0.08, slashAxis.z * 0.08);
            }
        }
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        if (ACTIVE.isEmpty()) return;
        var mc = Minecraft.getInstance();
        if (mc.isPaused()) return;
        if (mc.level == null) { ACTIVE.clear(); return; }
        Iterator<ActiveEffect> it = ACTIVE.iterator();
        while (it.hasNext()) {
            ActiveEffect fx = it.next();
            if (++fx.age >= fx.duration) it.remove();
        }
    }

    @SubscribeEvent
    static void clearOnLogout(ClientPlayerNetworkEvent.LoggingOut event) { ACTIVE.clear(); }

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || ACTIVE.isEmpty()) return;
        var mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var dim = mc.level.dimension();
        var camera = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();

        pose.pushPose();
        pose.translate(-camera.x, -camera.y, -camera.z);
        var matrix = pose.last().pose();

        if (BladeTrailRenderer.ready()) {
            var out = buffers.getBuffer(BladeTrailRenderer.flamingRenderType());
            for (ActiveEffect fx : ACTIVE) {
                if (!fx.dimension.equals(dim)) continue;
                float age = fx.age + partial;
                if (fx.kind == BladeAssassinationPayload.KIND_CAST) {
                    renderCastSwipe(out, matrix, fx, age);
                } else {
                    renderHitClawMarks(out, matrix, fx, age);
                }
            }
        }

        var boltOut = buffers.getBuffer(PixelLightningRenderer.renderType());
        boolean drewLightning = false;
        for (ActiveEffect fx : ACTIVE) {
            if (!fx.dimension.equals(dim)) continue;
            float age = fx.age + partial;
            float p = Mth.clamp(age / (fx.duration * 0.65f), 0f, 1f);
            if (p >= 1f) continue;
            float alpha = (1f - p) * (1f - p);
            PixelLightning style = fx.lane == 0 ? CENTER_SPARK : CLAW_SPARK;
            for (List<Vec3> pts : fx.bolts) {
                PixelLightningRenderer.draw(boltOut, matrix, camera, pts, style, alpha);
                drewLightning = true;
            }
        }

        pose.popPose();
        if (drewLightning) buffers.endBatch(PixelLightningRenderer.renderType());
        buffers.endBatch();
    }

    /** Sweeps three bold parallel curved dragon-claw arcs across the caster's front right-to-left. */
    private static void renderCastSwipe(com.mojang.blaze3d.vertex.VertexConsumer out, org.joml.Matrix4f matrix,
                                        ActiveEffect fx, float age) {
        float progress = Mth.clamp(age / fx.duration, 0f, 1f);
        float sweep = 1f - (1f - progress) * (1f - progress) * (1f - progress);
        float alpha = progress < 0.18f ? progress / 0.18f : Mth.clamp(1f - (progress - 0.18f) / 0.82f, 0f, 1f);

        // Diagonal dragon-swipe plane: high-right down to low-left.
        Vec3 tiltRight = fx.right.scale(0.86).add(fx.up.scale(0.51)).normalize();
        Vec3 tiltNormal = fx.up.scale(0.86).subtract(fx.right.scale(0.51)).normalize();

        double arcSpan = Math.toRadians(116);
        double headAngle = -arcSpan * 0.52 + arcSpan * Math.min(1f, sweep * 1.18f);
        double tailAngle = Math.max(-arcSpan * 0.52, headAngle - arcSpan * (0.84 - 0.20 * progress));
        if (headAngle - tailAngle < 0.05) return;

        for (int claw = -1; claw <= 1; claw++) {
            boolean middle = claw == 0;
            // Distinct spacing between the 3 parallel dragon claws, middle claw reaches furthest.
            double radius = (middle ? 3.15 : 2.80) + progress * 0.55;
            double width = (middle ? 0.76 : 0.56) * (1f - 0.32f * progress);
            Vec3 laneOffset = tiltNormal.scale(claw * 0.58).add(fx.forward.scale(middle ? 0.28 : -0.06));

            int steps = 16;
            List<BladeTrailRenderer.Section> outer = new ArrayList<>(steps + 1);
            for (int i = 0; i <= steps; i++) {
                float u = i / (float) steps;
                double ang = Mth.lerp(u, headAngle, tailAngle);
                // Slight inward hook at the leading tip of each claw arc.
                double r = radius * (1.0 - 0.10 * Math.pow(Math.max(0, 0.28 - u) / 0.28, 2));
                Vec3 radial = fx.forward.scale(Math.cos(ang)).add(tiltRight.scale(Math.sin(ang)));
                Vec3 tip = fx.origin.add(laneOffset).add(radial.scale(r));

                float taper = Mth.sin(u * Mth.PI);
                double wOuter = width * (0.18 + 0.82 * taper);
                Vec3 rootOuter = tip.subtract(radial.scale(wOuter * 1.65));

                outer.add(new BladeTrailRenderer.Section(rootOuter, tip, u * 0.96f));
            }
            BladeTrailRenderer.drawFlaming(out, matrix, outer,
                    middle ? 0xC84D1288 : 0xB83D0D6F,
                    middle ? 0xFFB94FFF : 0xFF993AFF,
                    alpha);
            BladeTrailRenderer.drawFireWake(out, matrix, outer, 3, 1.15, 0xFF9420FF, alpha);
        }
    }

    /** Renders three sharp parallel claw-rend slashes tearing across the struck target. */
    private static void renderHitClawMarks(com.mojang.blaze3d.vertex.VertexConsumer out, org.joml.Matrix4f matrix,
                                           ActiveEffect fx, float age) {
        float progress = Mth.clamp(age / fx.duration, 0f, 1f);
        float extend = 1f - (1f - progress) * (1f - progress);
        float alpha = progress < 0.15f ? progress / 0.15f : Mth.clamp(1f - (progress - 0.15f) / 0.85f, 0f, 1f);

        // Alternate slash diagonal for right wing so multi-claw hits form a brutal X-shaped claw tear.
        double dirSign = fx.lane == 1 ? -1.0 : 1.0;
        Vec3 slashDir = fx.right.scale(0.76 * dirSign).add(fx.up.scale(0.65)).normalize();
        Vec3 slashPerp = fx.up.scale(0.76).subtract(fx.right.scale(0.65 * dirSign)).normalize();

        boolean centerLane = fx.lane == 0;
        for (int claw = -1; claw <= 1; claw++) {
            boolean middle = claw == 0;
            double halfLen = (middle ? 1.50 : 1.24) * (0.45 + 0.65 * extend);
            double thickness = (middle ? 0.24 : 0.18) * (1f - 0.42f * progress);
            Vec3 base = fx.origin
                    .add(slashPerp.scale(claw * 0.45))
                    .add(fx.forward.scale((middle ? 0.12 : 0.02) - 0.18));

            int steps = 10;
            List<BladeTrailRenderer.Section> outer = new ArrayList<>(steps + 1);
            for (int i = 0; i <= steps; i++) {
                float u = i / (float) steps;
                double along = (u - 0.5) * 2.0 * halfLen;
                // Slight curved claw bite along the slash.
                double bend = Math.sin(u * Math.PI) * 0.14;
                Vec3 center = base.add(slashDir.scale(along)).add(slashPerp.scale(bend));
                double w = thickness * Math.sin(u * Math.PI);
                Vec3 pA = center.subtract(slashPerp.scale(w * 2.0));
                Vec3 pB = center.add(slashPerp.scale(w));
                outer.add(new BladeTrailRenderer.Section(pA, pB, u));
            }
            BladeTrailRenderer.drawFlaming(out, matrix, outer,
                    centerLane ? 0xD06A1CA8 : 0xC44A1280,
                    centerLane ? 0xFFC354FF : 0xFFA641FF,
                    alpha);
            BladeTrailRenderer.drawFireWake(out, matrix, outer, 2, 0.83, 0xFFAA29FF, alpha);
        }
    }

    private static List<Vec3> jaggedArc(Vec3 start, Vec3 end, int segments, double jitter, Random rng) {
        List<Vec3> pts = new ArrayList<>(segments + 1);
        pts.add(start);
        for (int i = 1; i < segments; i++) {
            double t = i / (double) segments;
            double falloff = Math.sin(t * Math.PI);
            pts.add(start.lerp(end, t).add(
                    (rng.nextDouble() - 0.5) * 2 * jitter * falloff,
                    (rng.nextDouble() - 0.5) * 2 * jitter * falloff,
                    (rng.nextDouble() - 0.5) * 2 * jitter * falloff));
        }
        pts.add(end);
        return pts;
    }

    private static final class ActiveEffect {
        final ResourceKey<Level> dimension;
        final int kind;
        final Vec3 origin;
        final Vec3 forward;
        final Vec3 right;
        final Vec3 up;
        final int lane;
        final int duration;
        final int seed;
        final List<List<Vec3>> bolts;
        int age;

        ActiveEffect(ResourceKey<Level> dimension, int kind, Vec3 origin, Vec3 forward, Vec3 right, Vec3 up,
                     int lane, int duration, int seed, List<List<Vec3>> bolts) {
            this.dimension = dimension;
            this.kind = kind;
            this.origin = origin;
            this.forward = forward;
            this.right = right;
            this.up = up;
            this.lane = lane;
            this.duration = duration;
            this.seed = seed;
            this.bolts = bolts;
        }
    }
}
