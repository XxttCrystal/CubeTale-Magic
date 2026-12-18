package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellDamage;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.*;
import com.xxttcrystal.cube_tale_magic_lib.effect.ExtremeSlowness;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.List;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;

public final class EarthRiftBehavior extends SpellDomainBehavior {
    @Override public boolean tickOnCreation() { return false; }

    private static List<LivingEntity> enemies(DomainContext context) {
        var fracture = context.visual().fracture();
        var caster = context.caster();
        if (fracture == null) return List.of();
        return context.targets(target -> !target.isSpectator() && !target.isInvulnerable() && target.isAttackable()
                && fracture.touches(target.getBoundingBox()) && !SpellRelations.isAlly(context.origin(), caster, target)
                && SpellRelations.canDamage(context.origin(), caster, target));
    }

    @Override public void onStart(DomainContext context) {
        for (var target : enemies(context)) target.addEffect(new MobEffectInstance(ExtremeSlowness.EFFECT,
                context.data().getInt("SlowTicks")), context.caster());
    }

    @Override public void onTick(DomainContext context) {
        if ((context.age() + 1) % 10 != 0) return;
        var targets = enemies(context);
        if (targets.isEmpty()) return;
        var snapshot = OffensiveSnapshot.load(context.data().getCompound("Offense"));
        var earth = DamageHelper.source(context.level(), ModDamageTypes.EARTH, null, null, context.caster(), context.anchor(), snapshot);
        var physical = DamageHelper.source(context.level(), ModDamageTypes.PHYSICAL, null, null, context.caster(), context.anchor(), snapshot);
        float half = context.data().getFloat("HalfDamage");
        for (var target : targets) {
            var velocity = target.getDeltaMovement();
            boolean impulse = target.hasImpulse, velocitySync = target.hurtMarked;
            try {
                SpellDamage.hurt(target, earth, half, physical, half);
            } finally {
                target.setDeltaMovement(velocity);
                target.hasImpulse = impulse;
                target.hurtMarked = velocitySync;
            }
        }
    }
}
