package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.network.DragonMomentumPayload;
import com.xxttcrystal.cube_magic_content.spell.DragonMomentumSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.PixelLightning;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.ScreenFlash;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.BladeTrailRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.EntityAfterimageModel;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.PixelLightningRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.ScreenFlashRenderer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.player.Player;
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
 * 龙势 client VFX:
 * - Blink warp: twin helical dark-violet tether ribbons + void pixel-lightning connecting departure and destination,
 *   expanding arrival spiral ribbons, staged particles, and subtle caster-only warp screen flash.
 * - Dash slash: twin intersecting violet flame blades along the 9-block dash path, mid-path void
 *   crack arcs, terminal horizontal crescent sweep, and hit-amplified sparks.
 * - Both movements replay frozen player skin/model snapshots on the authoritative path, denser near arrival.
 * - 1s invulnerability protection: tight dual orbiting dark-violet/lavender guard ribbons around the protected player.
 */
@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT)
public final class DragonMomentumEffects {
    private static final int BLINK_LIFE = 16;
    private static final int DASH_LIFE = 18;
    private static final int MAX_BURSTS = 16;
    private static final int MAX_IMAGES = 8, MAX_RENDERED_IMAGES = 64, MAX_GUARDS = 32;
    private static final double MAX_PATH_LENGTH = 256;
    private static final double RANGE_SQUARED = 72 * 72;
    private static final double TAU = Math.PI * 2.0;

    private static final PixelLightning VOID_TETHER = new PixelLightning(List.of(
            new PixelLightning.Layer(0xFBE8FF, 0.94f, 0),
            new PixelLightning.Layer(0xC262FF, 0.56f, 0),
            new PixelLightning.Layer(0x4B107D, 0.26f, 0.5)
    ));
    private static final PixelLightning SLASH_SPARK = new PixelLightning(List.of(
            new PixelLightning.Layer(0xB64FFF, 0.96f, 0),
            new PixelLightning.Layer(0xDC9EFF, 0.62f, 0),
            new PixelLightning.Layer(0x691FB5, 0.30f, 0.5)
    ));
    private static final ScreenFlash BLINK_FLASH = new ScreenFlash(1, 5, 0, 0x7A24C8, 0.11f, 0f);
    private static final ScreenFlash DASH_FLASH = new ScreenFlash(1, 6, 0, 0xB86BFF, 0.14f, 0f);

    private static final ArrayDeque<Burst> BURSTS = new ArrayDeque<>();
    private static ClientLevel effectLevel;

    private static final class Burst {
        final int kind;
        final Vec3 start;
        final Vec3 end;
        final Vec3 dir;
        final Vec3 right;
        final double length;
        final int seed;
        final int hits;
        final long startTick;
        final int life;
        final int casterId;
        final EntityAfterimageModel.Snapshot model;
        final int imageCount;

        Burst(int kind, Vec3 start, Vec3 end, int seed, int hits, long startTick,
              int casterId, EntityAfterimageModel.Snapshot model) {
            this.kind = kind;
            this.start = start;
            this.end = end;
            Vec3 delta = end.subtract(start);
            this.length = Math.max(0.25, delta.length());
            this.dir = delta.lengthSqr() > 1e-6 ? delta.normalize() : new Vec3(0, 0, 1);
            Vec3 horiz = new Vec3(-dir.z, 0, dir.x);
            this.right = horiz.lengthSqr() > 1e-6 ? horiz.normalize() : new Vec3(1, 0, 0);
            this.seed = seed;
            this.hits = hits;
            this.startTick = startTick;
            this.life = kind == DragonMomentumPayload.KIND_DASH_SLASH ? DASH_LIFE : BLINK_LIFE;
            this.casterId = casterId;
            this.model = model;
            this.imageCount = model == null || delta.lengthSqr() < 0.09 ? 0
                    : Mth.clamp((int) Math.ceil(delta.length() / 1.25), 2, MAX_IMAGES);
        }

