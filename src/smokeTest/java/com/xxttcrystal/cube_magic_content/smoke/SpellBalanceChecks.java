package com.xxttcrystal.cube_magic_content.smoke;

import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_magic_content.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.item.SpellText;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;

final class SpellBalanceChecks {
    interface Check { void close(String label, double actual, double expected); }

    private record Sample(int level, double power, String element, double elemental) implements SpellFormula.Env {
        public double attribute(Holder<Attribute> attribute) {
            String path = attribute.unwrapKey().orElseThrow().location().getPath();
            if (path.equals("spell_power")) return power;
            if (path.equals(element + "_power")) return elemental;
            if (path.endsWith("_power")) return 1;
            return 7;
        }
    }

    private record Output(String name, SpellFormula formula, String element, int maxLevel,
                          double atZero, double perRoot, double perLevelRoot) {
        void verify(Check check) {
            for (int level : List.of(1, maxLevel)) {
                for (double[] powers : List.of(new double[]{0, 0}, new double[]{1, 1}, new double[]{10, 1},
                        new double[]{1, 10}, new double[]{100, 100}, new double[]{Integer.MAX_VALUE, Integer.MAX_VALUE})) {
                    var sample = new Sample(level, powers[0], element, powers[1]);
                    double root = Math.sqrt(Math.max(0, powers[0] + (element.isEmpty() ? 0 : powers[1] - 1)));
                    double expected = atZero + perRoot * root + perLevelRoot * (Math.sqrt(level) - 1);
                    check.close(name + " L" + level + " " + powers[0] + "/" + powers[1], formula.evaluate(sample), expected);
                }
                check.close(name + " ignores unrelated strength L" + level,
                        formula.evaluate(new Sample(level, 1, "dark", 100)), atZero + perRoot + perLevelRoot * (Math.sqrt(level) - 1));
            }
        }
    }

    private record Cost(Holder<Spell> spell, double base, double increment, int divisor) {
        void verify(Check check) {
            var properties = spell.value().properties();
            for (int level = properties.level(); level <= properties.maxLevel(); level++)
                check.close(spell.unwrapKey().orElseThrow().location() + " mana L" + level,
                        properties.manaCost(level) * divisor, base + increment * (level - 1));
        }
    }

    static void verify(Check check) {
        for (var cost : List.of(new Cost(ContentSpells.EARTH_RIFT, 20, 20, 1), new Cost(ContentSpells.MAGIC_MISSILE, 2, 0, 1), new Cost(ContentSpells.FIREBALL, 2, 2.7, 1),
                new Cost(ContentSpells.HEALING, 35, 13.5, 1), new Cost(ContentSpells.LIFE_BLOOM, 24, 9, 1),
                new Cost(ContentSpells.THUNDER_RUSH_FISTS, 13, 2.7, 1), new Cost(ContentSpells.ORBITING_SWORDS, 36, 10.8, 1),
                new Cost(ContentSpells.RIPPLE, 30, 5.4, 11), new Cost(ContentSpells.DOMAIN_SUPPRESSION, 48, 21.6, 1),
                new Cost(ContentSpells.GALE_LIGHTNING, 20, 4.5, 1), new Cost(ContentSpells.LIGHTNING_JUDGMENT, 100, 45, 1),
                new Cost(ContentSpells.FIRE_DOMAIN, 40, 18, 1))) cost.verify(check);
        for (var output : List.of(
                new Output("Earth rift pulse", EarthRiftSpell.DAMAGE, "earth", 3, 2.25, 0.75, 0.5),
                new Output("Missile", MagicMissileSpell.DAMAGE, "", 64, 8, 4, 0.25),
                new Output("Fire volley", FireballSpell.TOTAL_DAMAGE, "fire", 16, 20, 12, 1),
                new Output("Healing", HealingSpell.HEAL, "wood", 4, 2.5, 2.5, 1),
                new Output("Bloom damage", LifeBloomSpell.DAMAGE, "wood", 5, 9, 3, 7),
                new Output("Bloom heal", LifeBloomSpell.HEAL, "wood", 5, 2.8125, 0.9375, 1.875),
                new Output("Fist with 7 attack", ThunderRushFistsSpell.DAMAGE, "lightning", 9, 11.5, 1.5, 1),
                new Output("Sword", OrbitingSwordsSpell.DAMAGE, "metal", 9, 6, 2, 1),
                new Output("Physical ripple", RippleSpell.PHYSICAL_DAMAGE, "water", 10, 6.75, 2.25, 1),
                new Output("Water ripple", RippleSpell.WATER_DAMAGE, "water", 10, 1.125, 0.375, 1),
                new Output("Wind domain", DomainSuppressionSpell.END_DAMAGE, "wind", 3, 10, 10, 8),
                new Output("Gale duration", GaleLightningFormulas.WIND_DURATION, "wind", 10, 11.25, 3.75, 0),
                new Output("Gale lightning", GaleLightningFormulas.DAMAGE, "lightning", 10, 5.5, 5.5, 0),
                new Output("Judgment", LightningJudgmentSpell.DAMAGE, "lightning", 5, 9, 9, 6),
                new Output("Fire domain I", FireDomainSpell.FORM_ONE_DAMAGE, "fire", 10, 1.5, 0.5, 2),
                new Output("Fire domain II", FireDomainSpell.FORM_TWO_FIRE_DAMAGE, "fire", 10, 1.5, 0.5, 2))) output.verify(check);
        for (int level : List.of(1, 4, 16)) {
            var sample = new Sample(level, 1, "fire", 1);
            check.close("Fireball count L" + level, FireballSpell.COUNT.evaluate(sample), 4);
            check.close("Fireball four hits L" + level, FireballSpell.DAMAGE.evaluate(sample) * 4, 31 + Math.sqrt(level));
            double volley = 31 + Math.sqrt(level);
            String text = SpellText.description(ContentSpells.FIREBALL.get(), SpellText.Values.REGISTERED, null, level).orElseThrow().getString();
            check.close("Codex single and volley values L" + level,
                    text.contains(SpellFormula.format(volley / 4)) && text.contains(SpellFormula.format(volley)) ? 1 : 0, 1);
        }
        check.close("Root notation in codex", SpellText.description(ContentSpells.FIREBALL.get(), SpellText.Values.FORMULA, null)
                .orElseThrow().getString().contains("√(") ? 1 : 0, 1);
        check.close("Five punches", ContentSpells.THUNDER_RUSH_FISTS_CHAIN.get().maxSegments(), 5);
        var snapshot = new OffensiveSnapshot(null, Map.of("spell_power", 3.0, "fire_power", 2.0));
        var frozen = SpellFormula.Env.offensive(OffensiveSnapshot.load(snapshot.save()), 4);
        check.close("Persistent field captured fire strength", FireDomainSpell.FORM_ONE_DAMAGE.evaluate(frozen), 4.5);
        check.close("Persistent field fixed true damage", FireDomainSpell.FORM_TWO_TRUE_DAMAGE.evaluate(frozen), 2);
        check.close("Judgment execution", LightningJudgmentSpell.executionDamage(100, 25), 15);
        check.close("Bloom level five second wave", LifeBloomSpell.efficiency(5, 1), 0.9625);
        check.close("Ripple complete channel", ContentSpells.RIPPLE.get().properties().manaCost(10) * RippleSpell.EMISSION_COUNT, 78.6);
        check.close("Gale first stage", ContentSpells.GALE_LIGHTNING.get().manaCost(10, 0), 48.4);
        check.close("Gale second stage", ContentSpells.GALE_LIGHTNING.get().manaCost(10, 1), 12.1);
    }
}
