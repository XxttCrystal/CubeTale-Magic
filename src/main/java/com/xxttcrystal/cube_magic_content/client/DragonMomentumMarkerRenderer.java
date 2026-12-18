package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.spell.DragonMomentumSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellVolume;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.BladeTrailRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.RuneScriptRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellEffectRenderer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/**
 * Caster-only Dragon Momentum marker beacon.
 * The mark is synced to its owner only and all local visuals/sounds remain strictly client-local.
 */
@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT)
public final class DragonMomentumMarkerRenderer {
    private static final SpellVolume OUTER_RING = SpellVolume.cylinder(0.72f, 0.1f);
    private static final SpellVolume INNER_RING = SpellVolume.cylinder(0.38f, 0.1f);
    private static final double TAU = Math.PI * 2.0;

    private static Vec3 lastMarker;
    private static long markerPlacedTick;

    private DragonMomentumMarkerRenderer() {}

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        var player = mc.player;
        if (level == null || player == null || !player.isAlive() || player.isSpectator()) {
            lastMarker = null;
            return;
        }
        var marker = DragonMomentumSpell.marker(player).orElse(null);
        if (marker == null) {
            lastMarker = null;
            return;
        }
        long now = level.getGameTime();
        if (lastMarker == null || lastMarker.distanceToSqr(marker) > 1e-4) {
            lastMarker = marker;
            markerPlacedTick = now;
            // Strictly client-local placement chime & shimmer
            level.playLocalSound(marker.x, marker.y + 0.8, marker.z,
                    SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.85f, 0.92f, false);
            level.playLocalSound(marker.x, marker.y + 0.8, marker.z,
                    SoundEvents.AMETHYST_BLOCK_PLACE, SoundSource.PLAYERS, 0.55f, 1.35f, false);
            for (int i = 0; i < 12; i++) {
                double a = i * TAU / 12.0;
                level.addParticle(i % 3 == 0 ? ParticleTypes.END_ROD : ParticleTypes.PORTAL,
                        marker.x + Math.cos(a) * 0.45, marker.y + 0.25, marker.z + Math.sin(a) * 0.45,
                        -Math.cos(a) * 0.04, 0.08, -Math.sin(a) * 0.04);
            }
        } else if ((now % 4L) == 0L) {
            double a = (now * 0.35) % TAU;
            level.addParticle(ParticleTypes.PORTAL,
                    marker.x + Math.cos(a) * 0.42, marker.y + 0.35, marker.z + Math.sin(a) * 0.42,
                    0, 0.045, 0);
        }
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        lastMarker = null;
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var minecraft = Minecraft.getInstance();
        var player = minecraft.player;
        if (player == null || !player.isAlive() || player.isSpectator()) return;
        var marker = DragonMomentumSpell.marker(player).orElse(null);
        if (marker == null || !event.getFrustum().isVisible(new AABB(marker, marker).inflate(1.2, 2.2, 1.2))) return;

        long gameTime = player.level().getGameTime();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        float ticks = (gameTime % 2400L) + partial;
        float placedAge = Math.max(0f, (gameTime - markerPlacedTick) + partial);
        float popScale = placedAge < 8.0f
                ? Mth.lerp(1.0f - (1.0f - placedAge / 8.0f) * (1.0f - placedAge / 8.0f), 0.35f, 1.0f)
                : 1.0f;

        int alpha = Math.round(215 + 40 * Mth.sin(ticks * 0.18f));
        var buffers = minecraft.renderBuffers().bufferSource();
        PoseStack pose = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();

        // 1. Ground dual counter-rotating arcane rune rings
        pose.pushPose();
        pose.translate(marker.x - camera.x, marker.y - camera.y + 0.05, marker.z - camera.z);
        if (popScale < 0.999f) pose.scale(popScale, 1.0f, popScale);
        RuneScriptRenderer.drawBoundary(pose, buffers, minecraft.font, OUTER_RING,
                player.getId(), ticks, ticks * 0.036, 0.032f, (alpha << 24) | 0xd782ff);
        pose.translate(0, 0.014, 0);
        RuneScriptRenderer.drawBoundary(pose, buffers, minecraft.font, INNER_RING,
                player.getId() + 1, ticks, -ticks * 0.028, 0.026f, (alpha << 24) | 0xf6c9ff);
        pose.popPose();
        RuneScriptRenderer.endBoundaryBatch(buffers);

        // 2. Floating dual-layer counter-rotating dark-violet dragon prism
        double bob = 0.92 + 0.11 * Math.sin(ticks * 0.14);
        pose.pushPose();
        pose.translate(marker.x - camera.x, marker.y + bob - camera.y, marker.z - camera.z);
        pose.scale(popScale, popScale, popScale);

        // Outer faceted violet prism
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(ticks * 3.8f));
        pose.mulPose(Axis.ZP.rotationDegrees(45.0f));
        pose.mulPose(Axis.XP.rotationDegrees(35.26f));
        SpellEffectRenderer.cube(pose, buffers, 0.24f, 0x90AD40F5);
        pose.popPose();

        // Inner bright lavender-white core
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(-ticks * 6.2f));
        pose.mulPose(Axis.ZP.rotationDegrees(45.0f));
        pose.mulPose(Axis.XP.rotationDegrees(-35.26f));
        SpellEffectRenderer.cube(pose, buffers, 0.13f, 0xE6FAE0FF);
        pose.popPose();
        pose.popPose();

        // 3. Twin ascending helical ribbon tendrils coiling around the floating prism
        if (BladeTrailRenderer.ready()) {
            VertexConsumer blades = buffers.getBuffer(BladeTrailRenderer.renderType());
            drawBeaconSpirals(blades, pose.last().pose(), camera, marker, ticks, popScale);
            buffers.endBatch(BladeTrailRenderer.renderType());
        }
        buffers.endBatch();
    }

    private static void drawBeaconSpirals(VertexConsumer consumer, Matrix4f matrix, Vec3 camera,
                                          Vec3 marker, float ticks, float popScale) {
        final int samples = 12;
        for (int arm = 0; arm < 2; arm++) {
            double baseAngle = ticks * 0.11 + arm * Math.PI;
            List<BladeTrailRenderer.Section> sections = new ArrayList<>(samples);
            for (int s = 0; s < samples; s++) {
                float u = s / (float) (samples - 1);
                double theta = baseAngle - u * 3.4;
                double radius = (0.56 - u * 0.24) * popScale;
                double y = (0.14 + (1.0 - u) * 1.18) * popScale;
                Vec3 radial = new Vec3(Math.cos(theta), 0, Math.sin(theta));
                Vec3 center = marker.add(radial.scale(radius)).add(0, y, 0);
                double w = 0.085 * BladeTrailRenderer.taper(u);
                sections.add(new BladeTrailRenderer.Section(
                        center.add(0, -w * 0.5, 0).subtract(camera),
                        center.add(0, w * 0.5, 0).subtract(camera),
                        u));
            }
            BladeTrailRenderer.draw(consumer, matrix, sections, 0x724E1085, 0xE8F3D4FF, 0.92f);
        }
    }
}
