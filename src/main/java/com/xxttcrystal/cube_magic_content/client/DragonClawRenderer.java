package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.xxttcrystal.cube_magic_content.entity.DragonClaw;
import com.xxttcrystal.cube_magic_content.spell.BladeAssassinationSpell;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.BladeTrailRenderer;
import java.util.ArrayList;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * Renders each flying Dragon Claw as a fierce, distinctly separated three-bladed dragon claw slash:
 * three staggered hooked talons (longest central talon flanked by slightly swept-back outer talons),
 * violet-flame body with bright razor edge, and three parallel rending air trails.
 */
public final class DragonClawRenderer extends EntityRenderer<DragonClaw> {
    public DragonClawRenderer(EntityRendererProvider.Context context) {
        super(context);
        shadowRadius = 0;
    }

    @Override
    public void render(DragonClaw claw, float yaw, float partial, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        if (BladeTrailRenderer.ready()) {
            var out = buffers.getBuffer(BladeTrailRenderer.flamingRenderType());
            var matrix = pose.last().pose();
            int lane = claw.lane();
            boolean centerLane = lane == 0;

            Vec3 forward = claw.direction().normalize();
            Vec3 horizRight = Vec3.directionFromRotation(0f, claw.heading() + 90f).normalize();
            Vec3 up = horizRight.cross(forward);
            up = up.lengthSqr() > 1e-8 ? up.normalize() : new Vec3(0, 1, 0);
            Vec3 right = forward.cross(up).normalize();

            // Slanted claw-swipe posture per lane: centre & left slash diagonally down-left,
            // right wing counter-slashes diagonally down-right for a savage dragon cross-rend silhouette.
            double tiltRad = Math.toRadians(lane == 0 ? -24.0 : (lane < 0 ? -40.0 : 32.0));
            double cosT = Math.cos(tiltRad);
            double sinT = Math.sin(tiltRad);
            Vec3 bladeAxis = up.scale(cosT).add(right.scale(sinT)).normalize();
            Vec3 spreadAxis = right.scale(cosT).subtract(up.scale(sinT)).normalize();

            float age = claw.tickCount + partial;
            float deploy = Mth.clamp(age / 2.2f, 0.35f, 1.0f);
            float scale = (centerLane ? 1.90f : 1.63f) * (0.65f + 0.35f * deploy);
            float travelled = claw.distance() + partial;
            float fade = Mth.clamp((14.2f - travelled) / 2.0f, 0.12f, 1.0f) * Mth.clamp(age / 1.2f, 0.25f, 1.0f);
            float trailLength = Mth.clamp(travelled * 0.96f, 0.72f, centerLane ? 4.8f : 4.1f);

            double spacing = (centerLane ? 0.48 : 0.42) * scale;
            Vec3 baseCenter = new Vec3(0, BladeAssassinationSpell.HEIGHT * 0.5, 0);

            for (int tooth = -1; tooth <= 1; tooth++) {
                boolean middleTooth = tooth == 0;
                // Distinctly separated parallel talons with natural dragon-claw stagger:
                // central talon projects further forward and taller; outer talons splay slightly outward.
                double forwardOffset = (middleTooth ? 0.28 : -0.18) * scale;
                double splay = tooth * 0.08;
                Vec3 toothForward = forward.scale(Math.cos(splay)).add(spreadAxis.scale(Math.sin(splay))).normalize();
                Vec3 toothCenter = baseCenter
                        .add(spreadAxis.scale(tooth * spacing))
                        .add(forward.scale(forwardOffset));

                drawDragonTalon(out, matrix, toothForward, bladeAxis, spreadAxis, toothCenter,
                        tooth, centerLane, scale, trailLength, fade, age);
            }
        }
        super.render(claw, yaw, partial, pose, buffers, light);
    }

