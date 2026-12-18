package com.xxttcrystal.cube_magic_content.client.fire;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.ContentParticles;
import com.xxttcrystal.cube_magic_content.registry.FireDomainResourceIds;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.DomainState;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellDomainRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Local particle emission for 烈火领域. The server sends only the shared domain snapshot; this client recognises a
 * fire domain by {@link FireDomainResourceIds#DOMAIN_TEXTURE}, reads form and radius from its {@link DomainState},
 * and uses the snapshot's fixed anchor. Nothing here affects gameplay.
 *
 * <ul>
 *   <li>一式 (form 0, fixed): dense vanilla flames over the floor, popping lava blobs and red runes floating up.</li>
 *   <li>二式 (form 1, fixed at release): orange runes circling the boundary, charcoal smoke along the edge and a
 *   moderate scatter of orange runes rising inside.</li>
 * </ul>
 * Emission scales with the particle setting (all / decreased / minimal) and stops beyond 48 blocks.
 */
@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT)
public final class FireDomainEffects {
    private static final double RANGE_SQUARED = 48 * 48;
    private static final int ORBIT_RUNES = 12;
    private static int emitted;

    private FireDomainEffects() {}

    /** Particles requested since start, for focused client checks. */
    public static int emittedCount() { return emitted; }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || minecraft.isPaused()) return;
        ParticleStatus status = minecraft.options.particles().get();
        float density = status == ParticleStatus.ALL ? 1 : status == ParticleStatus.DECREASED ? 0.45f : 0.12f;
        Vec3 camera = minecraft.gameRenderer.getMainCamera().getPosition();
        long now = level.getGameTime();
        for (var view : SpellDomainRenderer.views()) {
            var snapshot = view.snapshot();
            if (!snapshot.visual().texture().equals(FireDomainResourceIds.DOMAIN_TEXTURE)) continue;
            if (view.remaining(now, 0) <= 0) continue;
            DomainState state = snapshot.state();
            Vec3 center = SpellDomainRenderer.renderAnchor(snapshot,
                    minecraft.getTimer().getGameTimeDeltaPartialTick(false));
            if (center.distanceToSqr(camera) > RANGE_SQUARED) continue;
            float age = view.age(now, 0);
            // Ramp up over the 0.5 s opening and fade during the last 0.5 s.
            float life = Math.min(1, Math.min((age + 1) / FireDomainResourceIds.HALF_SECOND_TICKS,
                    view.remaining(now, 0) / FireDomainResourceIds.HALF_SECOND_TICKS));
            double radius = state.radius();
            if (state.form() == 0) formOne(level, center, radius, density * life);
            else formTwo(level, center, radius, age, density * life);
        }
    }

    private static void formOne(ClientLevel level, Vec3 center, double radius, float density) {
        RandomSource random = level.random;
        double area = radius * radius / 9.0;
        // About 14 flames, 1.2 lava blobs and 2 red runes per tick at radius 3 with all particles.
        repeat(random, 14 * area * density, () -> {
            Vec3 p = disc(random, center, radius, 0.05);
            add(level, ParticleTypes.FLAME, p, (random.nextDouble() - 0.5) * 0.02, 0.02 + random.nextDouble() * 0.05,
                    (random.nextDouble() - 0.5) * 0.02);
        });
        repeat(random, 3 * area * density, () -> add(level, ParticleTypes.SMALL_FLAME,
                disc(random, center, radius, 0.3 + random.nextDouble() * 0.8), 0, 0.03, 0));
        repeat(random, 1.2 * area * density, () -> {
            double angle = random.nextDouble() * Mth.TWO_PI, speed = 0.05 + random.nextDouble() * 0.06;
            add(level, ContentParticles.FIRE_DOMAIN_LAVA.get(), disc(random, center, radius, 0.1),
                    Math.cos(angle) * speed, 0.22 + random.nextDouble() * 0.16, Math.sin(angle) * speed);
        });
        repeat(random, 2 * area * density, () -> add(level, ContentParticles.FIRE_DOMAIN_RED_RUNE.get(),
                disc(random, center, radius * 0.9, 0.1 + random.nextDouble() * 0.6),
                (random.nextDouble() - 0.5) * 0.01, 0.025 + random.nextDouble() * 0.02, (random.nextDouble() - 0.5) * 0.01));
    }

    private static void formTwo(ClientLevel level, Vec3 center, double radius, float age, float density) {
        RandomSource random = level.random;
        // A ring of orange runes travelling around the boundary at about 1.1 blocks per second, two heights.
        double turn = age * 0.055 / Math.max(0.5, radius);
        double stepTangent = 0.055;
        for (int i = 0; i < ORBIT_RUNES; i++) {
            // Each slot re-emits now and then; the stream of short-lived glyphs reads as a moving ring.
            if (random.nextFloat() > 0.35f * density) continue;
            double angle = turn + Mth.TWO_PI * i / ORBIT_RUNES;
            double r = radius - 0.15;
            double y = (i % 2 == 0 ? 0.35 : 1.05) + Math.sin(age * 0.08 + i) * 0.12;
            Vec3 p = center.add(Math.cos(angle) * r, y, Math.sin(angle) * r);
            add(level, ContentParticles.FIRE_DOMAIN_ORANGE_RUNE.get(), p,
                    -Math.sin(angle) * stepTangent, 0.004, Math.cos(angle) * stepTangent);
        }
        // Smoke per tick scales with the circumference: about 1.6 puffs at radius 3.
        repeat(random, 1.6 * radius / 3.0 * density, () -> {
            double angle = random.nextDouble() * Mth.TWO_PI;
            Vec3 p = center.add(Math.cos(angle) * radius, 0.1 + random.nextDouble() * 0.5, Math.sin(angle) * radius);
            add(level, ContentParticles.FIRE_DOMAIN_BOUNDARY_SMOKE.get(), p,
                    Math.cos(angle) * 0.008, 0.018 + random.nextDouble() * 0.012, Math.sin(angle) * 0.008);
        });
        repeat(random, 0.8 * radius * radius / 9.0 * density, () -> add(level, ContentParticles.FIRE_DOMAIN_ORANGE_RUNE.get(),
                disc(random, center, radius * 0.85, 0.15 + random.nextDouble() * 1.2),
                (random.nextDouble() - 0.5) * 0.01, 0.02 + random.nextDouble() * 0.015, (random.nextDouble() - 0.5) * 0.01));
    }

    /** Uniform point in the disc at {@code height} above the floor. */
    private static Vec3 disc(RandomSource random, Vec3 center, double radius, double height) {
        double angle = random.nextDouble() * Mth.TWO_PI, r = Math.sqrt(random.nextDouble()) * radius;
        return center.add(Math.cos(angle) * r, height, Math.sin(angle) * r);
    }

    /** Runs {@code action} floor(count) times plus once more with the fractional probability. */
    private static void repeat(RandomSource random, double count, Runnable action) {
        int whole = (int) count;
        if (random.nextDouble() < count - whole) whole++;
        for (int i = 0; i < whole; i++) action.run();
    }

    private static void add(ClientLevel level, ParticleOptions type, Vec3 p, double vx, double vy, double vz) {
        level.addParticle(type, p.x, p.y, p.z, vx, vy, vz);
        emitted++;
    }
}
