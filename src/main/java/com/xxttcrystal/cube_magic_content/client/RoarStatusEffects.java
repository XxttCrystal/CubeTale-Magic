package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.BladeTrailRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellEffectRenderer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/** Sustained 3D client visual effectors for 晕眩 (Stun) and 惧龙 (Dragon Fear) on all synced living entities. */
@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT)
public final class RoarStatusEffects {
    private static final double RANGE_SQUARED = 48.0 * 48.0;
    private static final double TAU = Math.PI * 2.0;

    private RoarStatusEffects() {}

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused()) return;
        long now = level.getGameTime();
        if (now % 4 != 0) return;

        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || !isVisible(living, camera)) continue;
            boolean stun = ContentEffects.hasSyncedStun(living);
            boolean fear = ContentEffects.hasSyncedDragonFear(living);
            if (!stun && !fear) continue;

            boolean firstPersonSelf = living == mc.player && mc.options.getCameraType().isFirstPerson();
            double radius = Math.max(0.45, living.getBbWidth() * 0.65);
            double angle = (now * 0.45 + living.getId() * 1.37) % TAU;

            if (stun && !firstPersonSelf) {
                double y = living.getY() + living.getBbHeight() + 0.34;
                level.addParticle(ParticleTypes.ELECTRIC_SPARK,
                        living.getX() + Math.cos(angle) * radius, y, living.getZ() + Math.sin(angle) * radius,
                        0, 0.02, 0);
            }
            if (fear) {
                double r = firstPersonSelf ? radius + 0.4 : radius + 0.15;
                double y = living.getY() + (firstPersonSelf ? 0.25 : 0.35 + (now % 12) * 0.08);
                level.addParticle(ParticleTypes.WITCH,
                        living.getX() + Math.cos(angle) * r, y, living.getZ() + Math.sin(angle) * r,
                        0, -0.02, 0);
                if (now % 8 == 0) {
                    level.addParticle(ParticleTypes.DRAGON_BREATH,
                            living.getX() - Math.cos(angle) * r, living.getY() + 0.25, living.getZ() - Math.sin(angle) * r,
                            0, 0.015, 0);
                }
            }
        }
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;

        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        float ticks = level.getGameTime() + partial;
        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        boolean drewBlades = false;

        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof LivingEntity living) || !isVisible(living, camera)) continue;
            boolean stun = ContentEffects.hasSyncedStun(living);
            boolean fear = ContentEffects.hasSyncedDragonFear(living);
            if (!stun && !fear) continue;
            if (!event.getFrustum().isVisible(living.getBoundingBox().inflate(1.2))) continue;

            boolean firstPersonSelf = living == mc.player && mc.options.getCameraType().isFirstPerson();
            if (firstPersonSelf) continue;

            Vec3 pos = new Vec3(
                    Mth.lerp(partial, living.xo, living.getX()),
                    Mth.lerp(partial, living.yo, living.getY()),
                    Mth.lerp(partial, living.zo, living.getZ()));

            if (stun) {
                if (BladeTrailRenderer.ready()) {
                    VertexConsumer blades = buffers.getBuffer(BladeTrailRenderer.renderType());
                    drawStunRing(blades, pose.last().pose(), camera, pos, living, ticks);
                    drewBlades = true;
                }
                drawStunStars(pose, buffers, camera, pos, living, ticks);
            }

            if (fear && BladeTrailRenderer.ready()) {
                VertexConsumer blades = buffers.getBuffer(BladeTrailRenderer.renderType());
                drawFearTendrils(blades, pose.last().pose(), camera, pos, living, ticks);
                drewBlades = true;
            }
        }

        if (drewBlades) buffers.endBatch(BladeTrailRenderer.renderType());
        buffers.endBatch();
    }

    private static void drawStunRing(VertexConsumer consumer, Matrix4f matrix, Vec3 camera,
                                     Vec3 pos, LivingEntity living, float ticks) {
        final int samples = 10;
        double ringRadius = Math.max(0.36, living.getBbWidth() * 0.56);
        double topY = living.getBbHeight() + 0.34;
        double headTheta = ticks * 0.34 + living.getId() * 0.9;
        List<BladeTrailRenderer.Section> sections = new ArrayList<>(samples);
        for (int s = 0; s < samples; s++) {
            float secAge = s / (float) (samples - 1);
            double theta = headTheta - secAge * 3.8;
            double tilt = Math.sin(theta + ticks * 0.1) * 0.05;
            Vec3 radial = new Vec3(Math.cos(theta), 0, Math.sin(theta));
            Vec3 center = pos.add(radial.scale(ringRadius)).add(0, topY + tilt, 0).subtract(camera);
            double halfW = 0.055 * (1.0 - 0.35 * secAge);
            sections.add(new BladeTrailRenderer.Section(
                    center.add(0, -halfW, 0),
                    center.add(0, halfW, 0),
                    secAge));
        }
        BladeTrailRenderer.draw(consumer, matrix, sections, 0xA8C8D4E8, 0xF5FFE27A, 0.92f);
    }

    private static void drawStunStars(PoseStack pose, net.minecraft.client.renderer.MultiBufferSource buffers,
                                      Vec3 camera, Vec3 pos, LivingEntity living, float ticks) {
        double ringRadius = Math.max(0.36, living.getBbWidth() * 0.56);
        double topY = living.getBbHeight() + 0.34;
        double baseTheta = ticks * 0.34 + living.getId() * 0.9;
        for (int i = 0; i < 3; i++) {
            double theta = baseTheta + i * (TAU / 3.0);
            double tilt = Math.sin(theta + ticks * 0.1) * 0.05;
            Vec3 star = pos.add(Math.cos(theta) * ringRadius, topY + tilt, Math.sin(theta) * ringRadius).subtract(camera);
            pose.pushPose();
            pose.translate(star.x, star.y, star.z);
            pose.mulPose(Axis.YP.rotationDegrees(ticks * 14.0f + i * 120.0f));
            pose.mulPose(Axis.XP.rotationDegrees(45.0f));
            pose.mulPose(Axis.ZP.rotationDegrees(45.0f));
            SpellEffectRenderer.cube(pose, buffers, 0.075f, 0xB8FFB830);
            SpellEffectRenderer.cube(pose, buffers, 0.042f, 0xF5FFF6C4);
            pose.popPose();
        }
    }

    private static void drawFearTendrils(VertexConsumer consumer, Matrix4f matrix, Vec3 camera,
                                         Vec3 pos, LivingEntity living, float ticks) {
        final int samples = 9;
        double radius = Math.max(0.50, living.getBbWidth() * 0.78);
        double height = Math.max(0.9, living.getBbHeight());
        for (int r = 0; r < 2; r++) {
            double headTheta = -ticks * 0.13 + r * Math.PI + (living.getId() & 0xF) * 0.5;
            List<BladeTrailRenderer.Section> sections = new ArrayList<>(samples);
            for (int s = 0; s < samples; s++) {
                float secAge = s / (float) (samples - 1);
                double theta = headTheta + secAge * 2.6;
                double rad = radius + 0.08 * Math.sin(ticks * 0.1 + secAge * 3.0 + r * 1.7);
                // Drooping spiral conveys heavy draconic pressure.
                double y = height * (0.22 + 0.50 * secAge) + 0.08 * Math.cos(theta * 2.0);
                Vec3 radial = new Vec3(Math.cos(theta), 0, Math.sin(theta));
                Vec3 center = pos.add(radial.scale(rad)).add(0, y, 0).subtract(camera);
                double halfW = 0.095 * (1.0 - 0.35 * secAge);
                sections.add(new BladeTrailRenderer.Section(
                        center.add(0, -halfW, 0),
                        center.add(0, halfW, 0),
                        secAge));
            }
            BladeTrailRenderer.draw(consumer, matrix, sections, 0x90360A66, 0xD8B862F5, 0.85f);
        }
    }

    private static boolean isVisible(LivingEntity entity, Vec3 camera) {
        return entity.isAlive() && !entity.isSpectator() && !entity.isInvisible()
                && entity.position().distanceToSqr(camera) <= RANGE_SQUARED;
    }
}
