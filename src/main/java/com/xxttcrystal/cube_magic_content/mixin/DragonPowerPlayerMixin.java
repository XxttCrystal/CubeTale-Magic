package com.xxttcrystal.cube_magic_content.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.xxttcrystal.cube_magic_content.spell.DragonPowerSpell;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Player.class)
public abstract class DragonPowerPlayerMixin {
    @ModifyReturnValue(method = "getFlyingSpeed", at = @At("RETURN"))
    private float cubeMagic$slowAirMovementWhileCharging(float speed) {
        return speed * DragonPowerSpell.wingState((Player) (Object) this).airMovementScale();
    }
}
