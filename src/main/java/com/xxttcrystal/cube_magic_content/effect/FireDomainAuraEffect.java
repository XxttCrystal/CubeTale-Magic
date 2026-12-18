package com.xxttcrystal.cube_magic_content.effect;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;

/** Defensive bonuses granted to the caster and allies standing in the second form. */
public final class FireDomainAuraEffect extends MobEffect {
    public FireDomainAuraEffect() {
        super(MobEffectCategory.BENEFICIAL, 0xE85B28);
        addAttributeModifier(ModAttributes.get("water_damage_resistance"), id("water_resistance"),
                0.50, AttributeModifier.Operation.ADD_VALUE);
        addAttributeModifier(ModAttributes.get("fire_damage_resistance"), id("fire_resistance"),
                0.25, AttributeModifier.Operation.ADD_VALUE);
    }

    private static net.minecraft.resources.ResourceLocation id(String path) {
        return net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID,
                "fire_domain_" + path);
    }
}
