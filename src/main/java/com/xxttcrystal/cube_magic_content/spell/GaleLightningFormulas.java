package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;

/** Shared executable expressions for 疾风掣电's effects and its formula-aware descriptions. */
public final class GaleLightningFormulas {
    public static final SpellFormula WIND_DURATION = ContentSpellScaling.output("wind", 15, 0.25);
    public static final SpellFormula DASH_DISTANCE = SpellFormula.constant(9).plus(SpellFormula.level());
    public static final SpellFormula DAMAGE = ContentSpellScaling.output("lightning", 11, 0.5);

    private GaleLightningFormulas() {}
}
