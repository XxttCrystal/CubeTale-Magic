package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.ContentDomains;
import com.xxttcrystal.cube_magic_content.registry.ContentSounds;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellIndicator;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellInterruptRules;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellPhase;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellProperties;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRarity;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellSound;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellVolume;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetRule;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetingSpec;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.DomainVisual;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.SpellDomains;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

/** A grounded wind field; the independent domain owns its lifetime after the chant finishes. */
public final class DomainSuppressionSpell extends Spell {
    public static final int DURATION = 160;
    public static final double RANGE = 12;
    public static final int COLOR = 0xB0B9E7D8;
    public static final SpellVolume VOLUME = SpellVolume.box(5, 5, 16);
    public static final SpellFormula SLOW_PERCENT = SpellFormula.constant(50);
    public static final SpellFormula END_DAMAGE = ContentSpellScaling.output("wind", 20, 0.5)
            .plus(ContentSpellScaling.LEVEL_BONUS.times(8));
    public static final ResourceLocation WIND_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "textures/effect/wind_arc.png");
    /** Both arms raised overhead stir the wind; on release both palms press down onto the field. */
    public static final ResourceLocation CHANT_ANIMATION =
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "domain_suppression_chant");
    public static final ResourceLocation CAST_ANIMATION =
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "domain_suppression_cast");
    private static final TargetRule RULE = TargetRule.of(TargetingSpec.fallingGround(RANGE),
            SpellIndicator.volume(SpellIndicator.Anchor.TARGET, VOLUME, COLOR),
            SpellIndicator.ring(SpellIndicator.Anchor.CASTER, (float) RANGE, 0xC0B9E7D8));

    public DomainSuppressionSpell() {
        super(SpellProperties.builder(CastMode.CHANT_RELEASE).chantTicks(60)
                .manaCost(48).manaCostPerLevel(21.6).cooldown(360)
                .primaryElement(ElementTypes.WIND.getKey()).rarity(SpellRarity.A).level(1, 3)
                .interrupt(SpellInterruptRules.DEFAULT.withDamage(true))
                .sound(SpellPhase.CHANT_START, SpellSound.of(ContentSounds.DOMAIN_SUPPRESSION_CHANT.getId()).pitchVariance(0.04f))
                .animation(SpellPhase.CHANT_START, CHANT_ANIMATION).animation(SpellPhase.RESOLVE, CAST_ANIMATION)
                .build());
    }

    @Override public TargetRule targetRule() { return RULE; }

    @Override public List<SpellFormula> descriptionValues() { return List.of(SLOW_PERCENT, END_DAMAGE); }

    @Override
    public void onResolve(SpellCastContext context) {
        var anchor = context.target().position(context.level()).orElseThrow();
        CompoundTag data = new CompoundTag();
        data.putInt("SpellLevel", Math.clamp(context.spellLevel(), 1, 3));
        data.putDouble("EndDamage", END_DAMAGE.evaluate(SpellFormula.Env.of(context)));
        data.put("Offense", OffensiveSnapshot.capture(context.caster()).save());
        SpellDomains.spawn(context.level(), ContentDomains.DOMAIN_SUPPRESSION, anchor, VOLUME, DURATION,
                SpellRelations.DamageOrigin.capture(context.caster()), data,
                new DomainVisual(WIND_TEXTURE, COLOR, context.level().random.nextInt(), true)
                        .withAmbience(ContentSounds.DOMAIN_SUPPRESSION_INSIDE.getId(), ContentSounds.DOMAIN_SUPPRESSION_OUTSIDE.getId()));
    }
}
