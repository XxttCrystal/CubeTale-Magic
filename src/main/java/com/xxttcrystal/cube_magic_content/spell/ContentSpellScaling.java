package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;

final class ContentSpellScaling {
    static final SpellFormula LEVEL_BONUS = SpellFormula.level().sqrt().minus(1);

    private ContentSpellScaling() {}

    static SpellFormula strength(String... elements) {
        SpellFormula sum = SpellFormula.attribute("spell_power");
        for (String element : elements) sum = sum.plus(SpellFormula.attribute(element + "_power"));
        return (elements.length == 0 ? sum : sum.minus(elements.length)).sqrt();
    }

    static SpellFormula output(String element, double baseline, double coefficient) {
        return SpellFormula.constant(baseline).times(SpellFormula.constant(1)
                .plus(SpellFormula.constant(coefficient).times(strength(element).minus(1))));
    }
}