    private static void drawDragonTalon(VertexConsumer out, Matrix4f matrix,
                                        Vec3 forward, Vec3 bladeAxis, Vec3 spreadAxis, Vec3 centre,
                                        int tooth, boolean centerLane, float scale, float trailLength,
                                        float fade, float age) {
        boolean middleTooth = tooth == 0;
        double halfSpan = (middleTooth ? 1.12 : 0.88) * scale;
        double arcReach = (middleTooth ? 0.94 : 0.76) * scale;
        double bladeDepth = (middleTooth ? 0.52 : 0.40) * scale;
        double hookBias = (middleTooth ? 0.22 : 0.16) * scale;

        int samples = 18;
        var bodySections = new ArrayList<BladeTrailRenderer.Section>(samples + 1);

        for (int i = 0; i <= samples; i++) {
            double t = i / (double) samples; // 0 = lower heel, 1 = upper hooked claw tip
            double arc = (t - 0.5) * Math.PI * 0.96;
            double sinA = Math.sin(arc);
            double cosA = Math.cos(arc);

            // Asymmetric hooked talon profile: upper half juts sharply forward like a curved dragon claw.
            double hookForward = Math.pow(t, 2.2) * hookBias;
            double curveReach = cosA * arcReach + hookForward;
            double spanOffset = sinA * halfSpan;
            // Subtle side curve so each outer talon cups slightly inward like a gripping claw.
            double cupSide = -tooth * Math.sin(Math.PI * t) * 0.07 * scale;

            Vec3 tip = centre
                    .add(bladeAxis.scale(spanOffset))
                    .add(forward.scale(curveReach))
                    .add(spreadAxis.scale(cupSide));

            // Thick sweeping belly in the middle, razor-thin at both talon points.
            double profile = Math.pow(Math.sin(Math.PI * t), 0.78);
            double depthOuter = bladeDepth * profile + 0.02;

            Vec3 rootOuter = tip.subtract(forward.scale(depthOuter * 1.5));

            float u = (float) (t * 0.96);
            bodySections.add(new BladeTrailRenderer.Section(rootOuter, tip, u));
        }

        int bodyRoot = centerLane ? 0xC84A1286 : 0xB83A0C6B;
        int bodyTip = centerLane
                ? (middleTooth ? 0xFFC154FF : 0xFFA842FF)
                : (middleTooth ? 0xFFAD45FF : 0xFF9330EF);
        BladeTrailRenderer.drawFlaming(out, matrix, bodySections, bodyRoot, bodyTip, fade);

        // Layer 3: Parallel air-rending trail ribbon streaming behind each individual talon.
        int trailSamples = 10;
        var trail = new ArrayList<BladeTrailRenderer.Section>(trailSamples + 1);
        double baseTrailHalfW = (middleTooth ? 0.32 : 0.26) * scale;
        double swayPhase = age * 0.85 + tooth * 1.9;
        for (int i = 0; i <= trailSamples; i++) {
            float t = i / (float) trailSamples;
            double back = 0.06 + trailLength * t;
            double sway = Math.sin(swayPhase - t * 3.8) * 0.045 * t;
            Vec3 p = centre
                    .add(forward.scale(arcReach * 0.55 - back))
                    .add(bladeAxis.scale(hookBias * 0.35 * (1 - t) + sway));
            double halfW = baseTrailHalfW * Math.pow(1 - t, 1.15) + 0.01;
            trail.add(new BladeTrailRenderer.Section(
                    p.subtract(bladeAxis.scale(halfW)),
                    p.add(bladeAxis.scale(halfW)),
                    t));
        }
        BladeTrailRenderer.drawFlaming(out, matrix, trail,
                centerLane ? 0x7A5E14A8 : 0x684B1088,
                centerLane ? 0xD8A83FFF : 0xC89032EF,
                fade * 0.92f);
        BladeTrailRenderer.drawFireWake(out, matrix, trail, 3, scale * 0.77, 0xFF9625FF, fade);
    }

    @Override
    public ResourceLocation getTextureLocation(DragonClaw entity) {
        return TextureAtlas.LOCATION_BLOCKS;
    }
}
