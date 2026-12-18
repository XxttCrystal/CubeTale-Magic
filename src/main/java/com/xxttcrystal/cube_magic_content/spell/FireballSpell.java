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
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetSelector;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetingSpec;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.projectile.ProjectileVolley;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.List;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

public final class FireballSpell extends Spell {
    /** Blocks per tick (about 30 blocks per second). */
    public static final double SPEED = 1.5;
    public static final double AIM_RANGE = 16;
    public static final double FLIGHT_RANGE = 32;
    public static final int MAX_VOLLEY_TICKS = 10;
    public static final SpellFormula COUNT = SpellFormula.constant(4);
    public static final SpellFormula TOTAL_DAMAGE = SpellFormula.constant(20).times(SpellFormula.constant(1)
            .plus(ContentSpellScaling.strength("fire").times(0.6))).plus(ContentSpellScaling.LEVEL_BONUS);
    public static final SpellFormula DAMAGE = TOTAL_DAMAGE.div(COUNT);
    public static final SpellFormula IGNITE_SECONDS = SpellFormula.level().times(2);
    private static final TargetRule RULE = TargetRule.of(TargetingSpec.position(AIM_RANGE))
            .withSelector(TargetSelector.aimSelector(AIM_RANGE));

    public FireballSpell() {
        super(SpellProperties.builder(CastMode.CHANT_RELEASE).chantTicks(4).manaCost(2).manaCostPerLevel(2.7).cooldown(40)
                .primaryElement(ElementTypes.FIRE.getKey()).interrupt(SpellInterruptRules.NONE)
                .rarity(SpellRarity.E).level(1, 16)
                .sound(SpellPhase.CHANT_START, SpellSound.of(SoundEvents.BLAZE_AMBIENT))
                .sound(SpellPhase.RESOLVE, SpellSound.of(SoundEvents.BLAZE_SHOOT).pitchVariance(0.1f))
                .animation(SpellPhase.RESOLVE, PlayerAnimations.CAST_FORWARD).build());
    }

    @Override
    public TargetRule targetRule() { return RULE; }

    @Override
    public List<SpellFormula> descriptionValues() { return List.of(COUNT, DAMAGE, TOTAL_DAMAGE, IGNITE_SECONDS); }

    @Override
    public void onResolve(SpellCastContext context) {
        var caster = context.caster();
        var env = SpellFormula.Env.of(context);
        int count = Math.max(1, (int) Math.round(COUNT.evaluate(env)));
        float damage = (float) DAMAGE.evaluate(env);
        float ignite = (float) IGNITE_SECONDS.evaluate(env);
        // Player view is sampled on release; an AI request can instead retain its starting aim point.
        Vec3 end = context.aimPoint(AIM_RANGE);
        var level = context.level();
        double phase = caster.getRandom().nextDouble() * Math.PI * 2;
        ProjectileVolley.fire(caster, count, MAX_VOLLEY_TICKS, i -> {
            Vec3 from = i == 0 ? Launch.inFront(caster) : Launch.scatteredBehind(caster, i - 1, count - 1, phase);
            var fireball = ContentEntities.FIREBALL.get().create(level);
            if (fireball == null) return null;
            fireball.launch(caster, from, end, SPEED);
            fireball.payload(damage, ModDamageTypes.FIRE, null).ignite(ignite).maxDistance(FLIGHT_RANGE);
            return fireball;
        });
    }
}
