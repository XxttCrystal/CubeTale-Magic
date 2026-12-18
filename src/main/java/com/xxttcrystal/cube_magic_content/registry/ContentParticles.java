package com.xxttcrystal.cube_magic_content.registry;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Particle types of this mod; sprites are listed in {@code assets/cube_magic_content/particles/<id>.json}. */
public final class ContentParticles {
    private static final DeferredRegister<ParticleType<?>> TYPES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, CubeMagicContent.MOD_ID);

    /** 烈火领域 particles; ids are frozen in {@link FireDomainResourceIds}. */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> FIRE_DOMAIN_LAVA =
            register(FireDomainResourceIds.PARTICLE_LAVA);
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> FIRE_DOMAIN_RED_RUNE =
            register(FireDomainResourceIds.PARTICLE_RED_RUNE);
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> FIRE_DOMAIN_ORANGE_RUNE =
            register(FireDomainResourceIds.PARTICLE_ORANGE_RUNE);
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> FIRE_DOMAIN_BOUNDARY_SMOKE =
            register(FireDomainResourceIds.PARTICLE_BOUNDARY_SMOKE);
    /** Purple draconic sonic boom burst for 黑龙 BOSS 「龙啸 / 龙吟」. */
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> DRAGON_SONIC_BOOM =
            TYPES.register("dragon_sonic_boom", () -> new SimpleParticleType(true));

    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> BLOOD_DROP =
            com.xxttcrystal.cube_tale_magic_lib.effect.BleedingEffect.BLOOD_DROP;
    public static final DeferredHolder<ParticleType<?>, SimpleParticleType> VORTEX_EXPLOSION =
            TYPES.register("vortex_explosion", () -> new SimpleParticleType(true));

    private ContentParticles() {}

    private static DeferredHolder<ParticleType<?>, SimpleParticleType> register(ResourceLocation id) {
        // Not "override limiter": these are dense ambient effects and should respect the vanilla particle cap.
        return TYPES.register(id.getPath(), () -> new SimpleParticleType(false));
    }

    public static void register(IEventBus bus) { TYPES.register(bus); }
}
