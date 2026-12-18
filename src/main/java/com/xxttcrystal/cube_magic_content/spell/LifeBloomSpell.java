package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellIndicator;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellInterruptRules;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellPhase;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellProperties;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRarity;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetRule;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetingSpec;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/**
 * A short, interruptible chant summons a flower on solid ground; its pulses linearly lose a fraction of their initial
 * output. While chanting, the 6-block effect sphere and the 16-block reach ring are shown.
 */
public final class LifeBloomSpell extends Spell {
    public static final int LIFE_TICKS = 160;
    public static final double RANGE = 16;
    public static final float RADIUS = 6;
    public static final SpellFormula INTERVAL_SECONDS = SpellFormula.constant(0.8).minus(SpellFormula.level().times(0.1));
    public static final SpellFormula DECAY_PERCENT = INTERVAL_SECONDS.div(8).times(100);
    public static final SpellFormula DAMAGE = ContentSpellScaling.output("wood", 12, 0.25)
            .plus(ContentSpellScaling.LEVEL_BONUS.times(7));
    public static final SpellFormula HEAL = ContentSpellScaling.output("wood", 3.75, 0.25)
            .plus(ContentSpellScaling.LEVEL_BONUS.times(1.875));
    /** Cupped hands hold a seed while chanting, then rise and open like petals. */
    public static final ResourceLocation CHANT_ANIMATION =
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "life_bloom_chant");
    public static final ResourceLocation CAST_ANIMATION =
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "life_bloom_cast");
    private static final TargetRule RULE = TargetRule.of(TargetingSpec.ground(RANGE),
            SpellIndicator.sphere(SpellIndicator.Anchor.TARGET, RADIUS, 0xB080DE83),
            SpellIndicator.ring(SpellIndicator.Anchor.CASTER, (float) RANGE, 0xC0C8F0A8));

    public LifeBloomSpell() {
        super(SpellProperties.builder(CastMode.CHANT_RELEASE).chantTicks(4)
                .manaCost(24).manaCostPerLevel(9).charges(3, 60).cooldown(300)
                .primaryElement(ElementTypes.WOOD.getKey()).rarity(SpellRarity.B).level(1, 5)
                .interrupt(SpellInterruptRules.DEFAULT.withDamage(true)).cues(LifeBloomSounds.CUES)
                .animation(SpellPhase.CHANT_START, CHANT_ANIMATION).animation(SpellPhase.RESOLVE, CAST_ANIMATION).build());
    }

    @Override
    public TargetRule targetRule() { return RULE; }

    @Override
    public List<SpellFormula> descriptionValues() { return List.of(INTERVAL_SECONDS, DAMAGE, HEAL, DECAY_PERCENT); }

    public static int intervalTicks(int level) { return 16 - 2 * Math.clamp(level, 1, 5); }

    /** First pulse is 100%; every later pulse subtracts the same fraction of the original output. */
    public static double efficiency(int level, int pulseIndex) {
        return Math.max(0, 1 - Math.max(0, pulseIndex) * intervalTicks(level) / (double) LIFE_TICKS);
    }

    @Override
    public void onResolve(SpellCastContext context) {
        var flower = ContentEntities.BLOOM_FLOWER.get().create(context.level());
        if (flower == null) throw new IllegalStateException("Could not create life bloom flower");
        var point = context.target().position(context.level()).orElseThrow();
        flower.moveTo(point.x, point.y, point.z, context.caster().getYRot(), 0);
        flower.activate(context);
        if (context.level().addFreshEntity(flower)) LifeBloomSounds.created(context.level(), flower.position());
    }
}
