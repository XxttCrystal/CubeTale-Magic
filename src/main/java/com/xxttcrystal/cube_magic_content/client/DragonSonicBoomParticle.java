package com.xxttcrystal.cube_magic_content.client;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.ContentParticles;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;

/** Full-bright 16-frame purple draconic sonic boom particle replacing vanilla cyan {@code minecraft:sonic_boom}. */
public final class DragonSonicBoomParticle extends TextureSheetParticle {
    private final SpriteSet sprites;

    private DragonSonicBoomParticle(ClientLevel level, double x, double y, double z, SpriteSet sprites) {
        super(level, x, y, z, 0.0, 0.0, 0.0);
        this.sprites = sprites;
        this.lifetime = 16;
        this.quadSize = 1.5f;
        this.rCol = 1.0f;
        this.gCol = 1.0f;
        this.bCol = 1.0f;
        this.alpha = 1.0f;
        this.hasPhysics = false;
        setSpriteFromAge(sprites);
    }

    @Override
    public void tick() {
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        if (this.age++ >= this.lifetime) {
            remove();
        } else {
            setSpriteFromAge(this.sprites);
        }
    }

    @Override
    public int getLightColor(float partialTick) {
        return LightTexture.FULL_BRIGHT;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    @EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    static final class Registration {
        @SubscribeEvent
        static void register(RegisterParticleProvidersEvent event) {
            event.registerSpriteSet(ContentParticles.VORTEX_EXPLOSION.get(), sprites -> {
                var vanilla = new net.minecraft.client.particle.HugeExplosionParticle.Provider(sprites);
                return (type, level, x, y, z, vx, vy, vz) -> {
                    var particle = vanilla.createParticle(type, level, x, y, z, 0, 0, 0);
                    particle.setColor(0.76f, 0.24f, 1f);
                    return particle;
                };
            });
            event.registerSpriteSet(ContentParticles.DRAGON_SONIC_BOOM.get(),
                    sprites -> (type, level, x, y, z, vx, vy, vz) -> new DragonSonicBoomParticle(level, x, y, z, sprites));
        }
    }
}
