package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.network.DragonRoarPayload;
import com.xxttcrystal.cube_magic_content.registry.ContentParticles;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.PixelLightning;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.ScreenFlash;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellVolume;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.BladeTrailRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.PixelLightningRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.RuneScriptRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.ScreenFlashRenderer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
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
 * 龙啸 client VFX: multi-wave 3D sonic arcs across the 42-degree cone, helical dark-violet swept ribbons,
 * jagged void pixel-lightning cracks, a spinning ground rune ring, near-range pulse flash, and staged particles.
 */
@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT)
public final class DragonRoarEffects {
    private static final int LIFETIME = 24;
    private static final int MAX_BURSTS = 12;
    private static final double RANGE_SQUARED = 72 * 72;
    private static final double RADIUS = 3.0;
    private static final double REACH = 6.0;
    private static final double HALF_ANGLE_RAD = Math.toRadians(21.0);
    private static final double TAU = Math.PI * 2.0;

    private static final SpellVolume RUNE_RING = SpellVolume.cylinder((float) RADIUS, 0.2f);
    private static final PixelLightning VOID_ARC = new PixelLightning(List.of(
            new PixelLightning.Layer(0xFBE8FF, 0.96f, 0),
            new PixelLightning.Layer(0xC668FF, 0.58f, 0),
            new PixelLightning.Layer(0x52128A, 0.28f, 0.5)
    ));
    private static final ScreenFlash NEAR_PULSE = new ScreenFlash(1, 7, 0, 0x7A2AC4, 0.16f, 0f);

    private static final ArrayDeque<Burst> BURSTS = new ArrayDeque<>();
    private static ClientLevel effectLevel;

    private static final class Types {
        static final RenderType SONIC_ADDITIVE = RenderType.create(CubeMagicContent.MOD_ID + "_dragon_roar_sonic",
                DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 16384, false, false,
                RenderType.CompositeState.builder()
                        .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                        .setTransparencyState(RenderStateShard.LIGHTNING_TRANSPARENCY)
                        .setCullState(RenderStateShard.NO_CULL)
                        .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                        .createCompositeState(false));
    }

    private static final class Burst {
        final Vec3 origin;
        final Vec3 forward;
        final Vec3 right;
        final int seed;
        final float scale;
        final long start;
        int lastParticleTick = -1;

        Burst(Vec3 origin, Vec3 forward, int seed, float scale, long start) {
            this.origin = origin;
            this.forward = forward;
            this.right = new Vec3(-forward.z, 0, forward.x).normalize();
            this.seed = seed;
            this.scale = scale;
            this.start = start;
        }

        AABB bounds() {
            double extent = (REACH + 2.0) * scale;
            return new AABB(origin, origin).inflate(extent, 4.0 * scale, extent);
        }
    }

    private DragonRoarEffects() {}

    public static void add(DragonRoarPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !finite(payload.origin()) || !finite(payload.forward())) return;
        updateLevel(level);

        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        if (payload.origin().distanceToSqr(camera) > RANGE_SQUARED) return;

        Vec3 horizontal = new Vec3(payload.forward().x, 0, payload.forward().z);
        Vec3 forward = horizontal.lengthSqr() > 1e-6 ? horizontal.normalize() : new Vec3(0, 0, 1);
        float scale = Float.isFinite(payload.scale()) ? Mth.clamp(payload.scale(), 0.4f, 2.5f) : 1.0f;

        if (BURSTS.size() >= MAX_BURSTS) BURSTS.removeFirst();
        Burst burst = new Burst(payload.origin(), forward, payload.seed(), scale, level.getGameTime());
        BURSTS.addLast(burst);
        spawnStagedParticles(level, burst, 0);
        burst.lastParticleTick = 0;

