package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.network.GaleLightningPayload;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_tale_magic_lib.api.animation.PlayerAnimations;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellArea;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellDamage;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellIndicator;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellInterruptRules;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellMovement;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellProperties;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRarity;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellTarget;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetRule;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetingSpec;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** 疾风掣电: a self speed boost followed by an optional, body-safe lightning dash within fifteen seconds. */
public final class GaleLightningSpell extends Spell {
    public static final int SEGMENTS = 2;
    public static final int WINDOW = 15 * 20;
    public static final int COOLDOWN = 12 * 20;
    public static final int INDICATOR_COLOR = 0xB0C5EDFF;
    /** Both segments resolve the same spell, so each picks its animation in {@link #onResolve}. */
    public static final ResourceLocation WIND_ANIMATION =
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "gale_lightning_wind");
    public static final ResourceLocation DASH_ANIMATION =
            ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "gale_lightning_dash");
    private static final TargetRule RULE = TargetRule.SELF.withIndicators(
            SpellIndicator.path(INDICATOR_COLOR),
            SpellIndicator.ring(SpellIndicator.Anchor.TARGET, 0.45f, INDICATOR_COLOR));

    public GaleLightningSpell() {
        super(SpellProperties.builder(CastMode.INSTANT).manaCost(20).manaCostPerLevel(4.5).cooldown(COOLDOWN)
                .primaryElement(ElementTypes.LIGHTNING.getKey()).interrupt(SpellInterruptRules.NONE)
                .rarity(SpellRarity.A).level(1, 10).build());
    }

    @Override
    public TargetRule targetRule() { return RULE; }

    @Override
    public double manaCost(int spellLevel, int chainSegment) {
        return properties().manaCost(spellLevel) * (chainSegment > 0 ? 0.2 : 0.8);
    }

    @Override
    public List<SpellFormula> descriptionValues() {
        return List.of(GaleLightningFormulas.WIND_DURATION, GaleLightningFormulas.DASH_DISTANCE,
                GaleLightningFormulas.DAMAGE);
    }

    @Override
    public SpellTarget previewTarget(LivingEntity caster, int spellLevel, int chainSegment) {
        if (chainSegment == 0) return SpellTarget.NONE;
        double distance = GaleLightningFormulas.DASH_DISTANCE.evaluate(SpellFormula.Env.of(caster, this, spellLevel));
        return new SpellTarget.PositionTarget(SpellMovement.traceToSurface(caster, caster.getViewVector(1), distance).end());
    }

    @Override
    public void onResolve(SpellCastContext context) {
        if (context.chain() == null || context.chain().segment() == 0) accelerate(context);
        else dash(context);
    }

    private static void accelerate(SpellCastContext context) {
        var caster = context.caster();
        PlayerAnimations.play(caster, WIND_ANIMATION);
        // Recasting through an unrestricted source must restart the ramp, rather than preserve a previous boost.
        caster.removeEffect(ContentEffects.GALE_ACCELERATION);
        double seconds = GaleLightningFormulas.WIND_DURATION.evaluate(SpellFormula.Env.of(context));
        int ticks = (int) Math.min(Integer.MAX_VALUE, Math.ceil(Math.max(0, seconds) * 20));
        if (ticks > 0) caster.addEffect(new MobEffectInstance(ContentEffects.GALE_ACCELERATION, ticks, 0), caster);
    }

    private static void dash(SpellCastContext context) {
        var caster = context.caster();
        caster.removeEffect(ContentEffects.GALE_ACCELERATION);
        caster.stopRiding();
        PlayerAnimations.play(caster, DASH_ANIMATION);
        var env = SpellFormula.Env.of(context);
        var path = SpellMovement.traceToSurface(caster, context.aimDirection(), GaleLightningFormulas.DASH_DISTANCE.evaluate(env));

        // Select while the body is still at the departure point. SpellArea then translates the original box exactly once.
        var victims = SpellArea.inSweep(caster, path.start(), path.end(), 0,
                TargetingSpec.LIVING_OTHERS.and(SpellRelations::canDamage));
        var source = DamageHelper.source(context.level(), ModDamageTypes.LIGHTNING, null, caster, caster, path.start());
        float damage = (float) GaleLightningFormulas.DAMAGE.evaluate(env);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster,
                new GaleLightningPayload(caster.getId(), path.start(), path.end(), caster.getRandom().nextInt()));

        // The ServerPlayer override sends an acknowledged position packet; setPos alone would cause client rollback.
        Vec3 destination = path.end();
        caster.teleportTo(destination.x, destination.y, destination.z);
        caster.fallDistance = 0;
        for (var victim : victims) SpellDamage.hurt(victim, source, damage);
    }
}
