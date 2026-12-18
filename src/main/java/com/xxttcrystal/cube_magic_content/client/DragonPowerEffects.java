package com.xxttcrystal.cube_magic_content.client;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.spell.DragonPowerSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.PixelLightning;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.BladeTrailRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.PixelLightningRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellDomainRenderer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT)
public final class DragonPowerEffects {
    private static final double TAU = Math.PI * 2;
    private static final double RANGE_SQUARED = 64 * 64;
    private static final int MAX_WINGS = 16;
    private static final int MAX_FIELDS = 8;
    private static final PixelLightning SWEEP_SPARK = new PixelLightning(List.of(
            new PixelLightning.Layer(0xB848FF, 0.96f, 0),
            new PixelLightning.Layer(0xD87EFF, 0.62f, 0),
            new PixelLightning.Layer(0x5A16A8, 0.28f, 0.5)
    ));
    private static final RenderType MEMBRANE = RenderType.create("cube_magic_content_dragon_power_membrane",
            DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS, 4096, false, true,
            RenderType.CompositeState.builder()
                    .setShaderState(new RenderStateShard.ShaderStateShard(GameRenderer::getPositionColorShader))
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setCullState(RenderStateShard.NO_CULL)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .createCompositeState(false));

    private DragonPowerEffects() {}

