package com.xxttcrystal.cube_magic_content.client.fire;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.ContentParticles;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

/**
 * Client particles of 烈火领域. Lava and runes are full-bright pixel sprites; smoke is world-lit like campfire smoke.
 * Lava blobs pop up and fall with gravity, red and orange runes (the vanilla enchanting-table glyphs recoloured)
 * drift and fade, dark smoke puffs rise slowly along the domain edge. The caller's velocity is used exactly; the
 * providers do not add the random spread of vanilla particles.
 */
public final class FireDomainParticles {
    public static final int RED_RUNE_RGB = 0xFF3A24, ORANGE_RUNE_RGB = 0xFF9A2A;
    private static int created;

    private FireDomainParticles() {}

    /** Particles created since start, for focused client checks. */
    public static int createdCount() { return created; }

    /** Shared base: exact motion and optional light-independent brightness. */
    abstract static class Base extends TextureSheetParticle {
        private final boolean fullBright;

        Base(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, boolean fullBright) {
            super(level, x, y, z);
            this.fullBright = fullBright;
            setParticleSpeed(vx, vy, vz);
            hasPhysics = false;
            created++;
        }

        @Override public int getLightColor(float partialTick) {
            return fullBright ? 0xF000F0 : super.getLightColor(partialTick);
        }
    }

    /** 熔岩: a 2..4 px molten blob that arcs up and falls, shrinking through three sprites. */
    static final class Lava extends Base {
        private final SpriteSet sprites;

        Lava(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, vx, vy, vz, true);
            this.sprites = sprites;
            gravity = 0.75f;
            friction = 0.98f;
            hasPhysics = true;
            lifetime = 16 + random.nextInt(10);
            quadSize = 0.08f + random.nextFloat() * 0.06f;
            setSpriteFromAge(sprites);
        }

        @Override public void tick() {
            super.tick();
            if (isAlive()) setSpriteFromAge(sprites);
        }

        @Override public float getQuadSize(float partialTick) {
            float t = Math.min(1, (age + partialTick) / lifetime);
            return quadSize * (1 - t * t * 0.5f);
        }

        @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_OPAQUE; }
    }

    /** 红符文 / 橙符文: one random glyph drifting with the caller's velocity, short fade in and long fade out. */
    static final class Rune extends Base {
        Rune(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites, int rgb) {
            super(level, x, y, z, vx, vy, vz, true);
            pickSprite(sprites);
            gravity = 0;
            friction = 0.96f;
            lifetime = 24 + random.nextInt(16);
            quadSize = 0.09f + random.nextFloat() * 0.03f;
            setColor((rgb >> 16 & 255) / 255f, (rgb >> 8 & 255) / 255f, (rgb & 255) / 255f);
            setAlpha(0);
        }

        @Override public void tick() {
            super.tick();
            float t = (float) age / lifetime;
            setAlpha(Mth.clamp(Math.min(t * 6, (1 - t) * 2.2f), 0, 0.95f));
        }

        @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }
    }

    /** 边缘烟: vanilla campfire-smoke sprites tinted charcoal, rising slowly and widening. */
    static final class BoundarySmoke extends Base {
        private final SpriteSet sprites;

        BoundarySmoke(ClientLevel level, double x, double y, double z, double vx, double vy, double vz, SpriteSet sprites) {
            super(level, x, y, z, vx, vy, vz, false);
            this.sprites = sprites;
            gravity = 0;
            friction = 0.95f;
            lifetime = 30 + random.nextInt(20);
            quadSize = 0.22f + random.nextFloat() * 0.12f;
            float grey = 0.20f + random.nextFloat() * 0.08f;
            setColor(grey + 0.04f, grey, grey * 0.92f);
            setAlpha(0);
            roll = oRoll = random.nextFloat() * Mth.TWO_PI;
            setSpriteFromAge(sprites);
        }

        @Override public void tick() {
            oRoll = roll;
            super.tick();
            if (!isAlive()) return;
            roll += 0.02f;
            setSpriteFromAge(sprites);
            float t = (float) age / lifetime;
            setAlpha(Mth.clamp(Math.min(t * 5, 1 - t) * 0.75f, 0, 0.6f));
        }

        @Override public float getQuadSize(float partialTick) { return quadSize * (1 + (age + partialTick) / lifetime); }

        @Override public ParticleRenderType getRenderType() { return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT; }
    }

    @EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    static final class Registration {
        @SubscribeEvent
        static void register(RegisterParticleProvidersEvent event) {
            event.registerSpriteSet(ContentParticles.FIRE_DOMAIN_LAVA.get(), sprites -> (type, level, x, y, z, vx, vy, vz) ->
                    new Lava(level, x, y, z, vx, vy, vz, sprites));
            event.registerSpriteSet(ContentParticles.FIRE_DOMAIN_RED_RUNE.get(), sprites -> runes(sprites, RED_RUNE_RGB));
            event.registerSpriteSet(ContentParticles.FIRE_DOMAIN_ORANGE_RUNE.get(), sprites -> runes(sprites, ORANGE_RUNE_RGB));
            event.registerSpriteSet(ContentParticles.FIRE_DOMAIN_BOUNDARY_SMOKE.get(), sprites -> (type, level, x, y, z, vx, vy, vz) ->
                    new BoundarySmoke(level, x, y, z, vx, vy, vz, sprites));
        }

        private static ParticleProvider<SimpleParticleType> runes(SpriteSet sprites, int rgb) {
            return (type, level, x, y, z, vx, vy, vz) -> new Rune(level, x, y, z, vx, vy, vz, sprites, rgb);
        }
    }
}
