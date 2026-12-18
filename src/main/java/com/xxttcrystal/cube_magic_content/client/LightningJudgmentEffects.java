package com.xxttcrystal.cube_magic_content.client;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.network.LightningJudgmentPayload;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_magic_content.spell.LightningJudgmentSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.PixelLightning;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.SmokeSheetOptions;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellTarget;
import com.xxttcrystal.cube_tale_magic_lib.client.effect.PixelLightningRenderer;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.ClientSpellState;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Gray chant clouds, a thick jagged white-blue strike and branching secondary arcs. */
@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT)
public final class LightningJudgmentEffects {
    private static final int LIFETIME = 12, MAX_STRIKES = 24;
    private static final PixelLightning STYLE = new PixelLightning(List.of(
            new PixelLightning.Layer(0xFFFFFF, 1, 0), new PixelLightning.Layer(0xF5FAFF, 1, 0),
            new PixelLightning.Layer(0xE6F4FF, 0.95f, 0), new PixelLightning.Layer(0xC8E6FF, 0.8f, 0),
            new PixelLightning.Layer(0x9CCFFF, 0.3f, 0)));
    private static final PixelLightning BRANCH = new PixelLightning(List.of(
            new PixelLightning.Layer(0xEDF7FF, 0.95f, 0), new PixelLightning.Layer(0xA4D1FF, 0.4f, 0)));
    private static final PixelLightning UPPER_BRANCH = new PixelLightning(List.of(
            new PixelLightning.Layer(0xF5FAFF, 0.95f, 0), new PixelLightning.Layer(0xE0F0FF, 0.7f, 0),
            new PixelLightning.Layer(0xA4D1FF, 0.35f, 0)));
    private static final PixelLightning SMALL_BRANCH = new PixelLightning(List.of(
            new PixelLightning.Layer(0xE0F0FF, 0.85f, 0)));
    private static final ArrayDeque<Strike> STRIKES = new ArrayDeque<>();
    private static ClientLevel currentLevel;
    private static int received, clouds, rendered;
    private record Branch(List<Vec3> points, PixelLightning style) {}
    private record Strike(Vec3 top, Vec3 end, List<Vec3> trunk, List<Branch> branches, long start) {}
    private LightningJudgmentEffects() {}

