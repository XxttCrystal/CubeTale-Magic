package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.network.GaleLightningPayload;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.EntityAfterimageModel;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.PixelLightningRenderer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/** 疾风掣电: accelerating wind, frozen skin/model afterimages, and pale segmented current at both endpoints. */
@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT)
public final class GaleLightningEffects {
    private static final ResourceLocation ACCELERATION = ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "gale_acceleration");
    private static final ResourceLocation WIND = ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "textures/effect/wind_arc.png");
    private static final int LIFETIME = 16, MAX_BURSTS = 12, MAX_WIND_ENTITIES = 48, MAX_IMAGES = 8;
    /** Wind fades out over these ticks after the boost ends; the full-speed pulse lasts {@code FULL_FLASH}. */
    private static final int WIND_FADE = 6, FULL_FLASH = 10;
    private static final double FULL = 0.999;
    private static final double RANGE_SQUARED = 64 * 64, TAU = Math.PI * 2;
    private static final ArrayDeque<Burst> BURSTS = new ArrayDeque<>();
    private static final Map<Integer, WindMotion> WIND_MOTION = new HashMap<>();
    private static ClientLevel effectLevel;

    private static final class Types {
        static final RenderType WIND_ARCS = RenderType.create("cube_magic_content_gale_wind",
                DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS, 8192, false, true,
                RenderType.CompositeState.builder()
                        .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getPositionTexColorShader))
                        .setTextureState(new RenderStateShard.TextureStateShard(WIND, false, false))
                        .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                        .setCullState(RenderStateShard.NO_CULL)
                        .setWriteMaskState(RenderStateShard.COLOR_WRITE).createCompositeState(false));
    }

    private record Burst(int entityId, Vec3 from, Vec3 to, int seed, long start,
                         EntityAfterimageModel.Snapshot model, double width, double height) {
        AABB bounds() { return new AABB(from, to).inflate(3); }
        int imageCount() { return Math.clamp((int) Math.ceil(from.distanceTo(to) / 1.7), 2, MAX_IMAGES); }
        Vec3 image(int index) { return from.lerp(to, (index + 0.3) / imageCount()); }
    }

    private static final class WindMotion {
        double phase, progress;
        long updated, seen, fullAt = -1, endedAt = -1;

        WindMotion(long now, int entityId) { updated = seen = now; phase = entityId * 0.77; }

        double advance(long now, float partial, double speed) {
            phase = (phase + Math.clamp(now - updated, 0, 2) * speed) % TAU;
            updated = seen = now;
            return phase + partial * speed;
        }
    }

    private GaleLightningEffects() {}

    public static void add(GaleLightningPayload payload) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || !finite(payload.from()) || !finite(payload.to())
                || payload.from().distanceToSqr(payload.to()) > 64 * 64) return;
        updateLevel(level);
        Vec3 camera = minecraft.gameRenderer.getMainCamera().getPosition();
        if (new AABB(payload.from(), payload.to()).distanceToSqr(camera) > RANGE_SQUARED) return;
        var entity = level.getEntity(payload.entityId());
        if (entity != null && entity.isInvisible()) return;
        EntityAfterimageModel.Snapshot model = entity instanceof LivingEntity living
                ? EntityAfterimageModel.capture(living, 1).orElse(null) : null;
        double width = entity == null ? 0.6 : Math.clamp(entity.getBbWidth(), 0.2, 4);
        double height = entity == null ? 1.8 : Math.clamp(entity.getBbHeight(), 0.2, 4);
        if (BURSTS.size() >= MAX_BURSTS) BURSTS.removeFirst();
        BURSTS.addLast(new Burst(payload.entityId(), payload.from(), payload.to(), payload.seed(),
                level.getGameTime(), model, width, height));
    }

    /** Ramp progress 0..1 read from the synchronized movement-speed modifier, or -1 without the boost. */
    private static double progress(LivingEntity entity) {
        var speed = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        var modifier = speed == null ? null : speed.getModifier(ACCELERATION);
        return modifier == null ? -1 : Math.clamp(modifier.amount() / 1.25, 0, 1);
    }

    private static boolean finite(Vec3 point) {
        return Double.isFinite(point.x) && Double.isFinite(point.y) && Double.isFinite(point.z)
                && Math.abs(point.x) <= 30_000_064 && Math.abs(point.y) <= 30_000_064 && Math.abs(point.z) <= 30_000_064;
    }

    private static void updateLevel(ClientLevel level) {
        if (effectLevel != level) {
            BURSTS.clear();
            WIND_MOTION.clear();
            effectLevel = level;
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { updateLevel(null); }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        updateLevel(level);
        if (level == null) return;
        long now = level.getGameTime();
        BURSTS.removeIf(burst -> now < burst.start || now - burst.start >= LIFETIME);
        WIND_MOTION.values().removeIf(motion -> now < motion.seen || now - motion.seen > 2
                || motion.endedAt >= 0 && now - motion.endedAt > WIND_FADE);
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft minecraft = Minecraft.getInstance();
        updateLevel(minecraft.level);
        if (minecraft.level == null) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        long now = minecraft.level.getGameTime();
        Vec3 camera = event.getCamera().getPosition();
        Matrix4f matrix = event.getPoseStack().last().pose();
        var buffers = minecraft.renderBuffers().bufferSource();
        drawWind(event, minecraft, matrix, camera, now, partial);

        List<Burst> visible = BURSTS.stream().filter(burst -> now >= burst.start && now - burst.start < LIFETIME
                && burst.bounds().distanceToSqr(camera) <= RANGE_SQUARED && event.getFrustum().isVisible(burst.bounds())).toList();
        for (Burst burst : visible) {
            if (burst.model == null) continue;
            VertexConsumer consumer = buffers.getBuffer(burst.model.renderType());
            float age = now - burst.start + partial;
            for (int i = 0; i < burst.imageCount(); i++) {
                Vec3 origin = burst.image(i);
                if (ownFirstPerson(minecraft, burst.entityId) && origin.distanceToSqr(camera) < 1.6 * 1.6) continue;
                // Older copies at the start of the trail disappear first; the pose itself stays frozen.
                float opacity = (float) (0.48 * Math.clamp((LIFETIME - age - (burst.imageCount() - 1 - i) * 0.55) / LIFETIME, 0, 1));
                burst.model.draw(consumer, matrix, origin.subtract(camera), 0xB3E8FF, opacity);
            }
            buffers.endBatch(burst.model.renderType());
        }
        if (visible.isEmpty()) return;
        VertexConsumer current = buffers.getBuffer(PixelLightningRenderer.renderType());
        for (Burst burst : visible) drawCurrent(current, matrix, camera, burst, now - burst.start + partial,
                now - burst.start, ownFirstPerson(minecraft, burst.entityId));
        buffers.endBatch(PixelLightningRenderer.renderType());
    }

    private static boolean ownFirstPerson(Minecraft minecraft, int entityId) {
        return minecraft.options.getCameraType().isFirstPerson() && minecraft.player != null && minecraft.player.getId() == entityId;
    }

    private static void drawWind(RenderLevelStageEvent event, Minecraft minecraft, Matrix4f matrix, Vec3 camera, long now, float partial) {
        var buffers = minecraft.renderBuffers().bufferSource();
        VertexConsumer consumer = buffers.getBuffer(Types.WIND_ARCS);
        int drawn = 0;
        for (var candidate : minecraft.level.entitiesForRendering()) {
            if (!(candidate instanceof LivingEntity entity) || entity.isInvisible()
                    || entity.distanceToSqr(camera) > RANGE_SQUARED || !event.getFrustum().isVisible(entity.getBoundingBox().inflate(2))) continue;
            // Attributes synchronize to tracking clients; vanilla does not send every tracked entity's effect list.
            double progress = progress(entity);
            var motion = WIND_MOTION.get(entity.getId());
            float fade = 1;
            if (progress < 0) {
                // The boost just ended (expiry or dash): keep the last ring briefly and let it thin out.
                if (motion == null) continue;
                if (motion.endedAt < 0) motion.endedAt = now;
                fade = (float) Math.clamp(1 - (now - motion.endedAt + partial) / WIND_FADE, 0, 1);
                if (fade <= 0) continue;
                progress = motion.progress;
            } else if (motion == null) {
                if (WIND_MOTION.size() >= MAX_WIND_ENTITIES) continue;
                motion = new WindMotion(now, entity.getId());
                motion.progress = progress;
                WIND_MOTION.put(entity.getId(), motion);
            } else {
                motion.endedAt = -1;
                if (motion.progress < FULL && progress >= FULL) motion.fullAt = now;
                motion.progress = progress;
            }
            float flash = motion.fullAt < 0 ? 0 : (float) Math.clamp(1 - (now - motion.fullAt + partial) / FULL_FLASH, 0, 1);
            double phase = motion.advance(now, partial, 0.10 + 0.25 * progress);
            Vec3 center = entity.getPosition(partial);
            double radius = entity.getBbWidth() * 0.5 + 0.32 + 0.65 * progress + 0.18 * flash;
            boolean own = ownFirstPerson(minecraft, entity.getId());
            int count = 6 + (int) Math.round(progress * 6);
            for (int i = 0; i < count; i++) {
                double height = 0.10 + (i % 3) * entity.getBbHeight() * 0.30;
                // Own first-person wind stays below the eye line, with the growing ring at the periphery.
                if (own && height + 0.75 > entity.getEyeHeight() - 0.25) continue;
                double angle = phase * (i % 2 == 0 ? 1 : -0.85) + i * 2.39996;
                double arcRadius = radius + (i % 2) * 0.12;
                ribbon(consumer, matrix, center.subtract(camera).add(0, height, 0), arcRadius, angle,
                        Math.min(2.4, 2.0 / arcRadius), (float) Math.min(1, (0.55 + progress * 0.30 + flash * 0.25) * fade), flash);
            }
            if (++drawn >= MAX_WIND_ENTITIES) break;
        }
        buffers.endBatch(Types.WIND_ARCS);
    }

    /** The existing 32 x 16 wind texture wraps around a cylinder, rather than facing the camera. */
    private static void ribbon(VertexConsumer consumer, Matrix4f matrix, Vec3 center, double radius, double angle, double span,
                               float opacity, float flash) {
        int alpha = Math.round(opacity * 255), pieces = 10;
        // The full-speed pulse lifts the pale cyan toward white.
        int red = Math.round(222 + 33 * flash), green = Math.round(250 + 5 * flash), blue = Math.round(248 + 7 * flash);
        for (int j = 0; j < pieces; j++) {
            float u0 = (float) j / pieces, u1 = (float) (j + 1) / pieces;
            double a = angle + span * u0, b = angle + span * u1;
            float ax = (float) (center.x + Math.cos(a) * radius), az = (float) (center.z + Math.sin(a) * radius);
            float bx = (float) (center.x + Math.cos(b) * radius), bz = (float) (center.z + Math.sin(b) * radius);
            consumer.addVertex(matrix, ax, (float) center.y, az).setUv(u0, 1).setColor(red, green, blue, alpha);
            consumer.addVertex(matrix, bx, (float) center.y, bz).setUv(u1, 1).setColor(red, green, blue, alpha);
            consumer.addVertex(matrix, bx, (float) center.y + 1, bz).setUv(u1, 0).setColor(red, green, blue, alpha);
            consumer.addVertex(matrix, ax, (float) center.y + 1, az).setUv(u0, 0).setColor(red, green, blue, alpha);
        }
    }

    private static void drawCurrent(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, Burst burst, float age, long tick, boolean own) {
        float fade = (float) Math.pow(Math.clamp(1 - age / LIFETIME, 0, 1), 0.8);
        RandomSource random = RandomSource.create(burst.seed * 31L + tick * 7919L);
        // Separate, visibly segmented chains leap out of both ends; short branching arcs join their bases.
        endpoint(consumer, matrix, camera, burst.from, burst.height, random, fade, own);
        endpoint(consumer, matrix, camera, burst.to, burst.height, random, fade, own);
        for (int i = 0; i < burst.imageCount(); i++) {
            Vec3 center = burst.image(i);
            for (int arc = 0; arc < 2; arc++) {
                List<Vec3> points = new ArrayList<>();
                double phase = tick * 0.45 + i * 1.93 + arc * Math.PI;
                for (int j = 0; j <= 4; j++) {
                    double angle = phase + j * 0.85;
                    double radius = burst.width * 0.5 + 0.22 + random.nextDouble() * 0.16;
                    points.add(center.add(Math.cos(angle) * radius, 0.15 + burst.height * j / 4, Math.sin(angle) * radius));
                }
                draw(consumer, matrix, camera, points, fade * 0.75f, own);
            }
        }
    }

    private static void endpoint(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, Vec3 feet, double height,
                                 RandomSource random, float fade, boolean own) {
        for (int i = 0; i < 5; i++) {
            double angle = i * TAU / 5 + random.nextDouble() * 0.5;
            Vec3 base = feet.add(Math.cos(angle) * 0.35, 0.12 + random.nextDouble() * height * 0.5, Math.sin(angle) * 0.35);
            Vec3 tip = feet.add(Math.cos(angle) * (1.6 + random.nextDouble() * 0.7),
                    0.15 + random.nextDouble() * (height + 0.6), Math.sin(angle) * (1.6 + random.nextDouble() * 0.7));
            List<Vec3> chain = jagged(base, tip, random);
            draw(consumer, matrix, camera, chain, fade, own);
            Vec3 branch = chain.get(chain.size() / 2);
            draw(consumer, matrix, camera, jagged(branch,
                    branch.add((random.nextDouble() - 0.5) * 1.1, 0.3 + random.nextDouble() * 0.5,
                            (random.nextDouble() - 0.5) * 1.1), random), fade * 0.70f, own);
        }
        List<Vec3> ring = new ArrayList<>();
        for (int i = 0; i <= 10; i++) {
            double angle = i * TAU / 10;
            double radius = 0.8 + random.nextDouble() * 0.25;
            ring.add(feet.add(Math.cos(angle) * radius, 0.12 + random.nextDouble() * 0.15, Math.sin(angle) * radius));
        }
        ring.set(ring.size() - 1, ring.getFirst());
        draw(consumer, matrix, camera, ring, fade * 0.7f, own);
    }

    private static List<Vec3> jagged(Vec3 from, Vec3 to, RandomSource random) {
        int segments = Math.clamp((int) Math.ceil(from.distanceTo(to) / 0.65), 2, 8);
        List<Vec3> points = new ArrayList<>(segments + 1);
        points.add(from);
        for (int i = 1; i < segments; i++) points.add(from.lerp(to, (double) i / segments)
                .add((random.nextDouble() - 0.5) * 0.36, (random.nextDouble() - 0.5) * 0.36, (random.nextDouble() - 0.5) * 0.36));
        points.add(to);
        return points;
    }

    private static void draw(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, List<Vec3> points, float fade, boolean own) {
        if (own && points.stream().anyMatch(point -> point.distanceToSqr(camera) < 0.65 * 0.65)) return;
        PixelLightningRenderer.draw(consumer, matrix, camera, points, ThunderFistVisualConfig.style(), fade);
    }
}
