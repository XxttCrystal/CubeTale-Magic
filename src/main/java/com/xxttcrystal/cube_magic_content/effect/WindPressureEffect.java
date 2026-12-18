package com.xxttcrystal.cube_magic_content.effect;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.spell.DomainSuppressionSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** Native attribute modifiers; every effect tier slows by 50% and adds 25% gravity. */
public final class WindPressureEffect extends MobEffect {
    public WindPressureEffect() {
        super(MobEffectCategory.HARMFUL, 0xB9E7D8);
        addAttributeModifier(Attributes.MOVEMENT_SPEED, id("wind_pressure_speed"),
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, WindPressureEffect::speedModifier);
        addAttributeModifier(Attributes.GRAVITY, id("wind_pressure_gravity"),
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, amplifier -> 0.25);
    }

    /** Uses the same expression shown in the spell description; amplifier zero is spell level one. */
    public static double speedModifier(int amplifier) {
        var env = new SpellFormula.Env() {
            @Override public int level() { return amplifier + 1; }
            @Override public double attribute(Holder<Attribute> attribute) { return attribute.value().getDefaultValue(); }
        };
        return -DomainSuppressionSpell.SLOW_PERCENT.evaluate(env) / 100;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, path);
    }
}
