package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellArea;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.DomainContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.SpellDomainBehavior;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.SpellDomains;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;

public final class DragonPowerField extends SpellDomainBehavior {
    @Override
    public void onTick(DomainContext context) {
        if (!(context.caster() instanceof ServerPlayer caster) || !caster.isAlive() || caster.level() != context.level()
                || !DragonPowerSpell.ownsField(context.origin().caster(), context.id())) {
            cancel(context);
            return;
        }
        var centre = context.anchor().add(0, DragonPowerSpell.FIELD_RADIUS, 0);
        if (context.age() % 4 == 0) {
            for (int spoke = 0; spoke < 8; spoke++) {
                double angle = spoke * Math.PI / 4 + context.age() * 0.14;
                double radius = DragonPowerSpell.FIELD_RADIUS * (0.45 + 0.5 * ((context.age() % 16) / 16.0));
                context.level().sendParticles(net.minecraft.core.particles.ParticleTypes.DRAGON_BREATH,
                        centre.x + radius * Math.cos(angle), centre.y + Math.sin(angle) * 1.3, centre.z + radius * Math.sin(angle),
                        4, 0.3, 0.22, 0.3, 0.04);
            }
        }
        var offense = OffensiveSnapshot.load(context.data().getCompound("Offense"));
        var source = DragonPowerSpell.damage(context.level(), ModDamageTypes.MAGIC, caster, centre, offense);
        for (var entity : SpellArea.inSphere(context.level(), centre, DragonPowerSpell.FIELD_RADIUS,
                candidate -> candidate instanceof LivingEntity target && target != caster && target.isAlive()
                        && !target.isSpectator() && !target.isInvulnerable() && target.isAttackable()
                        && !(target instanceof ArmorStand)
                        && !(target instanceof Player player && player.isCreative())
                        && !SpellRelations.isAlly(context.origin(), caster, target)
                        && SpellRelations.canDamage(context.origin(), caster, target))) {
            if (!caster.isAlive() || !DragonPowerSpell.ownsField(context.origin().caster(), context.id())) return;
            DragonPowerSpell.pulse((LivingEntity) entity, source, 1);
        }
    }

    @Override public void onPause(DomainContext context) { cancel(context); }

    @Override public void onResume(DomainContext context) { cancel(context); }

    @Override public void onEnd(DomainContext context) {
        DragonPowerSpell.forgetField(context.origin().caster(), context.id());
    }

    private static void cancel(DomainContext context) { SpellDomains.cancel(context.level(), context.id()); }
}
