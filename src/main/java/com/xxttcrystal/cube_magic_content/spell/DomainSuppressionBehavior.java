package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellDamage;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.DomainContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.SpellDomainBehavior;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.List;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.LivingEntity;

/** The shared runtime merges Wind Pressure contributions before applying their strongest tier. */
public final class DomainSuppressionBehavior extends SpellDomainBehavior {
    @Override
    public void onTick(DomainContext context) {
        int amplifier = Math.clamp(context.data().getInt("SpellLevel"), 1, 3) - 1;
        for (var target : enemies(context))
            context.maintainEffect(target, ContentEffects.WIND_PRESSURE, amplifier);
    }

    @Override
    public void onEnd(DomainContext context) {
        // Cancellation and failed callbacks also end areas; only natural expiry deals the final hit.
        if (context.remaining() > 0) return;
        var data = context.data();
        var caster = context.caster();
        // Older saved areas predate the final hit and have no captured output.
        double damage = data.contains("EndDamage", Tag.TAG_ANY_NUMERIC) ? data.getDouble("EndDamage")
                : DomainSuppressionSpell.END_DAMAGE.evaluate(SpellFormula.Env.of(caster,
                        ContentSpells.DOMAIN_SUPPRESSION.get(), Math.clamp(data.getInt("SpellLevel"), 1, 3)));
        if (!Double.isFinite(damage) || damage <= 0) return;
        var offense = data.contains("Offense", Tag.TAG_COMPOUND)
                ? OffensiveSnapshot.load(data.getCompound("Offense")) : OffensiveSnapshot.capture(caster);
        var source = DamageHelper.source(context.level(), ModDamageTypes.WIND, null, null,
                caster, context.anchor(), offense);
        float amount = (float) Math.min(damage, Float.MAX_VALUE);
        for (var target : enemies(context)) SpellDamage.hurt(target, source, amount);
    }

    private static List<LivingEntity> enemies(DomainContext context) {
        var caster = context.caster();
        var origin = context.origin();
        return context.targets(entity -> entity.isAlive() && !entity.isSpectator()
                && !SpellRelations.isAlly(origin, caster, entity)
                && SpellRelations.canDamage(origin, caster, entity));
    }
}