        Vec3 image(int index) {
            // A concave mapping gives strictly decreasing gaps toward the real destination.
            // Stop just short of the living player, keeping even a short dash's copies distinguishable.
            double u = (index + 0.25) / imageCount;
            return start.lerp(end, 0.96 * (1 - Math.pow(1 - u, 1.7)));
        }

        AABB bounds() {
            return new AABB(start, end).inflate(3.5, 3.0, 3.5);
        }
    }

    private DragonMomentumEffects() {}

    public static void add(DragonMomentumPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || !finite(payload.start()) || !finite(payload.end())
                || payload.start().distanceToSqr(payload.end()) > MAX_PATH_LENGTH * MAX_PATH_LENGTH
                || (payload.kind() != DragonMomentumPayload.KIND_BLINK
                && payload.kind() != DragonMomentumPayload.KIND_DASH_SLASH)) return;
        updateLevel(level);

        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        if (new AABB(payload.start(), payload.end()).distanceToSqr(camera) > RANGE_SQUARED) return;
        var caster = level.getEntity(payload.casterId());
        if (caster != null && caster.isInvisible()) return;
        EntityAfterimageModel.Snapshot model = caster instanceof Player player && player.isAlive() && !player.isSpectator()
                ? EntityAfterimageModel.capture(player, 1).orElse(null) : null;

        if (BURSTS.size() >= MAX_BURSTS) BURSTS.removeFirst();
        Burst burst = new Burst(payload.kind(), payload.start(), payload.end(),
                payload.seed(), payload.hits(), level.getGameTime(), payload.casterId(), model);
        BURSTS.addLast(burst);
        spawnInitialParticles(level, burst);

