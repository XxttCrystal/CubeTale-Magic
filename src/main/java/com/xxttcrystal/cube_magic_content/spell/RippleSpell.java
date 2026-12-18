package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.entity.WaterRipple;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellIndicator;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellInterruptRules;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellPhase;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellProperties;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRarity;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellSound;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetRule;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import java.util.List;
import net.minecraft.sounds.SoundEvents;

/** A short opening chant followed by a fixed-duration stream of expanding, reflecting water ripples. */
public final class RippleSpell extends Spell {
    public static final int WARMUP_TICKS = 4;
    public static final int CHANNEL_TICKS = 160;
    public static final int EMIT_INTERVAL = 15;
    /** Includes the immediate first emission and excludes the channel's end tick. */
    public static final int EMISSION_COUNT = (CHANNEL_TICKS - 1) / EMIT_INTERVAL + 1;
    public static final double SPEED = 0.3;
    public static final float RANGE = 24;
    /** Complete opening angle, in degrees. */
    public static final float ANGLE = 35;
    public static final int WET_TICKS = 180;
    public static final SpellFormula PHYSICAL_DAMAGE = ContentSpellScaling.output("water", 9, 0.25)
            .plus(ContentSpellScaling.LEVEL_BONUS);
    public static final SpellFormula WATER_DAMAGE = ContentSpellScaling.output("water", 1.5, 0.25)
            .plus(ContentSpellScaling.LEVEL_BONUS);
    private static final TargetRule RULE = TargetRule.SELF.withIndicators(
            SpellIndicator.cone(RANGE, ANGLE, 0xA04FBFE7));

    public RippleSpell() {
        super(SpellProperties.builder(CastMode.CONTINUOUS)
                .warmupTicks(WARMUP_TICKS).chantTicks(CHANNEL_TICKS).resolveInterval(EMIT_INTERVAL)
                .manaCost(30.0 / EMISSION_COUNT).manaCostPerLevel(5.4 / EMISSION_COUNT).cooldown(300)
                .primaryElement(ElementTypes.WATER.getKey()).rarity(SpellRarity.D).level(1, 10)
                .interrupt(SpellInterruptRules.DEFAULT.withDamage(true)).channelInterrupt(SpellInterruptRules.NONE)
                .sound(SpellPhase.CHANT_START, SpellSound.of(SoundEvents.BUCKET_FILL).volume(0.4f).pitch(0.85f))
                .sound(SpellPhase.RESOLVE, SpellSound.of(SoundEvents.PLAYER_SPLASH).volume(0.35f).pitchVariance(0.1f))
                .build());
    }

    @Override public TargetRule targetRule() { return RULE; }

    @Override public List<SpellFormula> descriptionValues() { return List.of(PHYSICAL_DAMAGE, WATER_DAMAGE); }

    @Override
    public void onResolve(SpellCastContext context) {
        WaterRipple.launch(context);
    }
}
