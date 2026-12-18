package com.xxttcrystal.cube_magic_content.effect;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_tale_magic_lib.api.attribute.AttributeMath;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageTransformEvent;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.EffectDurations;
import com.xxttcrystal.cube_tale_magic_lib.registry.DamageBranches;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** Curable wet status. Its displayed tier is a marker; every tier uses the same modifiers. */
public final class WetEffect extends MobEffect {
    public static final double RETAINED_FIRE_FRACTION = 0.5;
    public static final double VAPORIZATION_MULTIPLIER = 1.25;

    public WetEffect() {
        super(MobEffectCategory.HARMFUL, 0x3BABCA, ParticleTypes.DRIPPING_WATER);
        addAttributeModifier(ModAttributes.get("water_damage_resistance"), id("wet_water_resistance"),
                AttributeModifier.Operation.ADD_VALUE, amplifier -> -0.10);
        addAttributeModifier(ModAttributes.get("lightning_damage_resistance"), id("wet_lightning_resistance"),
                AttributeModifier.Operation.ADD_VALUE, amplifier -> -0.20);
        addAttributeModifier(Attributes.MOVEMENT_SPEED, id("wet_movement_speed"),
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, amplifier -> -0.05);
        addAttributeModifier(ModAttributes.get("crit_chance"), id("wet_crit_chance"),
                AttributeModifier.Operation.ADD_VALUE, amplifier -> -0.10);
    }

    @Override
    public void onEffectStarted(LivingEntity entity, int amplifier) {
        vaporizeBurning(entity);
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return true;
    }

    @Override
    public boolean applyEffectTick(LivingEntity entity, int amplifier) {
        vaporizeBurning(entity);
        return true;
    }

    private static boolean isActive(LivingEntity entity) {
        var wet = entity.getEffect(ContentEffects.WET);
        return wet != null && (wet.isInfiniteDuration() || wet.getDuration() > 0);
    }

    private static void vaporizeBurning(LivingEntity entity) {
        if (!entity.level().isClientSide && entity.getRemainingFireTicks() > 0) vaporize(entity, 0);
    }

    /** Both burning removal and fire-hit reactions consume Wet, but residual burn time is not future damage. */
    private static void vaporize(LivingEntity target, float originalFireDamage) {
        if (!(target.level() instanceof ServerLevel level) || !isActive(target)) return;
        target.clearFire();
        level.sendParticles(ParticleTypes.CLOUD, target.getX(), target.getY(0.5), target.getZ(),
                8, target.getBbWidth() * 0.4, target.getBbHeight() * 0.25, target.getBbWidth() * 0.4, 0.025);
        int durationCost = (int)Math.min(Integer.MAX_VALUE, Math.ceil((1 + originalFireDamage / 10.0) * 20));
        EffectDurations.shorten(target, ContentEffects.WET, durationCost);
    }

    /** Half stays fire; the removed half becomes a separately settled physical reaction. */
    public static void transformFireDamage(DamageTransformEvent event) {
        LivingEntity target = event.getEntity();
        if (!isActive(target) || !(event.getAmount() > 0) || !event.getSource().is(DamageTypeTags.IS_FIRE)) return;
        float originalFireDamage = event.getAmount();
        var source = event.getSource();
        event.setDamage(source, AttributeMath.multiply(originalFireDamage, RETAINED_FIRE_FRACTION));
        event.addSecondaryDamage(DamageHelper.retype(target, source, ModDamageTypes.PHYSICAL,
                        DamageBranches.PHYSICAL.getKey()),
                AttributeMath.multiply(originalFireDamage, (1 - RETAINED_FIRE_FRACTION) * VAPORIZATION_MULTIPLIER));
        event.afterDamage(accepted -> {
            if (accepted) vaporize(target, originalFireDamage);
        });
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, path);
    }
}
