package com.xxttcrystal.cube_magic_content.effect;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;

public final class AirborneEffect extends MobEffect {
    public AirborneEffect() {
        super(MobEffectCategory.BENEFICIAL, 0xA37AF7);
        addAttributeModifier(ModAttributes.get("creative_flight"),
                ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "airborne_flight"),
                1, AttributeModifier.Operation.ADD_VALUE);
    }

    public static boolean extend(LivingEntity entity, int ticks) {
        MobEffectInstance effect = entity.getEffect(ContentEffects.AIRBORNE);
        if (effect == null || effect.isInfiniteDuration()) return false;
        int duration = (int) Math.min(Integer.MAX_VALUE, (long) effect.getDuration() + ticks);
        entity.addEffect(new MobEffectInstance(ContentEffects.AIRBORNE, duration, effect.getAmplifier(),
                effect.isAmbient(), effect.isVisible(), effect.showIcon()));
        return true;
    }
}
