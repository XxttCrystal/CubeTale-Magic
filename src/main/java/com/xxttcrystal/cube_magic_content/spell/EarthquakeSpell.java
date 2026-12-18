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

public final class EarthquakeSpell extends Spell {
    public static final int RADIUS = 12, INTERVAL = 10, DURATION = 200;
    public static final float TRUE_DAMAGE = 0.25f;
    public static final SpellFormula PHYSICAL = ContentSpellScaling.output("earth", 0.5, 0.25);
    private static final TargetRule TARGET = TargetRule.of(TargetingSpec.ground(24),
            SpellIndicator.ring(SpellIndicator.Anchor.TARGET, RADIUS, 0xb0ce9a60));
    private static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, name); }

    public EarthquakeSpell() {
        super(SpellProperties.builder(CastMode.CHANT_RELEASE).chantTicks(40).manaCost(120).cooldown(720)
                .primaryElement(ElementTypes.EARTH.getKey()).rarity(SpellRarity.A).level(1, 1)
                .interrupt(SpellInterruptRules.DEFAULT.withDamage(true))
                .animation(SpellPhase.CHANT_START, id("earth_rift_windup")).animation(SpellPhase.RESOLVE, id("earth_rift_stomp"))
                .sound(SpellPhase.RESOLVE, SpellSound.of(SoundEvents.STONE_BREAK).pitch(0.55f)).build());
    }
    @Override public TargetRule targetRule() { return TARGET; }
    @Override public boolean requiresGroundedCaster() { return true; }
    @Override public List<SpellFormula> descriptionValues() { return List.of(PHYSICAL); }
    @Override public CastResult checkPreCast(SpellCastContext context) {
        return canContinue(context) ? CastResult.success() : CastResult.fail(CastFailure.NO_GROUND);
    }
    @Override public boolean canContinue(SpellCastContext context) {
        return GroundFracture.grounded(context.caster()) && context.target().position(context.level())
                .filter(point -> GroundRipple.canStart(context.level(), point)).isPresent();
    }
    @Override public void onResolve(SpellCastContext context) {
        var point = context.target().position(context.level()).orElseThrow();
        var surface = GroundRipple.trace(context.level(), point, RADIUS, INTERVAL);
        if (surface == null) return;
        var data = new CompoundTag();
        data.putFloat("Physical", (float)PHYSICAL.evaluate(SpellFormula.Env.of(context)));
        data.put("Offense", OffensiveSnapshot.capture(context.caster()).save());
        var visual = new DomainVisual(id("earthquake"), 0xffad8055, context.level().random.nextInt(), false).withRipple(surface);
        SpellDomains.spawn(context.level(), ContentDomains.EARTHQUAKE, new Vec3(point.x, surface.bottom(), point.z),
                SpellVolume.cylinder(RADIUS, surface.height()), DURATION, SpellRelations.DamageOrigin.capture(context.caster()), data, visual);
    }
}
