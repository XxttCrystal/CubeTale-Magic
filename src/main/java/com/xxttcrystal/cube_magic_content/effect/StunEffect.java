package com.xxttcrystal.cube_magic_content.effect;

import com.xxttcrystal.cube_tale_magic_lib.api.effect.ActionRestrictions;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;

public final class StunEffect extends MobEffect {
    public StunEffect() { super(MobEffectCategory.HARMFUL, 0xC297E4); }

    @Override
    public void onEffectStarted(LivingEntity entity, int amplifier) {
        ActionRestrictions.interrupt(entity);
    }
}