        if (mc.player != null && mc.player.position().distanceToSqr(payload.origin()) <= 8.0 * 8.0) {
            ScreenFlashRenderer.add(NEAR_PULSE);
        }
    }

    @SubscribeEvent
    static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || BURSTS.isEmpty()) return;
        updateLevel(level);
        long now = level.getGameTime();
        var it = BURSTS.iterator();
        while (it.hasNext()) {
            Burst burst = it.next();
            long age = now - burst.start;
            if (age < 0 || age > LIFETIME) {
                it.remove();
                continue;
            }
            if (age <= 14 && age > burst.lastParticleTick) {
                spawnStagedParticles(level, burst, (int) age);
                burst.lastParticleTick = (int) age;
            }
        }
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || BURSTS.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        updateLevel(level);

        long now = level.getGameTime();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();

        boolean drewSonic = false;
        boolean drewBlades = false;
        boolean drewLightning = false;

        for (Burst burst : BURSTS) {
            float age = (now - burst.start) + partial;
            if (age < 0 || age >= LIFETIME) continue;
            if (!event.getFrustum().isVisible(burst.bounds())) continue;

            float life = age / LIFETIME;
            pose.pushPose();
            Matrix4f matrix = pose.last().pose();

            // 1. Multi-layered 3D sonic wave arcs sweeping across the 42-degree cone.
            VertexConsumer sonic = buffers.getBuffer(Types.SONIC_ADDITIVE);
            drawSonicArcs(sonic, matrix, camera, burst, age);
            drewSonic = true;

            // 2. Helical dark-violet energy ribbons (4 forward cone tendrils + 2 circling aura ribbons).
            if (BladeTrailRenderer.ready()) {
                VertexConsumer blades = buffers.getBuffer(BladeTrailRenderer.renderType());
                drawHelicalRibbons(blades, matrix, camera, burst, age);
                drewBlades = true;
            }

            // 3. Jagged void pixel-lightning arcs ripping through the roar shockfront.
            if (age < 12.0f) {
                VertexConsumer bolts = buffers.getBuffer(PixelLightningRenderer.renderType());
                drawVoidLightning(bolts, matrix, camera, burst, age);
                drewLightning = true;
            }

            // 4. Spinning arcane dragon-fear rune circle around the 3-block cylinder base.
            if (age < 18.0f) {
                float runeFade = Mth.clamp(age / 2.5f, 0, 1) * (1.0f - Mth.clamp((age - 8.0f) / 10.0f, 0, 1));
                int runeAlpha = Math.round(runeFade * 215);
                if (runeAlpha > 6) {
                    pose.pushPose();
                    pose.translate(burst.origin.x - camera.x, burst.origin.y - camera.y + 0.14, burst.origin.z - camera.z);
                    RuneScriptRenderer.drawBoundary(pose, buffers, mc.font, RUNE_RING, burst.seed, age,
                            age * 0.42, 0.028f * burst.scale, (runeAlpha << 24) | 0xE7A4FF);
                    pose.popPose();
                }
            }

            pose.popPose();
            if (life > 1.0f) continue;
        }

        if (drewSonic) buffers.endBatch(Types.SONIC_ADDITIVE);
        if (drewBlades) buffers.endBatch(BladeTrailRenderer.renderType());
        if (drewLightning) buffers.endBatch(PixelLightningRenderer.renderType());
        buffers.endBatch();
    }

    private static void drawSonicArcs(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, Burst burst, float age) {
        final float[] delays = {0.0f, 2.4f, 5.2f};
        final float[] durations = {11.0f, 12.5f, 14.0f};
        final float[] heights = {0.95f, 1.35f, 1.65f};
        final int[] coreColors = {0xFBEAFF, 0xE7A4FF, 0xBA5CFF};
        final int[] wingColors = {0x9D3EE8, 0x7422BA, 0x4A127D};
        final int segments = 16;

        for (int w = 0; w < delays.length; w++) {
            float local = age - delays[w];
            if (local < 0 || local >= durations[w]) continue;
            float t = local / durations[w];
            float ease = 1.0f - (1.0f - t) * (1.0f - t) * (1.0f - t);
            float fade = Mth.clamp(local / 1.5f, 0, 1) * (1.0f - t * t);
            if (fade <= 0.01f) continue;

            double radius = Mth.lerp(ease, 0.75, REACH + 0.35) * burst.scale;
            double bandHeight = heights[w] * (0.45 + 0.55 * ease) * burst.scale;
            double baseY = (0.35 + 0.25 * w + 0.35 * ease) * burst.scale;
            double arcHalfAngle = HALF_ANGLE_RAD * (1.08 + 0.14 * ease);
            double thickness = (0.42 - 0.18 * ease) * burst.scale;

            for (int i = 0; i < segments; i++) {
                double u0 = (double) i / segments;
                double u1 = (double) (i + 1) / segments;
                double a0 = Mth.lerp(u0, -arcHalfAngle, arcHalfAngle);
                double a1 = Mth.lerp(u1, -arcHalfAngle, arcHalfAngle);

                // Taper height and opacity gracefully towards the left/right edges of the 42-degree fan.
                double edge0 = Math.sin(u0 * Math.PI);
                double edge1 = Math.sin(u1 * Math.PI);
                double h0 = bandHeight * (0.25 + 0.75 * edge0);
                double h1 = bandHeight * (0.25 + 0.75 * edge1);

                Vec3 dir0 = rotateHorizontal(burst.forward, burst.right, a0);
                Vec3 dir1 = rotateHorizontal(burst.forward, burst.right, a1);

                double wave0 = Math.sin(u0 * Math.PI * 3.0 + age * 0.6 + w) * 0.12 * burst.scale;
                double wave1 = Math.sin(u1 * Math.PI * 3.0 + age * 0.6 + w) * 0.12 * burst.scale;

                Vec3 front0 = burst.origin.add(dir0.scale(radius)).add(0, baseY + wave0, 0).subtract(camera);
                Vec3 front1 = burst.origin.add(dir1.scale(radius)).add(0, baseY + wave1, 0).subtract(camera);
                Vec3 back0 = front0.subtract(dir0.scale(thickness));
                Vec3 back1 = front1.subtract(dir1.scale(thickness));

                // Vertical curved shockwall (bright core middle, dark-violet feathered top & bottom).
                int coreA0 = argb(coreColors[w], (float) (fade * 0.85 * edge0));
                int coreA1 = argb(coreColors[w], (float) (fade * 0.85 * edge1));
                int edgeA0 = argb(wingColors[w], 0.0f);
                int edgeA1 = argb(wingColors[w], 0.0f);

                Vec3 top0 = front0.add(0, h0 * 0.55, 0);
                Vec3 top1 = front1.add(0, h1 * 0.55, 0);
                Vec3 bot0 = front0.add(0, -h0 * 0.45, 0);
                Vec3 bot1 = front1.add(0, -h1 * 0.45, 0);

                quad(consumer, matrix, front0, front1, top1, top0, coreA0, coreA1, edgeA1, edgeA0);
                quad(consumer, matrix, bot0, bot1, front1, front0, edgeA0, edgeA1, coreA1, coreA0);

                // Swept horizontal trail lip behind the sonic crest.
                int trailFront0 = argb(wingColors[w], (float) (fade * 0.65 * edge0));
                int trailFront1 = argb(wingColors[w], (float) (fade * 0.65 * edge1));
                quad(consumer, matrix, back0, back1, front1, front0, edgeA0, edgeA1, trailFront1, trailFront0);
            }
        }
    }

    private static void drawHelicalRibbons(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, Burst burst, float age) {
        // 4 forward helical ribbons piercing through the 42-degree cone.
        final int forwardCount = 4;
        final int samples = 12;
        if (age < 18.0f) {
            float t = age / 18.0f;
            float visibility = Mth.clamp(age / 1.8f, 0, 1) * (1.0f - Mth.clamp((t - 0.55f) / 0.45f, 0, 1));
            if (visibility > 0.01f) {
                for (int r = 0; r < forwardCount; r++) {
                    double fanFrac = (r / (double) (forwardCount - 1)) * 2.0 - 1.0; // -1 .. +1
                    double baseAngle = fanFrac * HALF_ANGLE_RAD * 0.85;
                    Vec3 axis = rotateHorizontal(burst.forward, burst.right, baseAngle);
                    Vec3 side = new Vec3(-axis.z, 0, axis.x).normalize();
                    double spinDir = (r % 2 == 0) ? 1.0 : -1.0;
                    double phaseOffset = r * 1.57 + (burst.seed & 0xFF) * 0.03;

                    float headProgress = Mth.clamp(age / 9.5f, 0.04f, 1.0f);
                    float tailSpan = 0.52f;
                    List<BladeTrailRenderer.Section> sections = new ArrayList<>(samples);
                    for (int s = 0; s < samples; s++) {
                        float secAge = s / (float) (samples - 1);
                        float p = headProgress - secAge * tailSpan;
                        if (p < 0) p = 0;
                        float eased = 1.0f - (1.0f - p) * (1.0f - p);
                        double dist = (0.55 + eased * (REACH - 0.25)) * burst.scale;
                        double spiralRadius = (0.16 + 0.34 * eased) * burst.scale;
                        double theta = p * TAU * 1.65 * spinDir + phaseOffset;

                        Vec3 center = burst.origin
                                .add(axis.scale(dist))
                                .add(side.scale(Math.cos(theta) * spiralRadius))
                                .add(0, (1.15 + 0.35 * eased + Math.sin(theta) * spiralRadius * 0.85) * burst.scale, 0)
                                .subtract(camera);
                        Vec3 widthDir = side.scale(-Math.sin(theta)).add(0, Math.cos(theta), 0).normalize();
                        double width = (0.28 + 0.16 * (1.0 - secAge)) * burst.scale;
                        sections.add(new BladeTrailRenderer.Section(
                                center.subtract(widthDir.scale(width * 0.5)),
                                center.add(widthDir.scale(width * 0.5)),
                                secAge));
                    }
                    int rootColor = (r % 2 == 0) ? 0xB86A1AC4 : 0xB84E1196;
                    int tipColor = (r % 2 == 0) ? 0xF5F2D2FF : 0xF5D991FF;
                    BladeTrailRenderer.draw(consumer, matrix, sections, rootColor, tipColor, visibility);
                }
            }
        }

        // 2 rising vortex ribbons orbiting the 3-block close-range cylinder.
        if (age < 20.0f) {
            float t = age / 20.0f;
            float visibility = Mth.clamp(age / 2.0f, 0, 1) * (1.0f - Mth.clamp((t - 0.52f) / 0.48f, 0, 1));
            if (visibility > 0.01f) {
                for (int r = 0; r < 2; r++) {
                    double baseTheta = r * Math.PI + (burst.seed & 0x3F) * 0.08;
                    List<BladeTrailRenderer.Section> sections = new ArrayList<>(samples);
                    for (int s = 0; s < samples; s++) {
                        float secAge = s / (float) (samples - 1);
                        float p = Mth.clamp(t - secAge * 0.40f, 0, 1);
                        double theta = baseTheta + p * TAU * 1.35;
                        double rad = Mth.lerp(p, 1.35, RADIUS + 0.25) * burst.scale;
                        double y = Mth.lerp(p, 0.25, 2.35) * burst.scale;

                        Vec3 radial = new Vec3(Math.cos(theta), 0, Math.sin(theta));
                        Vec3 center = burst.origin.add(radial.scale(rad)).add(0, y, 0).subtract(camera);
                        Vec3 ribbonUp = new Vec3(0, 1, 0).add(radial.scale(0.35)).normalize();
                        double width = (0.30 * (1.0 - 0.4 * secAge)) * burst.scale;
                        sections.add(new BladeTrailRenderer.Section(
                                center.subtract(ribbonUp.scale(width * 0.5)),
                                center.add(ribbonUp.scale(width * 0.5)),
                                secAge));
                    }
                    BladeTrailRenderer.draw(consumer, matrix, sections, 0xB05E17AE, 0xF0EBB8FF, visibility);
                }
            }
        }
    }

    private static void drawVoidLightning(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, Burst burst, float age) {
        float visibility = Mth.clamp(age / 1.0f, 0, 1) * (1.0f - Mth.clamp((age - 4.0f) / 8.0f, 0, 1));
        if (visibility <= 0.01f) return;

        int flickerEpoch = (int) (age * 0.5f);
        RandomSource random = RandomSource.create((long) burst.seed * 31L + flickerEpoch * 7919L);
        int boltCount = 6;
        for (int b = 0; b < boltCount; b++) {
            boolean coneBolt = b < 4;
            Vec3 start;
            Vec3 end;
            if (coneBolt) {
                double aStart = Mth.lerp(random.nextDouble(), -HALF_ANGLE_RAD * 0.9, HALF_ANGLE_RAD * 0.9);
                double aEnd = aStart + (random.nextDouble() - 0.5) * 0.28;
                double dStart = (0.8 + random.nextDouble() * 1.4) * burst.scale;
                double dEnd = Math.min(REACH + 0.2, dStart + 2.4 + random.nextDouble() * 2.2) * burst.scale;
                start = burst.origin.add(rotateHorizontal(burst.forward, burst.right, aStart).scale(dStart))
                        .add(0, (0.6 + random.nextDouble() * 1.1) * burst.scale, 0);
                end = burst.origin.add(rotateHorizontal(burst.forward, burst.right, aEnd).scale(dEnd))
                        .add(0, (0.4 + random.nextDouble() * 1.6) * burst.scale, 0);
            } else {
                double a0 = random.nextDouble() * TAU;
                double a1 = a0 + (random.nextBoolean() ? 1 : -1) * (0.7 + random.nextDouble() * 0.8);
                double r0 = (1.6 + random.nextDouble() * 1.4) * burst.scale;
                double r1 = (2.1 + random.nextDouble() * 1.1) * burst.scale;
                start = burst.origin.add(Math.cos(a0) * r0, (0.25 + random.nextDouble() * 0.6) * burst.scale, Math.sin(a0) * r0);
                end = burst.origin.add(Math.cos(a1) * r1, (1.1 + random.nextDouble() * 1.1) * burst.scale, Math.sin(a1) * r1);
            }

            List<Vec3> points = jaggedPolyline(start, end, 5, 0.32 * burst.scale, random);
            PixelLightningRenderer.draw(consumer, matrix, camera, points, VOID_ARC, visibility);
        }
    }

    private static List<Vec3> jaggedPolyline(Vec3 start, Vec3 end, int segments, double jitter, RandomSource random) {
        List<Vec3> pts = new ArrayList<>(segments + 1);
        pts.add(start);
        for (int i = 1; i < segments; i++) {
            double frac = (double) i / segments;
            double envelope = Math.sin(frac * Math.PI);
            Vec3 base = start.lerp(end, frac);
            pts.add(base.add(
                    (random.nextDouble() - 0.5) * 2.0 * jitter * envelope,
                    (random.nextDouble() - 0.5) * 1.5 * jitter * envelope,
                    (random.nextDouble() - 0.5) * 2.0 * jitter * envelope));
        }
        pts.add(end);
        return pts;
    }

    private static void spawnStagedParticles(ClientLevel level, Burst burst, int tick) {
        RandomSource random = RandomSource.create((long) burst.seed * 131L + tick * 977L);

        if (tick == 0) {
            // Two custom purple draconic sonic boom cores along the forward cone axis.
            for (double d : new double[]{2.1, 4.4}) {
                Vec3 boom = burst.origin.add(burst.forward.scale(d * burst.scale)).add(0, 1.15 * burst.scale, 0);
                level.addParticle(ContentParticles.DRAGON_SONIC_BOOM.get(), true, boom.x, boom.y, boom.z, 0, 0, 0);
            }
            // High-velocity dragon breath & reverse portal spray across the cone.
            for (int i = 0; i < 28; i++) {
                double a = Mth.lerp(random.nextDouble(), -HALF_ANGLE_RAD * 1.05, HALF_ANGLE_RAD * 1.05);
                Vec3 dir = rotateHorizontal(burst.forward, burst.right, a);
                Vec3 pos = burst.origin.add(dir.scale((0.5 + random.nextDouble() * 0.7) * burst.scale))
                        .add(0, (0.7 + random.nextDouble() * 0.9) * burst.scale, 0);
                double speed = (0.38 + random.nextDouble() * 0.42) * burst.scale;
                level.addParticle(ParticleTypes.DRAGON_BREATH, pos.x, pos.y, pos.z,
                        dir.x * speed, (random.nextDouble() - 0.25) * 0.18, dir.z * speed);
                if (i % 2 == 0) {
                    level.addParticle(ParticleTypes.REVERSE_PORTAL, pos.x, pos.y, pos.z,
                            dir.x * speed * 0.75, 0.08 + random.nextDouble() * 0.14, dir.z * speed * 0.75);
                }
            }
            // Radial dark burst around the 3-block cylinder.
            for (int i = 0; i < 18; i++) {
                double theta = (i / 18.0) * TAU + random.nextDouble() * 0.2;
                double dx = Math.cos(theta), dz = Math.sin(theta);
                Vec3 pos = burst.origin.add(dx * 0.6 * burst.scale, (0.35 + random.nextDouble() * 0.8) * burst.scale, dz * 0.6 * burst.scale);
                level.addParticle(ParticleTypes.DRAGON_BREATH, pos.x, pos.y, pos.z,
                        dx * 0.28 * burst.scale, 0.04 + random.nextDouble() * 0.08, dz * 0.28 * burst.scale);
            }
        } else if (tick <= 10) {
            // Sweeping shockfront dust & void embers along the advancing cone arc.
            double progress = tick / 10.0;
            double dist = Mth.lerp(progress, 1.2, REACH) * burst.scale;
            for (int i = 0; i < 7; i++) {
                double a = Mth.lerp(random.nextDouble(), -HALF_ANGLE_RAD, HALF_ANGLE_RAD);
                Vec3 dir = rotateHorizontal(burst.forward, burst.right, a);
                Vec3 pos = burst.origin.add(dir.scale(dist))
                        .add(0, (0.25 + random.nextDouble() * 1.8) * burst.scale, 0);
                level.addParticle(ParticleTypes.WITCH, pos.x, pos.y, pos.z,
                        dir.x * 0.10, 0.05 + random.nextDouble() * 0.08, dir.z * 0.10);
                if (i % 3 == 0) {
                    level.addParticle(ParticleTypes.SQUID_INK, pos.x, pos.y, pos.z,
                            dir.x * 0.06, 0.03, dir.z * 0.06);
                }
            }
            // Rising spiral motes on the 3-block perimeter.
            for (int i = 0; i < 3; i++) {
                double theta = tick * 0.65 + i * (TAU / 3.0);
                double r = (RADIUS - 0.15 + random.nextDouble() * 0.35) * burst.scale;
                Vec3 pos = burst.origin.add(Math.cos(theta) * r, (0.2 + progress * 1.4) * burst.scale, Math.sin(theta) * r);
                level.addParticle(ParticleTypes.PORTAL, pos.x, pos.y, pos.z, 0, 0.12, 0);
            }
        } else if (tick <= 14) {
            // Lingering dragon aura sparks drifting upward.
            for (int i = 0; i < 4; i++) {
                double a = Mth.lerp(random.nextDouble(), -HALF_ANGLE_RAD, HALF_ANGLE_RAD);
                double d = (1.5 + random.nextDouble() * (REACH - 1.5)) * burst.scale;
                Vec3 pos = burst.origin.add(rotateHorizontal(burst.forward, burst.right, a).scale(d))
                        .add(0, (0.4 + random.nextDouble() * 1.6) * burst.scale, 0);
                level.addParticle(ParticleTypes.END_ROD, pos.x, pos.y, pos.z, 0, 0.06, 0);
            }
        }
    }

    private static Vec3 rotateHorizontal(Vec3 forward, Vec3 right, double angleRad) {
        double c = Math.cos(angleRad), s = Math.sin(angleRad);
        return forward.scale(c).add(right.scale(s));
    }

    private static void quad(VertexConsumer consumer, Matrix4f matrix,
                             Vec3 a, Vec3 b, Vec3 c, Vec3 d,
                             int ca, int cb, int cc, int cd) {
        consumer.addVertex(matrix, (float) a.x, (float) a.y, (float) a.z).setColor(ca);
        consumer.addVertex(matrix, (float) b.x, (float) b.y, (float) b.z).setColor(cb);
        consumer.addVertex(matrix, (float) c.x, (float) c.y, (float) c.z).setColor(cc);
        consumer.addVertex(matrix, (float) d.x, (float) d.y, (float) d.z).setColor(cd);
    }

    private static int argb(int rgb, float alpha) {
        return (Math.clamp(Math.round(alpha * 255.0f), 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    private static boolean finite(Vec3 point) {
        return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z)
                && Math.abs(point.x) <= 30_000_064 && Math.abs(point.y) <= 30_000_064 && Math.abs(point.z) <= 30_000_064;
    }

    private static void updateLevel(ClientLevel level) {
        if (effectLevel != level) {
            BURSTS.clear();
            effectLevel = level;
        }
    }

    @SubscribeEvent
    static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        BURSTS.clear();
        effectLevel = null;
    }
}
