package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.ActionRestrictions;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellDamage;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.DomainContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.SpellDomainBehavior;
import com.xxttcrystal.cube_tale_magic_lib.spell.domain.DomainNetwork;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.neoforge.network.PacketDistributor;

public final class EarthquakeBehavior extends SpellDomainBehavior {
    @Override public boolean tickOnCreation() { return false; }

    @Override public void onTick(DomainContext context) {
        var ground = context.visual().ripple();
        if (ground == null || (context.age() + 1) % ground.interval() != 0) return;
        var center = ground.center();
        var caster = context.caster();
        var offense = OffensiveSnapshot.load(context.data().getCompound("Offense"));
        var physical = DamageHelper.source(context.level(), ModDamageTypes.PHYSICAL, null, null, caster, center, offense);
        var pure = DamageHelper.source(context.level(), ModDamageTypes.TRUE, null, null, caster, center, offense);
        context.level().playSound(null, center.x, center.y, center.z, SoundEvents.DEEPSLATE_BREAK, SoundSource.BLOCKS, 1.15f, 0.55f);
        for (var target : context.targets(ground::touches)) {
            if (target instanceof ServerPlayer player) {
                double distance = Math.hypot(target.getX() - center.x, target.getZ() - center.z);
                PacketDistributor.sendToPlayer(player, new DomainNetwork.Tremor((float)Math.clamp(1 - 0.7 * distance / ground.radius(), 0.3, 1),
                        context.visual().seed() + context.age()));
            }
            if (!target.isAttackable() || target.isInvulnerable() || SpellRelations.isAlly(context.origin(), caster, target)
                    || !SpellRelations.canDamage(context.origin(), caster, target)) continue;
            var velocity = target.getDeltaMovement();
            boolean impulse = target.hasImpulse, sync = target.hurtMarked;
            boolean accepted = SpellDamage.hurt(target, physical, context.data().getFloat("Physical"), pure, EarthquakeSpell.TRUE_DAMAGE);
            if (accepted && target.isAlive() && !ActionRestrictions.controlImmune(target)) {
                target.setDeltaMovement(0, 0.20, 0);
                target.hasImpulse = true; target.hurtMarked = true;
                target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 30, 1), caster);
            } else {
                target.setDeltaMovement(velocity); target.hasImpulse = impulse; target.hurtMarked = sync;
            }
        }
    }
}
