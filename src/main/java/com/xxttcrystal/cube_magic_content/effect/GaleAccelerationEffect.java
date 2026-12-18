package com.xxttcrystal.cube_magic_content.effect;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.RampingAttributeEffect;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** 疾风掣电's first-stage boost: ramps to 225% of ordinary movement speed over eight seconds. */
public final class GaleAccelerationEffect extends RampingAttributeEffect {
    public static final ResourceLocation MODIFIER_ID =
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "gale_acceleration");
    public static final int RAMP_TICKS = 160;
    public static final double MAXIMUM_MULTIPLIER = 2.25;

    public GaleAccelerationEffect() {
        super(MobEffectCategory.BENEFICIAL, 0xBFEFFF, Attributes.MOVEMENT_SPEED,
                MODIFIER_ID, RAMP_TICKS, MAXIMUM_MULTIPLIER);
    }
}
