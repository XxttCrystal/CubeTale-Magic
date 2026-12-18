package com.xxttcrystal.cube_magic_content.effect;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

public final class DragonFearEffect extends MobEffect {
    public DragonFearEffect() {
        super(MobEffectCategory.HARMFUL, 0x6A348A);
        multiply(Attributes.MOVEMENT_SPEED, "movement", -0.35);
        multiply(ModAttributes.get("projectile_velocity_multiplier"), "projectile", -0.5);
        multiply(Attributes.ATTACK_DAMAGE, "attack", -0.2);
        multiply(ModAttributes.get("crit_chance"), "critical", -0.5);
    }

    private void multiply(Holder<Attribute> attribute, String path, double amount) {
        addAttributeModifier(attribute, ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "dragon_fear_" + path),
                amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }
}