    public static void add(LightningJudgmentPayload payload) {
        var level = Minecraft.getInstance().level;
        updateLevel(level);
        if (level == null || !finite(payload.top()) || !finite(payload.end())
                || payload.top().distanceToSqr(payload.end()) > 128 * 128
                || Math.abs(payload.top().x - payload.end().x) > 0.01 || Math.abs(payload.top().z - payload.end().z) > 0.01) return;
        if (new AABB(payload.top(), payload.end()).distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition()) > 128 * 128) return;
        var random = RandomSource.create(payload.seed());
        List<Vec3> trunk = new ArrayList<>();
        int segments = 18;
        for (int i = 0; i <= segments; i++) {
            double t = i / (double) segments;
            Vec3 point = payload.top().lerp(payload.end(), t);
            if (i > 0 && i < segments) {
                double envelope = 0.45 + 0.55 * Math.sin(Math.PI * t);
                point = point.add((random.nextDouble() - 0.5) * 2.6 * envelope, 0,
                        (random.nextDouble() - 0.5) * 2.6 * envelope);
            }
            trunk.add(point);
        }
        List<Branch> branches = new ArrayList<>();
        for (int i = 0; i < 13; i++) {
            // Lower forks stay short and fine; high forks have a thicker core and brighter silhouette.
            Vec3 from = trunk.get(1 + i * (segments - 2) / 12);
            double height = from.y - payload.end().y;
            double scale = 0.25 + 0.75 * Math.clamp(height / 24, 0, 1);
            PixelLightning branchStyle = height < 12 ? SMALL_BRANCH : height < 24 ? BRANCH : UPPER_BRANCH;
            double angle = i * 2.3999632297 + random.nextDouble() * 0.8;
            Vec3 radial = new Vec3(Math.cos(angle), 0, Math.sin(angle));
            List<Vec3> branch = new ArrayList<>();
            branch.add(from);
            int joints = 3 + random.nextInt(3);
            for (int j = 0; j < joints; j++) {
                Vec3 last = branch.getLast();
                Vec3 next = last.add(radial.scale((0.9 + random.nextDouble() * 1.3) * scale))
                        .add((random.nextDouble() - 0.5) * 1.1 * scale, (-0.5 - random.nextDouble() * 1.3) * scale,
                                (random.nextDouble() - 0.5) * 1.1 * scale);
                branch.add(new Vec3(next.x, Math.max(payload.end().y + 0.3, next.y), next.z));
            }
            branches.add(new Branch(List.copyOf(branch), branchStyle));
            if (i % 2 == 0) {
                Vec3 joint = branch.get(2);
                Vec3 split = new Vec3(-radial.z, -0.65, radial.x).scale(scale);
                Vec3 middle = joint.add(split.scale(1.2)).add(radial.scale(0.8 * scale));
                Vec3 tip = joint.add(split.scale(2.3)).add(radial.scale(1.6 * scale));
                branches.add(new Branch(List.of(joint,
                        new Vec3(middle.x, Math.max(payload.end().y + 0.3, middle.y), middle.z),
                        new Vec3(tip.x, Math.max(payload.end().y + 0.3, tip.y), tip.z)),
                        joint.y - payload.end().y >= 24 ? BRANCH : SMALL_BRANCH));
            }
        }
        if (STRIKES.size() >= MAX_STRIKES) STRIKES.removeFirst();
        STRIKES.addLast(new Strike(payload.top(), payload.end(), List.copyOf(trunk), List.copyOf(branches), level.getGameTime()));
        flashWorld(level);
        received++;
    }

    private static void flashWorld(ClientLevel level) {
        // Vanilla LightningBolt uses this timer for sky colour and the world's sky lightmap.
        // ClientLevel.getSkyFlashTime also respects the Hide Lightning Flashes accessibility option.
        level.setSkyFlashTime(Math.max(2, level.getSkyFlashTime()));
    }

    private static boolean finite(Vec3 p) {
        return Double.isFinite(p.x) && Double.isFinite(p.y) && Double.isFinite(p.z)
                && Math.abs(p.x) < 30_000_064 && Math.abs(p.y) < 30_000_064 && Math.abs(p.z) < 30_000_064;
    }
    private static void updateLevel(ClientLevel level) {
        if (level != currentLevel) { STRIKES.clear(); currentLevel = level; }
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var minecraft = Minecraft.getInstance();
        var level = minecraft.level;
        updateLevel(level);
        if (level == null || minecraft.isPaused()) return;
        long now = level.getGameTime();
        STRIKES.removeIf(strike -> now < strike.start || now - strike.start >= LIFETIME);
        if (STRIKES.stream().anyMatch(strike -> now - strike.start < 2)) flashWorld(level);
        int count = 0;
        for (var marker : ClientSpellState.markers()) {
            if (marker.spell() != ContentSpells.LIGHTNING_JUDGMENT.get() || ++count > 24
                    || !(marker.target() instanceof SpellTarget.EntityTarget target)
                    || !(target.resolve(level) instanceof LivingEntity entity) || !entity.isAlive()) continue;
            Vec3 cloud = LightningJudgmentSpell.cloudPosition(entity);
            if (cloud.distanceToSqr(minecraft.gameRenderer.getMainCamera().getPosition()) > 96 * 96) continue;
            double space = cloud.y - entity.getY() - entity.getBbHeight();
            if (space < 0.15) continue;
            float size = (float) Math.min(0.45, space * 0.35);
            for (int i = 0; i < 6; i++) {
                double angle = level.random.nextDouble() * Math.PI * 2, radius = level.random.nextDouble() * 0.65;
                var smoke = new SmokeSheetOptions(0x737782, 0.8f, size, 18, 1.6f);
                level.addParticle(smoke, cloud.x + Math.cos(angle) * radius,
                        cloud.y + (level.random.nextDouble() - 0.5) * Math.min(0.08, space * 0.1), cloud.z + Math.sin(angle) * radius,
                        (level.random.nextDouble() - 0.5) * 0.008, 0, (level.random.nextDouble() - 0.5) * 0.008);
                clouds++;
            }
        }
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        var minecraft = Minecraft.getInstance();
        updateLevel(minecraft.level);
        if (minecraft.level == null || STRIKES.isEmpty()) return;
        long now = minecraft.level.getGameTime();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var buffers = minecraft.renderBuffers().bufferSource();
        var consumer = buffers.getBuffer(PixelLightningRenderer.renderType());
        var camera = event.getCamera().getPosition();
        var matrix = event.getPoseStack().last().pose();
        for (var strike : STRIKES) {
            float age = now - strike.start + partial;
            if (age < 0 || age >= LIFETIME || !event.getFrustum().isVisible(new AABB(strike.top, strike.end).inflate(14))) continue;
            float visibility = age < 3 ? 1 : (LIFETIME - age) / (LIFETIME - 3);
            PixelLightningRenderer.draw(consumer, matrix, camera, strike.trunk, STYLE, visibility);
            for (var branch : strike.branches)
                PixelLightningRenderer.draw(consumer, matrix, camera, branch.points, branch.style, visibility);
            rendered++;
        }
        buffers.endBatch(PixelLightningRenderer.renderType());
    }
    public static int receivedCount() { return received; }
    public static int cloudCount() { return clouds; }
    public static int renderedCount() { return rendered; }
    public static int activeCount() { return STRIKES.size(); }
}
