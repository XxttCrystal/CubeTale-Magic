package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.ContentDomains;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.*;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

public final class EarthRiftSpell extends Spell {
    public static final SpellFormula LENGTH = SpellFormula.level().minus(1).times(1.5).plus(9);
    public static final SpellFormula SECONDS = SpellFormula.level().minus(1).times(1.5).plus(5);
    public static final SpellFormula SLOW_SECONDS = SpellFormula.level().plus(1);
    public static final SpellFormula DAMAGE = ContentSpellScaling.output("earth", 3, 0.25).plus(ContentSpellScaling.LEVEL_BONUS.times(0.5));
    public static final double WIDTH = 1.5;
    private static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, name); }

    public EarthRiftSpell() {
        super(SpellProperties.builder(CastMode.CHANT_RELEASE).chantTicks(20).manaCost(20).manaCostPerLevel(20).cooldown(320)
                .primaryElement(ElementTypes.EARTH.getKey()).rarity(SpellRarity.B).level(1, 3)
                .interrupt(SpellInterruptRules.DEFAULT.withDamage(true))
                .animation(SpellPhase.CHANT_START, id("earth_rift_windup")).animation(SpellPhase.RESOLVE, id("earth_rift_stomp"))
                .sound(SpellPhase.RESOLVE, SpellSound.of(SoundEvents.STONE_BREAK).pitch(0.65f)).build());
    }

    @Override public TargetRule targetRule() { return TargetRule.SELF; }
    @Override public boolean requiresGroundedCaster() { return true; }
    @Override public List<SpellFormula> descriptionValues() { return List.of(LENGTH, SECONDS, SLOW_SECONDS, DAMAGE); }
    @Override public CastResult checkPreCast(SpellCastContext context) {
        return canContinue(context) ? CastResult.success() : CastResult.fail(CastFailure.NO_GROUND);
    }
    @Override public boolean canContinue(SpellCastContext context) {
        return GroundFracture.grounded(context.caster()) && GroundFracture.trace(context.caster(), context.aimDirection(), 0.5, WIDTH) != null;
    }
    @Override public void onResolve(SpellCastContext context) {
        var env = SpellFormula.Env.of(context);
        var fracture = GroundFracture.trace(context.caster(), context.aimDirection(), LENGTH.evaluate(env), WIDTH);
        if (fracture == null) return;
        var bounds = fracture.bounds();
        Vec3 anchor = new Vec3(bounds.getCenter().x, bounds.minY, bounds.getCenter().z);
        var volume = SpellVolume.box(bounds.getXsize(), bounds.getZsize(), bounds.getYsize());
        var data = new CompoundTag();
        data.putInt("SlowTicks", (int)(20 * SLOW_SECONDS.evaluate(env)));
        data.putFloat("HalfDamage", (float)(DAMAGE.evaluate(env) / 2));
        data.put("Offense", OffensiveSnapshot.capture(context.caster()).save());
        var visual = new DomainVisual(id("earth_rift"), 0xff877254, context.level().random.nextInt(), false, null, null, fracture);
        SpellDomains.spawn(context.level(), ContentDomains.EARTH_RIFT, anchor, volume, (int)(20 * SECONDS.evaluate(env)),
                SpellRelations.DamageOrigin.capture(context.caster()), data, visual);
    }
}
