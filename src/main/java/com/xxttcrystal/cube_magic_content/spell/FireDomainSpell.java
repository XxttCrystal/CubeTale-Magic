package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.registry.ContentDomains;
import com.xxttcrystal.cube_magic_content.registry.ContentSounds;
import com.xxttcrystal.cube_magic_content.registry.FireDomainResourceIds;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.animation.PlayerAnimations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellForm;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellIndicator;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellInterruptRules;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellPhase;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellProperties;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRarity;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellTarget;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellVolume;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetRule;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetSelector;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetingSpec;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.DomainState;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.DomainVisual;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.SpellDomains;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;

/** The two authored forms of the persistent Fire Domain spell. */
public final class FireDomainSpell extends Spell {
    public static final int CHANT_TICKS = 30;
    public static final int COOLDOWN_TICKS = 500;
    public static final int MAX_LEVEL = 10;
    public static final SpellVolume VOLUME = SpellVolume.cylinder(FireDomainResourceIds.RADIUS, 3.0);
    public static final SpellFormula FORM_ONE_DAMAGE = ContentSpellScaling.output("fire", 2, 0.25)
            .plus(ContentSpellScaling.LEVEL_BONUS.times(2));
    public static final SpellFormula FORM_TWO_FIRE_DAMAGE = FORM_ONE_DAMAGE;
    public static final SpellFormula FORM_TWO_TRUE_DAMAGE = SpellFormula.constant(2);

    private static final TargetingSpec TARGETING = new TargetingSpec(SpellTarget.Kind.ENTITY, 16,
            true, false, true, 2, 0.6, TargetingSpec.LIVING_OTHERS);
    private static final TargetRule FORM_ONE_RULE = TargetRule.of(TARGETING,
            SpellIndicator.volume(SpellIndicator.Anchor.TARGET, VOLUME, 0xA0F04424),
            SpellIndicator.ring(SpellIndicator.Anchor.CASTER, 16, 0xC0F06A32))
            .withSelector(context -> {
                SpellTarget locked = TargetSelector.acquire(context.caster(), TARGETING);
                return locked instanceof SpellTarget.EntityTarget
                        ? locked
                        : new SpellTarget.PositionTarget(context.aimPoint(16));
            });
    private static final TargetRule FORM_TWO_RULE = TargetRule.of(TargetingSpec.SELF,
            SpellIndicator.volume(SpellIndicator.Anchor.CASTER, VOLUME, 0xA0F04424),
            SpellIndicator.ring(SpellIndicator.Anchor.CASTER, (float) FireDomainResourceIds.RADIUS, 0xC0F06A32));

    public FireDomainSpell() {
        super(SpellProperties.builder(CastMode.CHANT_RELEASE).chantTicks(CHANT_TICKS)
                // The pipeline's level formula is base + per-level * (level - 1): level 1 costs 40.
                .manaCost(40).manaCostPerLevel(18).cooldown(COOLDOWN_TICKS)
                .primaryElement(ElementTypes.FIRE.getKey()).rarity(SpellRarity.A).level(1, MAX_LEVEL)
                .interrupt(SpellInterruptRules.DEFAULT.withDamage(true))
                .animation(SpellPhase.CHANT_START, DomainSuppressionSpell.CHANT_ANIMATION)
                .animation(SpellPhase.RESOLVE, PlayerAnimations.CAST_FORWARD)
                .sound(SpellPhase.CHANT_START, com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellSound.of(
                        FireDomainResourceIds.SOUND_CHANT))
                .build());
    }

    @Override
    public List<SpellForm> forms() {
        return List.of(
                new SpellForm(FireDomainResourceIds.FORM_ONE, FireDomainResourceIds.LANG_FORM_ONE,
                        FireDomainResourceIds.DURATION_TICKS, false),
                new SpellForm(FireDomainResourceIds.FORM_TWO, FireDomainResourceIds.LANG_FORM_TWO,
                        FireDomainResourceIds.DURATION_TICKS, false));
    }

    @Override public TargetRule targetRule() { return FORM_ONE_RULE; }

    @Override public TargetRule targetRule(int formIndex) { return formIndex == 1 ? FORM_TWO_RULE : FORM_ONE_RULE; }

    @Override
    public SpellTarget previewTarget(LivingEntity caster, int spellLevel, int chainSegment, int formIndex) {
        if (formIndex == 1) return SpellTarget.SELF;
        SpellTarget locked = TargetSelector.acquire(caster, TARGETING);
        return locked instanceof SpellTarget.EntityTarget ? locked : new SpellTarget.PositionTarget(
                TargetSelector.aimPoint(caster, 16, TARGETING.filter()));
    }

    @Override
    public List<SpellFormula> descriptionValues() {
        return List.of(FORM_ONE_DAMAGE, FORM_TWO_FIRE_DAMAGE, FORM_TWO_TRUE_DAMAGE);
    }

    @Override
    public void onResolve(SpellCastContext context) {
        int form = context.formIndex();
        LivingEntity caster = context.caster();
        // Entity locks remain live throughout the chant; the resulting area stays at this release position.
        // A cylinder's anchor is its bottom centre, so entity locks use feet rather than bounding-box centres.
        var target = context.targetEntity();
        var anchor = form == 1 ? caster.position() : target != null ? target.position()
                : context.target().position(context.level()).orElseGet(() -> context.aimPoint(16));
        CompoundTag data = new CompoundTag();
        data.putInt(FireDomainBehavior.LEVEL_KEY, Math.clamp(context.spellLevel(), 1, MAX_LEVEL));
        data.putInt(FireDomainBehavior.FORM_KEY, form);
        data.put("Offense", OffensiveSnapshot.capture(caster).save());
        DomainState state = new DomainState(form, FireDomainResourceIds.RADIUS,
                FireDomainResourceIds.DURATION_TICKS, null, new SpellTarget.PositionTarget(anchor));
        SpellDomains.spawn(context.level(), ContentDomains.FIRE_DOMAIN, anchor, VOLUME,
                FireDomainResourceIds.DURATION_TICKS, SpellRelations.DamageOrigin.capture(caster), data,
                new DomainVisual(FireDomainResourceIds.DOMAIN_TEXTURE, 0xC0E7471D,
                        context.level().random.nextInt(), true), state);
        context.level().playSound(null, anchor.x, anchor.y, anchor.z,
                form == 0 ? ContentSounds.FIRE_DOMAIN_FORM_ONE.get() : ContentSounds.FIRE_DOMAIN_FORM_TWO.get(),
                SoundSource.PLAYERS, 1, 1);
    }
}
