package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_tale_magic_lib.api.animation.PlayerAnimations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellInterruptRules;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellPhase;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellProperties;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRarity;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellSound;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetRule;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetingSpec;
import com.xxttcrystal.cube_tale_magic_lib.registry.DamageBranches;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.List;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

public final class MagicMissileSpell extends Spell {
    /** Blocks per tick (about 20 blocks per second). */
    public static final double SPEED = 1.0;
    public static final double RANGE = 32;
    public static final SpellFormula DAMAGE = SpellFormula.constant(8).times(SpellFormula.constant(1)
            .plus(ContentSpellScaling.strength().times(0.5))).plus(ContentSpellScaling.LEVEL_BONUS.times(0.25));
    private static final TargetRule RULE = TargetRule.of(TargetingSpec.position(RANGE));

    public MagicMissileSpell() {
        super(SpellProperties.builder(CastMode.INSTANT).manaCost(2).manaCostPerLevel(0).cooldown(40).interrupt(SpellInterruptRules.NONE)
                .rarity(SpellRarity.E).level(1, 64)
                .sound(SpellPhase.RESOLVE, SpellSound.of(SoundEvents.ENCHANTMENT_TABLE_USE).pitchVariance(0.1f))
                .animation(SpellPhase.RESOLVE, PlayerAnimations.CAST_FORWARD).build());
    }

    @Override
    public TargetRule targetRule() { return RULE; }

    @Override
    public List<SpellFormula> descriptionValues() { return List.of(DAMAGE); }

    @Override
    public void onResolve(SpellCastContext context) {
        var caster = context.caster();
        Vec3 look = context.aimDirection();
        Vec3 from = Launch.inFront(caster);
        var missile = ContentEntities.MAGIC_MISSILE.get().create(context.level());
        if (missile == null) return;
        missile.launch(caster, from, from.add(look), SPEED);
        missile.payload((float) DAMAGE.evaluate(SpellFormula.Env.of(context)), ModDamageTypes.MAGIC,
                DamageBranches.ELEMENT.getKey()).maxDistance(RANGE);
        context.level().addFreshEntity(missile);
    }
}