        if (mc.player != null && mc.player.getId() == payload.casterId()) {
            ScreenFlashRenderer.add(payload.kind() == DragonMomentumPayload.KIND_DASH_SLASH ? DASH_FLASH : BLINK_FLASH);
        }
    }

    @SubscribeEvent
    static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            clear();
            return;
        }
        updateLevel(level);
        long now = level.getGameTime();
        Vec3 camera = mc.gameRenderer.getMainCamera().getPosition();
        BURSTS.removeIf(burst -> now < burst.startTick || now - burst.startTick >= burst.life
                || burst.bounds().distanceToSqr(camera) > RANGE_SQUARED);
        // Ambient invulnerability guard motes
        if (!mc.isPaused() && (now & 1L) == 0L) {
            int guards = 0;
            for (Player player : level.players()) {
                if (!player.isAlive() || player.isSpectator() || player.isInvisible()
                        || player.distanceToSqr(camera) > RANGE_SQUARED || !DragonMomentumSpell.isProtected(player)) continue;
                boolean firstPersonSelf = player == mc.player && mc.options.getCameraType().isFirstPerson();
                if (firstPersonSelf) continue;
                double angle = (now * 0.65) + player.getId();
                double r = 0.55;
                level.addParticle(ParticleTypes.END_ROD,
                        player.getX() + Math.cos(angle) * r,
                        player.getY() + 0.35 + (now % 10) * 0.12,
                        player.getZ() + Math.sin(angle) * r,
                        0, 0.02, 0);
                if (++guards >= MAX_GUARDS) break;
            }
        }
    }

    @SubscribeEvent
    static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) {
            clear();
            return;
        }
        updateLevel(level);

        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        long gameTime = level.getGameTime();
        float ticks = (gameTime % 2400L) + partial;
        Vec3 camera = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        Matrix4f matrix = pose.last().pose();
        var buffers = mc.renderBuffers().bufferSource();
        boolean drewBlades = false;
        boolean drewFlames = false;
        boolean drewLightning = false;
        drawAfterimages(event, mc, matrix, camera, gameTime, partial);

        if (!BURSTS.isEmpty()) {
            for (Burst burst : BURSTS) {
                float age = (gameTime - burst.startTick) + partial;
                if (age < 0f || age >= burst.life) continue;
                if (burst.bounds().distanceToSqr(camera) > RANGE_SQUARED
                        || !event.getFrustum().isVisible(burst.bounds())) continue;

                float progress = age / burst.life;
                if (burst.kind == DragonMomentumPayload.KIND_DASH_SLASH) {
                    if (BladeTrailRenderer.ready()) {
                        VertexConsumer blades = buffers.getBuffer(BladeTrailRenderer.flamingRenderType());
                        drawDashSlashArcs(blades, matrix, camera, burst, progress);
                        drawTerminalSweep(blades, matrix, camera, burst, progress);
                        drewFlames = true;
                    }
                    if (progress < 0.72f) {
                        VertexConsumer bolts = buffers.getBuffer(PixelLightningRenderer.renderType());
                        drawDashCrackLightning(bolts, matrix, camera, burst, age, progress);
                        drewLightning = true;
                    }
                } else {
                    if (BladeTrailRenderer.ready()) {
                        VertexConsumer blades = buffers.getBuffer(BladeTrailRenderer.renderType());
                        drawBlinkTetherRibbons(blades, matrix, camera, burst, progress);
                        drawArrivalSpiralRibbons(blades, matrix, camera, burst, progress);
                        drewBlades = true;
                    }
                    if (progress < 0.65f) {
                        VertexConsumer bolts = buffers.getBuffer(PixelLightningRenderer.renderType());
                        drawBlinkLightning(bolts, matrix, camera, burst, age, progress);
                        drewLightning = true;
                    }
                }
            }
        }

        // 1-second invulnerability protection guard aura
        if (BladeTrailRenderer.ready()) {
            int guards = 0;
            for (Player player : level.players()) {
                if (!player.isAlive() || player.isSpectator() || player.isInvisible() || !DragonMomentumSpell.isProtected(player)) continue;
                if (player == mc.player && mc.options.getCameraType().isFirstPerson()) continue;
                if (player.position().distanceToSqr(camera) > RANGE_SQUARED) continue;
                if (!event.getFrustum().isVisible(player.getBoundingBox().inflate(1.2))) continue;

                Vec3 pos = new Vec3(
                        Mth.lerp(partial, player.xo, player.getX()),
                        Mth.lerp(partial, player.yo, player.getY()),
                        Mth.lerp(partial, player.zo, player.getZ()));
                VertexConsumer blades = buffers.getBuffer(BladeTrailRenderer.renderType());
                drawProtectionGuard(blades, matrix, camera, pos, player, ticks);
                drewBlades = true;
                if (++guards >= MAX_GUARDS) break;
            }
        }

        if (drewFlames) buffers.endBatch(BladeTrailRenderer.flamingRenderType());
        if (drewBlades) buffers.endBatch(BladeTrailRenderer.renderType());
        if (drewLightning) buffers.endBatch(PixelLightningRenderer.renderType());
    }

    private static void drawAfterimages(RenderLevelStageEvent event, Minecraft mc, Matrix4f matrix,
                                        Vec3 camera, long now, float partial) {
        var buffers = mc.renderBuffers().bufferSource();
        // Prefer nearby bursts under load, then blend the selected skin surfaces back to front.
        List<Burst> visible = BURSTS.stream().filter(burst -> burst.model != null && burst.imageCount > 0
                        && now >= burst.startTick && now - burst.startTick < burst.life
                        && burst.bounds().distanceToSqr(camera) <= RANGE_SQUARED
                        && event.getFrustum().isVisible(burst.bounds()))
                .sorted(Comparator.comparingDouble(burst -> burst.bounds().distanceToSqr(camera)))
                .limit(MAX_RENDERED_IMAGES / MAX_IMAGES).toList();
        List<Burst> sorted = new ArrayList<>(visible);
        sorted.sort(Comparator.comparingDouble((Burst burst) -> burst.bounds().getCenter().distanceToSqr(camera)).reversed());
        for (Burst burst : sorted) {
            var caster = mc.level.getEntity(burst.casterId);
            if (caster != null && (caster.isInvisible() || !caster.isAlive())) continue;
            boolean ownFirstPerson = mc.player != null && mc.player.getId() == burst.casterId
                    && mc.options.getCameraType().isFirstPerson();
            VertexConsumer consumer = buffers.getBuffer(burst.model.renderType());
            float age = now - burst.startTick + partial;
            for (int i = 0; i < burst.imageCount; i++) {
                Vec3 origin = burst.image(i);
                if (origin.distanceToSqr(camera) > RANGE_SQUARED
                        || ownFirstPerson && origin.add(0, 0.9, 0).distanceToSqr(camera) < 1.6 * 1.6) continue;
                // Departure copies are older and fainter. The captured pose never follows the live entity.
                float life = burst.life - (burst.imageCount - 1 - i) * 0.65f;
                float fade = Mth.clamp(1 - age / life, 0, 1);
                float opacity = (0.22f + 0.24f * (i + 1) / burst.imageCount) * fade * fade;
                burst.model.draw(consumer, matrix, origin.subtract(camera), 0xD6A5FF, opacity);
            }
            buffers.endBatch(burst.model.renderType());
        }
    }

    private static void drawBlinkTetherRibbons(VertexConsumer consumer, Matrix4f matrix, Vec3 camera,
                                               Burst burst, float progress) {
        float fade = (1.0f - progress) * (1.0f - progress);
        if (fade <= 0.02f) return;

        Vec3 from = burst.start.add(0, 0.95, 0);
        Vec3 to = burst.end.add(0, 0.95, 0);
        Vec3 up = new Vec3(0, 1, 0);
        final int samples = 14;
        // Ribbon sweeps swiftly from start toward end
        float tailT = Mth.clamp(progress * 1.15f - 0.15f, 0.0f, 0.95f);
        float headT = Mth.clamp(0.45f + progress * 0.95f, 0.0f, 1.0f);
        if (headT - tailT < 0.05f) return;

        for (int arm = 0; arm < 2; arm++) {
            double phase = arm * Math.PI + (burst.seed & 255) * 0.02;
            List<BladeTrailRenderer.Section> sections = new ArrayList<>(samples);
            for (int s = 0; s < samples; s++) {
                float u = s / (float) (samples - 1);
                float t = Mth.lerp(u, headT, tailT);
                double helixAngle = t * TAU * 1.65 + phase + progress * 4.5;
                double radius = 0.28 * Math.sin(t * Math.PI) * (1.0 - progress * 0.55);
                Vec3 offset = burst.right.scale(Math.cos(helixAngle) * radius)
                        .add(up.scale(Math.sin(helixAngle) * radius * 0.85));
                Vec3 center = from.lerp(to, t).add(offset);
                Vec3 radial = burst.right.scale(Math.cos(helixAngle + 1.2))
                        .add(up.scale(Math.sin(helixAngle + 1.2))).normalize();
                double width = (0.11 + 0.09 * Math.sin(u * Math.PI)) * BladeTrailRenderer.taper(u);
                sections.add(new BladeTrailRenderer.Section(
                        center.subtract(radial.scale(width * 0.5)).subtract(camera),
                        center.add(radial.scale(width * 0.5)).subtract(camera),
                        u));
            }
            BladeTrailRenderer.draw(consumer, matrix, sections, 0x805A169E, 0xF0E8B8FF, fade);
        }
    }

    private static void drawArrivalSpiralRibbons(VertexConsumer consumer, Matrix4f matrix, Vec3 camera,
                                                 Burst burst, float progress) {
        float fade = (1.0f - progress) * (1.0f - progress * 0.6f);
        if (fade <= 0.02f) return;

        final int samples = 12;
        double baseR = 0.45 + progress * 1.45;
        for (int arm = 0; arm < 2; arm++) {
            double startAngle = arm * Math.PI + (burst.seed & 127) * 0.05;
            List<BladeTrailRenderer.Section> sections = new ArrayList<>(samples);
            for (int s = 0; s < samples; s++) {
                float u = s / (float) (samples - 1);
                double theta = startAngle + progress * 4.8 - u * 2.5;
                double r = Math.max(0.18, baseR - u * 0.42);
                double y = 0.18 + (1.0 - u) * (0.65 + progress * 1.15);
                Vec3 radial = new Vec3(Math.cos(theta), 0, Math.sin(theta));
                Vec3 center = burst.end.add(radial.scale(r)).add(0, y, 0);
                double width = 0.16 * BladeTrailRenderer.taper(u);
                sections.add(new BladeTrailRenderer.Section(
                        center.add(0, -width * 0.45, 0).subtract(camera),
                        center.add(0, width * 0.55, 0).subtract(camera),
                        u));
            }
            BladeTrailRenderer.draw(consumer, matrix, sections, 0x7A4E1285, 0xF0F5D6FF, fade);
        }
    }

    private static void drawBlinkLightning(VertexConsumer consumer, Matrix4f matrix,
                                           Vec3 camera, Burst burst, float age, float progress) {
        int jitterStep = (int) (age * 0.65f);
        RandomSource random = RandomSource.create(burst.seed ^ (jitterStep * 0x45D9F3BL));
        float alpha = (1.0f - progress / 0.65f);
        if (alpha <= 0.05f) return;

        Vec3 from = burst.start.add(0, 0.95, 0);
        Vec3 to = burst.end.add(0, 0.95, 0);
        int segments = Mth.clamp((int) Math.ceil(burst.length * 1.4), 4, 14);
        for (int i = 0; i < 2; i++) {
            List<Vec3> pts = new ArrayList<>(segments + 1);
            pts.add(from);
            for (int s = 1; s < segments; s++) {
                float t = s / (float) segments;
                double spread = 0.48 * Math.sin(t * Math.PI);
                Vec3 p = from.lerp(to, t).add(
                        (random.nextDouble() - 0.5) * 2.0 * spread,
                        (random.nextDouble() - 0.5) * 1.3 * spread,
                        (random.nextDouble() - 0.5) * 2.0 * spread);
                pts.add(p);
            }
            pts.add(to);
            PixelLightningRenderer.draw(consumer, matrix, camera, pts, VOID_TETHER, Mth.clamp(alpha, 0f, 1f));
        }
    }

    private static void drawDashSlashArcs(VertexConsumer consumer, Matrix4f matrix, Vec3 camera,
                                          Burst burst, float progress) {
        float fade = (1.0f - progress) * (1.0f - progress * 0.45f);
        if (fade <= 0.02f) return;

        Vec3 from = burst.start.add(0, 1.0, 0);
        Vec3 to = burst.end.add(0, 1.0, 0);
        Vec3 up = new Vec3(0, 1, 0);
        final int samples = 16;

        // Twin intersecting curved slash ribbons spanning the entire dash corridor
        for (int blade = 0; blade < 2; blade++) {
            double sideSign = blade == 0 ? 1.0 : -1.0;
            double tilt = blade == 0 ? 0.35 : -0.35;
            List<BladeTrailRenderer.Section> sections = new ArrayList<>(samples);
            for (int s = 0; s < samples; s++) {
                float u = s / (float) (samples - 1);
                float t = Mth.lerp(u, 1.0f, Mth.clamp(progress * 1.35f - 0.12f, 0, 0.95f));
                double arch = Math.sin(t * Math.PI);
                double lat = sideSign * (0.44 + 0.68 * arch) * (1.0 + progress * 0.35);
                double vert = tilt * arch + Math.sin(t * TAU) * 0.14;
                Vec3 center = from.lerp(to, t).add(burst.right.scale(lat)).add(0, vert, 0);
                Vec3 edgeAxis = burst.right.scale(0.85 * sideSign).add(up.scale(tilt * 0.7)).normalize();
                // The shared renderer already tapers the blade; avoid applying its taper twice.
                double width = (0.64 + 0.28 * arch) * (1 - progress * 0.55);
                sections.add(new BladeTrailRenderer.Section(
                        center.subtract(edgeAxis.scale(width * 1.35)).subtract(camera),
                        center.add(edgeAxis.scale(width * 0.65)).subtract(camera),
                        u));
            }
            int root = blade == 0 ? 0xEE7417BA : 0xD05B12AB;
            int tip = blade == 0 ? 0xFFBC54FF : 0xE89838FF;
            BladeTrailRenderer.drawFlaming(consumer, matrix, sections, root, tip, fade);
            BladeTrailRenderer.drawFireWake(consumer, matrix, sections, 6, 1.40, 0xFF9925FF, fade);
        }
    }

    private static void drawTerminalSweep(VertexConsumer consumer, Matrix4f matrix, Vec3 camera,
                                          Burst burst, float progress) {
        float fade = (1.0f - progress) * (1.0f - progress);
        if (fade <= 0.02f) return;

        float strike = Mth.clamp(progress / 0.36f, 0, 1);
        float ease = 1 - (1 - strike) * (1 - strike) * (1 - strike);
        final int samples = 20;
        double radius = 1.78 + ease * 1.10 + progress * 0.25;
        double sweepSpan = Math.toRadians(145.0) * (0.25 + 0.75 * ease);
        double baseYaw = Math.atan2(burst.dir.z, burst.dir.x);
        double headYaw = baseYaw - Math.toRadians(80) + Math.toRadians(160) * ease;

        List<BladeTrailRenderer.Section> sections = new ArrayList<>(samples);
        for (int s = 0; s < samples; s++) {
            float u = s / (float) (samples - 1);
            double theta = headYaw - u * sweepSpan;
            Vec3 radial = new Vec3(Math.cos(theta), 0, Math.sin(theta));
            double y = 1.05 + Math.sin(theta - baseYaw) * 0.38;
            Vec3 inner = burst.end.add(radial.scale(radius * 0.40)).add(0, y - 0.06, 0);
            Vec3 outer = burst.end.add(radial.scale(radius)).add(0, y + 0.06, 0);
            sections.add(new BladeTrailRenderer.Section(inner.subtract(camera), outer.subtract(camera), u));
        }
        int tip = burst.hits > 0 ? 0xFFBF54FF : 0xFFA33DFF;
        BladeTrailRenderer.drawFlaming(consumer, matrix, sections, 0xE87316B6, tip, fade);
        BladeTrailRenderer.drawFireWake(consumer, matrix, sections, 5, 1.65, 0xFFA82BFF, fade);
    }

    private static void drawDashCrackLightning(VertexConsumer consumer, Matrix4f matrix,
                                               Vec3 camera, Burst burst, float age, float progress) {
        int jitterStep = (int) (age * 0.6f);
        RandomSource random = RandomSource.create(burst.seed ^ 0x51A5L ^ (jitterStep * 0x9E3779B9L));
        float alpha = (1.0f - progress / 0.72f);
        if (alpha <= 0.05f) return;

        double[] stops = {0.25, 0.55, 0.85};
        for (int i = 0; i < stops.length; i++) {
            Vec3 anchor = burst.start.lerp(burst.end, stops[i]).add(0, 1.0, 0);
            double side = (i % 2 == 0) ? 1.0 : -1.0;
            Vec3 a = anchor.add(burst.right.scale(side * 0.75)).add(0, 0.65, 0);
            Vec3 b = anchor.add(burst.right.scale(-side * 0.75)).add(0, -0.55, 0);
            List<Vec3> pts = new ArrayList<>(5);
            pts.add(a);
            for (int k = 1; k < 4; k++) {
                float t = k / 4.0f;
                pts.add(a.lerp(b, t).add(
                        (random.nextDouble() - 0.5) * 0.45,
                        (random.nextDouble() - 0.5) * 0.35,
                        (random.nextDouble() - 0.5) * 0.45));
            }
            pts.add(b);
            PixelLightningRenderer.draw(consumer, matrix, camera, pts, SLASH_SPARK, Mth.clamp(alpha, 0f, 1f));
        }
    }

    private static void drawProtectionGuard(VertexConsumer consumer, Matrix4f matrix, Vec3 camera,
                                            Vec3 pos, Player player, float ticks) {
        final int samples = 10;
        double r = Math.max(0.55, player.getBbWidth() * 0.82);
        for (int arm = 0; arm < 2; arm++) {
            double headTheta = ticks * 0.48 + arm * Math.PI + player.getId() * 0.7;
            List<BladeTrailRenderer.Section> sections = new ArrayList<>(samples);
            for (int s = 0; s < samples; s++) {
                float u = s / (float) (samples - 1);
                double theta = headTheta - u * 2.6;
                double y = 0.25 + ((arm == 0 ? 0.55 : 1.05) + Math.sin(theta * 1.5 + ticks * 0.2) * 0.22);
                Vec3 radial = new Vec3(Math.cos(theta), 0, Math.sin(theta));
                Vec3 center = pos.add(radial.scale(r)).add(0, y, 0);
                double w = 0.11 * BladeTrailRenderer.taper(u);
                sections.add(new BladeTrailRenderer.Section(
                        center.add(0, -w * 0.5, 0).subtract(camera),
                        center.add(0, w * 0.5, 0).subtract(camera),
                        u));
            }
            BladeTrailRenderer.draw(consumer, matrix, sections, 0x6C4E1085, 0xE6F3D4FF, 0.9f);
        }
    }

    private static void spawnInitialParticles(ClientLevel level, Burst burst) {
        RandomSource random = RandomSource.create(burst.seed ^ 0x13579BL);
        int steps = Mth.clamp((int) Math.ceil(burst.length * 2.5), 6, 26);
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            Vec3 p = burst.start.lerp(burst.end, t).add(0, 0.85, 0);
            double spread = burst.kind == DragonMomentumPayload.KIND_DASH_SLASH ? 0.45 : 0.25;
            level.addParticle(i % 3 == 0 ? ParticleTypes.END_ROD : ParticleTypes.DRAGON_BREATH,
                    p.x + (random.nextDouble() - 0.5) * spread,
                    p.y + (random.nextDouble() - 0.5) * 0.45,
                    p.z + (random.nextDouble() - 0.5) * spread,
                    burst.dir.x * 0.08, 0.02, burst.dir.z * 0.08);
        }
        if (burst.kind == DragonMomentumPayload.KIND_DASH_SLASH) {
            int ringCount = burst.hits > 0 ? 22 : 14;
            for (int i = 0; i < ringCount; i++) {
                double a = i * TAU / ringCount;
                double spd = 0.14 + random.nextDouble() * 0.14;
                level.addParticle(burst.hits > 0 && i % 2 == 0 ? ParticleTypes.END_ROD : ParticleTypes.WITCH,
                        burst.end.x, burst.end.y + 0.95, burst.end.z,
                        Math.cos(a) * spd, 0.04 + random.nextDouble() * 0.08, Math.sin(a) * spd);
            }
        }
    }

    private static void updateLevel(ClientLevel level) {
        if (effectLevel != level) {
            BURSTS.clear();
            effectLevel = level;
        }
    }

    private static void clear() {
        BURSTS.clear();
        effectLevel = null;
    }

    private static boolean finite(Vec3 v) {
        return Double.isFinite(v.x) && Double.isFinite(v.y) && Double.isFinite(v.z)
                && Math.abs(v.x) <= 30_000_064 && Math.abs(v.y) <= 30_000_064 && Math.abs(v.z) <= 30_000_064;
    }
}