    @SubscribeEvent
    static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || !BladeTrailRenderer.ready()) return;
        Minecraft game = Minecraft.getInstance();
        if (game.level == null) return;
        var buffers = game.renderBuffers().bufferSource();
        Vec3 camera = event.getCamera().getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        long now = game.level.getGameTime();
        Matrix4f matrix = event.getPoseStack().last().pose();
        var domains = SpellDomainRenderer.views();
        List<WingFrame> wings = new ArrayList<>();
        for (Player player : game.level.players()) {
            if (wings.size() >= MAX_WINGS) break;
            var state = DragonPowerSpell.wingState(player);
            int phase = state.phase();
            if (phase == 0 || !player.isAlive() || player.isInvisible()) continue;
            Vec3 bodyFeet = player.getPosition(partial);
            Vec3 effectFeet = phase == 3 ? state.origin() : bodyFeet;
            double cullRadius = phase == 3 ? DragonPowerSpell.CHARGE_RADIUS : 4;
            if (effectFeet.distanceToSqr(camera) > RANGE_SQUARED
                    || !event.getFrustum().isVisible(new AABB(effectFeet, effectFeet).inflate(cullRadius))) continue;
            float age = Math.max(0, now - state.started() + partial);
            if (phase >= 3 && age >= DragonPowerSpell.RELEASE_TICKS) continue;
            float yaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
            Vec3 origin = bodyFeet.add(0, player.getBbHeight() * 0.72, 0);
            Vec3 sweepOrigin = state.origin().add(0, player.getBbHeight() * 0.55, 0);
            boolean firstPerson = event.getCamera().getEntity() == player && game.options.getCameraType().isFirstPerson();
            wings.add(new WingFrame(origin, sweepOrigin, yaw, state.yaw(), age, phase, state.power(), firstPerson));
        }

        if (wings.isEmpty() && domains.isEmpty()) return;
        if (wings.stream().anyMatch(wing -> !wing.firstPerson)) {
            VertexConsumer membrane = buffers.getBuffer(MEMBRANE);
            for (var wing : wings) if (!wing.firstPerson) membrane(membrane, matrix, camera, wing);
            buffers.endBatch(MEMBRANE);
        }
        VertexConsumer facets = buffers.getBuffer(BladeTrailRenderer.renderType());
        for (var wing : wings) {
            if (!wing.firstPerson) ribs(facets, matrix, camera, wing);
            if (wing.phase <= 2) gather(facets, matrix, camera, wing);
        }
        buffers.endBatch(BladeTrailRenderer.renderType());
        VertexConsumer flame = buffers.getBuffer(BladeTrailRenderer.flamingRenderType());
        int drawn = 0;
        for (var view : domains) {
            if (drawn >= MAX_FIELDS) break;
            var snapshot = view.snapshot();
            if (!snapshot.visual().texture().equals(DragonPowerSpell.FIELD_TEXTURE) || view.remaining(now, partial) <= 0
                    || !event.getFrustum().isVisible(snapshot.volume().bounds(snapshot.anchor()))) continue;
            Vec3 origin = snapshot.anchor().add(0, DragonPowerSpell.FIELD_RADIUS, 0);
            if (origin.distanceToSqr(camera) > RANGE_SQUARED) continue;
            field(flame, matrix, camera, origin, view.age(now, partial), snapshot.visual().seed());
            drawn++;
        }
        for (var wing : wings) {
            if (wing.phase == 3) sweep(flame, matrix, camera, wing);
        }
        buffers.endBatch(BladeTrailRenderer.flamingRenderType());

        boolean drewSparks = false;
        VertexConsumer boltOut = null;
        for (var wing : wings) {
            if (wing.phase != 3 || wing.age >= 7.5f) continue;
            if (boltOut == null) boltOut = buffers.getBuffer(PixelLightningRenderer.renderType());
            sweepSparks(boltOut, matrix, camera, wing);
            drewSparks = true;
        }
        if (drewSparks) buffers.endBatch(PixelLightningRenderer.renderType());
    }

    @SubscribeEvent
    static void particles(ClientTickEvent.Post event) {
        Minecraft game = Minecraft.getInstance();
        if (game.level == null || game.player == null || game.isPaused()) return;
        var level = game.level;
        long time = level.getGameTime();
        int emitters = 0;
        for (Player player : level.players()) {
            if (emitters >= MAX_WINGS) break;
            var state = DragonPowerSpell.wingState(player);
            if (player.isInvisible() || player.distanceToSqr(game.player) > 40 * 40) continue;
            if (state.charging()) {
                Vec3 origin = player.position().add(0, 0.7, 0);
                for (int index = 0; index < 3; index++) {
                    double angle = level.random.nextDouble() * TAU;
                    double radius = 2 + level.random.nextDouble() * 6;
                    Vec3 offset = new Vec3(Math.cos(angle) * radius, level.random.nextDouble() * 1.25, Math.sin(angle) * radius);
                    Vec3 point = origin.add(offset);
                    Vec3 velocity = offset.scale(-0.055);
                    level.addParticle(ParticleTypes.DRAGON_BREATH,
                            point.x, point.y, point.z, velocity.x, velocity.y, velocity.z);
                }
                emitters++;
            }
        }
        if (time % 3 != 0) return;
        int fields = 0;
        for (var view : SpellDomainRenderer.views()) {
            if (fields >= MAX_FIELDS) break;
            var snapshot = view.snapshot();
            if (!snapshot.visual().texture().equals(DragonPowerSpell.FIELD_TEXTURE) || view.remaining(time, 0) <= 0) continue;
            Vec3 origin = snapshot.anchor().add(0, DragonPowerSpell.FIELD_RADIUS, 0);
            if (origin.distanceToSqr(game.player.position()) > RANGE_SQUARED) continue;
            for (int index = 0; index < 10; index++) {
                double theta = level.random.nextDouble() * TAU;
                double height = level.random.nextDouble() * 2 - 1;
                double width = Math.sqrt(1 - height * height);
                Vec3 outward = new Vec3(Math.cos(theta) * width, height, Math.sin(theta) * width);
                Vec3 point = origin.add(outward.scale(2 + level.random.nextDouble() * 9));
                level.addParticle(ParticleTypes.DRAGON_BREATH, point.x, point.y, point.z,
                        outward.x * 0.15, outward.y * 0.15, outward.z * 0.15);
            }
            fields++;
        }
    }

    private static void membrane(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, WingFrame wing) {
        for (int side : new int[]{-1, 1}) {
            Vec3[] points = wing.points(side, camera);
            int deep = color(0x271137, 0.65f * wing.opacity());
            int violet = color(0x7B3DAB, 0.62f * wing.opacity());
            int edge = color(0xBA70ED, 0.68f * wing.opacity());
            panel(consumer, matrix, points[0], points[1], points[2], points[3], deep, edge, violet, deep);
            panel(consumer, matrix, points[0], points[3], points[4], points[5], deep, deep, violet, deep);
            panel(consumer, matrix, points[0], points[5], points[6], points[7], deep, deep, violet, deep);
        }
    }

    private static void ribs(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, WingFrame wing) {
        for (int side : new int[]{-1, 1}) {
            Vec3[] points = wing.points(side, camera);
            strip(consumer, matrix, List.of(points[0], points[1], points[2]), 0.11, 0xCFA850F4, 0xF2F3CEFE, wing.opacity());
            strip(consumer, matrix, List.of(points[2], points[3], points[4], points[5], points[6], points[7], points[0]),
                    0.047, 0xAE6024B5, 0xDBDBA3FF, wing.opacity());
            for (int digit : new int[]{4, 6}) {
                strip(consumer, matrix, List.of(points[1], points[1].lerp(points[digit], 0.48).add(0, 0.09, 0), points[digit]),
                        0.045, 0xA46823B0, 0xDAB777E8, wing.opacity());
            }
        }
    }

    private static void gather(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, WingFrame wing) {
        float charge = Mth.clamp(wing.age / (wing.phase == 2 ? DragonPowerSpell.AIR_TICKS : DragonPowerSpell.GROUND_TICKS), 0, 1);
        for (int strand = 0; strand < 3; strand++) {
            List<Vec3> points = new ArrayList<>(19);
            double heading = wing.age * 0.18 + strand * TAU / 3;
            for (int index = 0; index <= 18; index++) {
                double along = index / 18.0;
                double radius = 1.25 + along * 6.4;
                double angle = heading - along * 1.8;
                points.add(wing.origin.add(Math.cos(angle) * radius, -1.10 + 0.14 * Math.cos(angle * 2 + wing.age * 0.15),
                        Math.sin(angle) * radius).subtract(camera));
            }
            strip(consumer, matrix, points, 0.08 + 0.15 * charge, 0x7A6D26CC, 0xD9E7AEFF, 0.45f + 0.35f * charge);
        }
    }

    private static void sweep(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, WingFrame wing) {
        float progress = Mth.clamp(wing.age / DragonPowerSpell.RELEASE_TICKS, 0f, 1f);
        float expand = (float) WingFrame.ease(wing.age / 5.5);
        float alpha = progress < 0.12f ? progress / 0.12f : Mth.clamp(1f - (progress - 0.12f) / 0.88f, 0f, 1f);
        double maxRadius = 1.8 + (DragonPowerSpell.CHARGE_RADIUS - 1.8) * expand;
        // Align horizontal slash heading with caster facing: sweep right-to-left across the front into a 330° grand cleave.
        double facingRad = (wing.sweepYaw + 90f) * Mth.DEG_TO_RAD;
        double startBase = facingRad - Math.toRadians(145);
        double totalSpan = Math.toRadians(335);
        double head = startBase + totalSpan * Mth.clamp(wing.age / 5.0f, 0.18f, 1.0f);
        double tail = Math.max(startBase, head - totalSpan * (0.82 - 0.34 * progress));

        if (head - tail > 0.10) {
            double mainWidth = 2.85 * (1.0 - 0.25 * progress);
            int bladeInner = wing.power >= 0.45f ? 0xCC9A2CE8 : 0xC87A24D6;
            int bladeEdge = wing.power >= 0.45f ? 0xFFBE4DFF : 0xFFA23AFF;
            slashArc(consumer, matrix, camera, wing.sweepOrigin.add(0, 0.04, 0),
                    maxRadius, -0.05, tail, head - tail, mainWidth, bladeInner, bladeEdge, alpha, 16);

            // Cross-slanted secondary blade flash for dynamic dragon cleave depth.
            slashArc(consumer, matrix, camera, wing.sweepOrigin.add(0, 0.14, 0),
                    maxRadius * 0.86, 0.32, tail + 0.22, Math.max(0.2, (head - tail) * 0.82),
                    mainWidth * 0.62, 0xB8621AC2, 0xF8A242FF, alpha * 0.82f, 0);
        }

    }

    private static void slashArc(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, Vec3 origin, double radius,
                                 double tilt, double start, double span, double width, int inner, int edge, float alpha, int fires) {
        int steps = 36;
        List<BladeTrailRenderer.Section> sections = new ArrayList<>(steps + 1);
        Vec3 center = origin.subtract(camera);
        for (int index = 0; index <= steps; index++) {
            float u = index / (float) steps;
            double angle = start + span * (1.0 - u);
            double axis = Math.sin(angle);
            Vec3 radial = new Vec3(Math.cos(angle), axis * Math.sin(tilt), axis * Math.cos(tilt));
            // Taper sharply at tail and leading tip like a real sweeping crescent blade.
            double taper = Math.sin(u * Math.PI);
            double localWidth = width * (0.12 + 0.88 * Math.pow(taper, 0.65));
            double localRadius = radius * (0.94 + 0.06 * Math.sin(u * Math.PI));
            sections.add(new BladeTrailRenderer.Section(
                    center.add(radial.scale(Math.max(0.25, localRadius - localWidth))),
                    center.add(radial.scale(localRadius)),
                    u * 0.96f));
        }
        BladeTrailRenderer.drawFlaming(consumer, matrix, sections, inner, edge, alpha);
        BladeTrailRenderer.drawFireWake(consumer, matrix, sections, fires, 2.55, 0xFFA324FF, alpha);
    }

    private static void sweepSparks(VertexConsumer boltOut, Matrix4f matrix, Vec3 camera, WingFrame wing) {
        float p = Mth.clamp(wing.age / 7.5f, 0f, 1f);
        float alpha = (1f - p) * (1f - p);
        double expand = WingFrame.ease(wing.age / 5.5);
        double radius = 1.8 + (DragonPowerSpell.CHARGE_RADIUS - 1.8) * expand;
        double facingRad = (wing.sweepYaw + 90f) * Mth.DEG_TO_RAD;
        for (int i = 0; i < 3; i++) {
            double a0 = facingRad - 1.6 + i * 1.55 + wing.age * 0.18;
            double a1 = a0 + 0.85;
            List<Vec3> pts = new ArrayList<>(6);
            for (int s = 0; s <= 5; s++) {
                double t = s / 5.0;
                double ang = Mth.lerp(t, a0, a1);
                double jitterR = Math.sin(s * 2.7 + i * 3.1 + wing.age * 2.3) * 0.28 * Math.sin(t * Math.PI);
                double jitterY = Math.cos(s * 3.1 + i * 1.9 + wing.age * 1.7) * 0.24 * Math.sin(t * Math.PI);
                pts.add(wing.sweepOrigin.add(
                        Math.cos(ang) * (radius + jitterR),
                        0.08 + jitterY,
                        Math.sin(ang) * (radius + jitterR)));
            }
            PixelLightningRenderer.draw(boltOut, matrix, camera, pts, SWEEP_SPARK, alpha);
        }
    }

    private static void field(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, Vec3 origin, float age, int seed) {
        float fade = Mth.clamp((DragonPowerSpell.FIELD_TICKS - age) / 9, 0, 1);
        double timing = (seed & 255) * 0.024 + age * 0.18;
        for (int slice = -2; slice <= 2; slice++) {
            double latitude = slice * 0.44;
            ring(consumer, matrix, camera, origin.add(0, Math.sin(latitude) * DragonPowerSpell.FIELD_RADIUS, 0),
                    Math.cos(latitude) * DragonPowerSpell.FIELD_RADIUS, 0, timing + slice * 1.3, TAU * 0.72,
                    0.13, 0x50501B90, 0x9B8E33E8, fade);
        }
        if (age < 6) {
            float strike = Mth.clamp((age + 0.6f) / 2.0f, 0, 1);
            float alpha = Mth.clamp((6 - age) / 4, 0, 1);
            double radius = DragonPowerSpell.FIELD_RADIUS * (0.55 + 0.45 * strike);
            for (int blade = 0; blade < 2; blade++) {
                double head = (seed & 255) * 0.024 + blade * Math.PI + 3.9 * strike;
                double span = 1.25 + 2.15 * strike;
                slashArc(consumer, matrix, camera, origin, radius, blade == 0 ? 0.58 : -0.64,
                        head - span, span, 2.4, 0xE97822D6, 0xFFB645FF, alpha, 8);
            }
        }
    }

    private static void ring(VertexConsumer consumer, Matrix4f matrix, Vec3 camera, Vec3 origin, double radius,
                             double tilt, double start, double span, double width, int inner, int edge, float alpha) {
        List<BladeTrailRenderer.Section> sections = new ArrayList<>(49);
        Vec3 center = origin.subtract(camera);
        for (int index = 0; index <= 48; index++) {
            double angle = start + span * index / 48;
            double axis = Math.sin(angle);
            Vec3 radial = new Vec3(Math.cos(angle), axis * Math.sin(tilt), axis * Math.cos(tilt));
            sections.add(new BladeTrailRenderer.Section(center.add(radial.scale(radius - width)),
                    center.add(radial.scale(radius)), 0.30f * index / 48));
        }
        BladeTrailRenderer.drawFlaming(consumer, matrix, sections, inner, edge, alpha);
    }

    private static void strip(VertexConsumer consumer, Matrix4f matrix, List<Vec3> points, double width,
                              int root, int tip, float alpha) {
        List<BladeTrailRenderer.Section> sections = new ArrayList<>(points.size());
        for (int index = 0; index < points.size(); index++) {
            Vec3 point = points.get(index);
            sections.add(new BladeTrailRenderer.Section(point.add(0, -width, 0), point, 0.38f * index / (points.size() - 1)));
        }
        BladeTrailRenderer.draw(consumer, matrix, sections, root, tip, alpha);
    }

    private static void panel(VertexConsumer consumer, Matrix4f matrix, Vec3 first, Vec3 second, Vec3 third, Vec3 fourth,
                              int firstColor, int secondColor, int thirdColor, int fourthColor) {
        vertex(consumer, matrix, first, firstColor);
        vertex(consumer, matrix, second, secondColor);
        vertex(consumer, matrix, third, thirdColor);
        vertex(consumer, matrix, fourth, fourthColor);
    }

    private static void vertex(VertexConsumer consumer, Matrix4f matrix, Vec3 point, int argb) {
        consumer.addVertex(matrix, (float) point.x, (float) point.y, (float) point.z).setColor(argb);
    }

    private static int color(int rgb, float alpha) { return Math.round(alpha * 255) << 24 | rgb; }

    private static final Vec3[] SPREAD = {
            new Vec3(0.23, -0.06, -0.20), new Vec3(1.50, 1.12, -1.02), new Vec3(3.50, 0.90, -1.68),
            new Vec3(2.46, 0.34, -1.28), new Vec3(2.92, -0.33, -1.92), new Vec3(1.58, -0.16, -1.23),
            new Vec3(1.87, -1.01, -1.67), new Vec3(0.87, -0.49, -1.00)
    };
    private static final Vec3[] WRAPPED = {
            new Vec3(0.23, -0.06, -0.20), new Vec3(0.95, 0.76, -0.35), new Vec3(0.34, 0.72, 0.93),
            new Vec3(0.71, 0.32, 0.70), new Vec3(0.22, 0.01, 1.08), new Vec3(0.69, -0.14, 0.64),
            new Vec3(0.30, -0.86, 0.94), new Vec3(0.54, -0.58, 0.20)
    };

    private record WingFrame(Vec3 origin, Vec3 sweepOrigin, float yaw, float sweepYaw,
                             float age, int phase, float power, boolean firstPerson) {
        float opacity() {
            return phase >= 3 ? 1 - Mth.clamp(age / DragonPowerSpell.RELEASE_TICKS, 0, 1) : Mth.clamp((age + 1) / 6, 0, 1);
        }

        Vec3[] points(int side, Vec3 camera) {
            // Both ground and airborne charging wrap the wings around the caster; releasing snaps them wide open.
            double fold = switch (phase) {
                case 1, 2 -> ease(age / 6.0) * (0.94 + 0.06 * Math.sin(age * 0.28));
                case 3, 4 -> 1.0 - ease(age / 2.2);
                default -> 0.0;
            };
            float swing = phase == 3 ? side * 28f * (float) ease(age / 3.5) : 0f;
            Vec3[] points = new Vec3[SPREAD.length];
            for (int index = 0; index < points.length; index++) {
                Vec3 point = SPREAD[index].lerp(WRAPPED[index], fold);
                double flex = Math.sin(age * 0.27 + index * 0.25) * 0.10 * point.x;
                // Match dragon_power_air/burst's torso pitch; wings remain attached while the body curls/unfurls.
                Vec3 posed = new Vec3(point.x * side, point.y + flex, point.z);
                if (phase == 2 || phase == 4) {
                    posed = posed.add(0, -0.22, 0).xRot(airBodyPitch() * Mth.DEG_TO_RAD).add(0, 0.22, 0);
                }
                points[index] = posed.yRot((swing - yaw) * Mth.DEG_TO_RAD).add(origin).subtract(camera);
            }
            return points;
        }

        private float airBodyPitch() {
            if (phase == 4) {
                if (age <= 3) return Mth.lerp(1 - (float) Math.pow(1 - Mth.clamp(age / 3, 0, 1), 3), 34, -19);
                if (age <= 7) return Mth.lerp((age - 3) / 4, -19, -8);
                return poseLerp((age - 7) / 6, -8, 0);
            }
            if (age <= 3) return poseLerp(age / 3, 10.2f, 21.76f);
            if (age <= 6) return poseLerp((age - 3) / 3, 21.76f, 34);
            float hold = DragonPowerSpell.AIR_TICKS * 0.55f;
            if (age <= hold) return poseLerp((age - 6) / (hold - 6), 34, 28.56f);
            return poseLerp((age - hold) / (DragonPowerSpell.AIR_TICKS - hold), 28.56f, 34);
        }

        private static float poseLerp(float progress, float start, float end) {
            float eased = (float) (0.5 - 0.5 * Math.cos(Math.PI * Mth.clamp(progress, 0, 1)));
            return Mth.lerp(eased, start, end);
        }

        private static double ease(double value) {
            double fraction = Math.clamp(value, 0, 1);
            return fraction * fraction * (3 - 2 * fraction);
        }
    }
}
