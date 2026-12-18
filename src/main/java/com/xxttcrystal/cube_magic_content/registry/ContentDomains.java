package com.xxttcrystal.cube_magic_content.registry;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.spell.DomainSuppressionBehavior;
import com.xxttcrystal.cube_magic_content.spell.FireDomainBehavior;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.SpellDomainBehavior;
import com.xxttcrystal.cube_tale_magic_lib.registry.DomainBehaviors;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ContentDomains {
    public static final DeferredRegister<SpellDomainBehavior> BEHAVIORS =
            DeferredRegister.create(DomainBehaviors.REGISTRY_KEY, CubeMagicContent.MOD_ID);
    public static final DeferredHolder<SpellDomainBehavior, DomainSuppressionBehavior> DOMAIN_SUPPRESSION =
            BEHAVIORS.register("domain_suppression", DomainSuppressionBehavior::new);
    public static final DeferredHolder<SpellDomainBehavior, FireDomainBehavior> FIRE_DOMAIN =
            BEHAVIORS.register("fire_domain", FireDomainBehavior::new);

    public static final DeferredHolder<SpellDomainBehavior, com.xxttcrystal.cube_magic_content.spell.EarthRiftBehavior> EARTH_RIFT =
            BEHAVIORS.register("earth_rift", com.xxttcrystal.cube_magic_content.spell.EarthRiftBehavior::new);

    public static final DeferredHolder<SpellDomainBehavior, com.xxttcrystal.cube_magic_content.spell.EarthquakeBehavior> EARTHQUAKE =
            BEHAVIORS.register("earthquake", com.xxttcrystal.cube_magic_content.spell.EarthquakeBehavior::new);

    private ContentDomains() {}

    public static final DeferredHolder<SpellDomainBehavior, com.xxttcrystal.cube_magic_content.spell.DragonPowerField> DRAGON_POWER =
            BEHAVIORS.register("dragon_power", com.xxttcrystal.cube_magic_content.spell.DragonPowerField::new);

    public static void register(IEventBus modBus) {
        BEHAVIORS.register(modBus);
        FireDomainBehavior.registerEvents();
    }
}
