package com.xxttcrystal.cube_magic_content.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.xxttcrystal.cube_magic_content.spell.DragonPowerSpell;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LocalPlayer.class)
public abstract class DragonPowerLocalPlayerMixin {
    @ModifyExpressionValue(method = "aiStep", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/world/entity/player/Abilities;getFlyingSpeed()F"))
    private float cubeMagic$slowVerticalFlightWhileCharging(float speed) {
        return speed * DragonPowerSpell.wingState((LocalPlayer) (Object) this).airMovementScale();
    }
}
