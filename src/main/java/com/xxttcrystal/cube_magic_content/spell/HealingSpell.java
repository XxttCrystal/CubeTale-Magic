package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwave;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwaves;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellInterruptRules;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellProperties;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRarity;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetRule;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;

/** A self heal with one red pulse; damage and movement do not interrupt the chant. */
public final class HealingSpell extends Spell {
    public static final SpellFormula HEAL = ContentSpellScaling.output("wood", 5, 0.5)
            .plus(ContentSpellScaling.LEVEL_BONUS);
    public static final Shockwave WAVE = Shockwave.builder()
            .outward(0.3f, 2).duration(12).easing(Shockwave.Easing.EASE_OUT).width(0.3f)
            .color(0xD32A2A).alpha(0.9f, 0).fade(Shockwave.Easing.EASE_IN).pixel(8).build();

    public HealingSpell() {
        super(SpellProperties.builder(CastMode.CHANT_RELEASE).chantTicks(16)
                .manaCost(35).manaCostPerLevel(13.5).cooldown(600)
                .primaryElement(ElementTypes.WOOD.getKey()).rarity(SpellRarity.D).level(1, 4)
                .interrupt(SpellInterruptRules.DEFAULT).build());
    }

    @Override
    public TargetRule targetRule() { return TargetRule.SELF; }

    @Override
    public List<SpellFormula> descriptionValues() { return List.of(HEAL); }

    @Override
    public void onResolve(SpellCastContext context) {
        var caster = context.caster();
        double amount = HEAL.evaluate(SpellFormula.Env.of(context));
        // Keep NeoForge's heal event, healing efficiency, critical health and overhealing settlement.
        caster.heal(Double.isFinite(amount) ? (float) Math.clamp(amount, 0, Float.MAX_VALUE) : 0);
        Shockwaves.spawn(context.level(), caster.position(), WAVE);
        context.level().sendParticles(ParticleTypes.HEART, caster.getX(), caster.getY() + caster.getBbHeight() * 0.65,
                caster.getZ(), 10, caster.getBbWidth() * 0.6, caster.getBbHeight() * 0.3,
                caster.getBbWidth() * 0.6, 0.02);
    }
}
