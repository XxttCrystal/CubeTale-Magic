package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.registry.ContentDomains;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellDamage;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellMovement;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations.DamageOrigin;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellTarget;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.DomainContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.DomainState;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.SpellDomainBehavior;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.SpellDomains;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.List;
import net.minecraft.nbt.Tag;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;

/** Server-side ticks for both Fire Domain forms. */
public final class FireDomainBehavior extends SpellDomainBehavior {
    public static final String LEVEL_KEY = "SpellLevel";
    public static final String FORM_KEY = "Form";
    private static final int FORM_ONE_INTERVAL = 5;
    private static final int FORM_TWO_INTERVAL = 2;

    public static void registerEvents() {
        NeoForge.EVENT_BUS.addListener(FireDomainBehavior::changeTarget);
    }

    @Override
    public DomainState normalizeLoadedState(Vec3 anchor, DomainState state) {
        if (state.form() != 1 || state.followingCaster() == null) return state;
        // Old saves retain the last center, not the original release point. Freeze at that saved center.
        return new DomainState(state.form(), state.radius(), state.remaining(), null,
                new SpellTarget.PositionTarget(anchor));
    }

    @Override
    public void onTick(DomainContext context) {
        int form = context.state().form();
        int level = Math.clamp(context.data().getInt(LEVEL_KEY), 1, FireDomainSpell.MAX_LEVEL);
        var caster = context.caster();
        var origin = context.origin();
        var offense = snapshot(context);
        var fire = DamageHelper.source(context.level(), ModDamageTypes.FIRE, null, null, caster,
                context.anchor(), offense);
        var env = SpellFormula.Env.offensive(offense, level);
        if (form == 0) {
            if (context.age() % FORM_ONE_INTERVAL != 0) return;
            for (LivingEntity target : enemies(context, caster, origin)) {
                Vec3 velocity = target.getDeltaMovement();
                boolean impulse = target.hasImpulse;
                boolean hurtMarked = target.hurtMarked;
                try {
                    SpellDamage.hurt(target, fire, (float) FireDomainSpell.FORM_ONE_DAMAGE.evaluate(env));
                } finally {
                    // Form I adds no knockback, including vanilla hurt and any reaction components.
                    // Preserve pre-hit motion and pending sync; do not send a new player velocity packet.
                    target.setDeltaMovement(velocity);
                    target.hasImpulse = impulse;
                    target.hurtMarked = hurtMarked;
                }
                target.setRemainingFireTicks(Math.max(target.getRemainingFireTicks(), 20));
            }
            return;
        }

        var trueSource = DamageHelper.source(context.level(), ModDamageTypes.TRUE, null, null, caster,
                context.anchor(), offense);
        blockApproachingMobs(context, caster, origin);
        for (LivingEntity target : context.entities()) {
            target.removeEffect(ContentEffects.WET);
            if (SpellRelations.isAlly(origin, caster, target)) {
                // The area manager discards contributions each tick; upkeep is independent of hit cadence.
                context.maintainEffect(target, ContentEffects.FIRE_DOMAIN_AURA, 0);
                continue;
            }
            if (!SpellRelations.canDamage(origin, caster, target) || target.isSpectator()) continue;
            if (context.age() % FORM_TWO_INTERVAL != 0) continue;
            Vec3 velocity = target.getDeltaMovement();
            // Attach both components to one standard hurt entry; each gets its own resistance settlement.
            SpellDamage.hurt(target, fire, (float) FireDomainSpell.FORM_TWO_FIRE_DAMAGE.evaluate(env),
                    trueSource, (float) FireDomainSpell.FORM_TWO_TRUE_DAMAGE.evaluate(env));
            if (target.isAlive()) {
                boolean immune = com.xxttcrystal.cube_tale_magic_lib.api.effect.ActionRestrictions.controlImmune(target);
                if (!immune) pushOut(target, context.anchor(), 1 + context.level().random.nextDouble());
                // The swept displacement owns this hit's push; retain motion that existed before the attack.
                target.setDeltaMovement(velocity);
                if (!immune) target.hurtMarked = true;
            }
        }
    }

    @Override
    public void onEnd(DomainContext context) {
        // The area manager owns effect expiry. This hook deliberately has no extra damage.
    }

    private static List<LivingEntity> enemies(DomainContext context, LivingEntity caster, DamageOrigin origin) {
        return context.targets(entity -> !SpellRelations.isAlly(origin, caster, entity) && !entity.isSpectator()
                && SpellRelations.canDamage(origin, caster, entity));
    }

    private static OffensiveSnapshot snapshot(DomainContext context) {
        return context.data().contains("Offense", Tag.TAG_COMPOUND)
                ? OffensiveSnapshot.load(context.data().getCompound("Offense"))
                : OffensiveSnapshot.capture(context.caster());
    }

    private static void pushOut(LivingEntity target, Vec3 centre, double distance) {
        Vec3 delta = target.position().subtract(centre);
        Vec3 horizontal = new Vec3(delta.x, 0, delta.z);
        if (horizontal.lengthSqr() < 1.0E-6) horizontal = new Vec3(1, 0, 0);
        Vec3 end = SpellMovement.trace(target, horizontal.normalize(), distance).end();
        // A knockback strength is velocity, not distance. Sweep the actual body before displacing it.
        target.teleportTo(end.x, end.y, end.z);
    }

    private static void blockApproachingMobs(DomainContext context, LivingEntity caster, DamageOrigin origin) {
        var search = context.volume().bounds(context.anchor()).inflate(16.0);
        for (Mob mob : context.level().getEntitiesOfClass(Mob.class, search,
                entity -> entity.isAlive() && !entity.isSpectator()
                        && !SpellRelations.isAlly(origin, caster, entity)
                        && SpellRelations.canDamage(origin, caster, entity))) {
            LivingEntity target = mob.getTarget();
            LivingEntity brainTarget = mob.getBrain().hasMemoryValue(MemoryModuleType.ATTACK_TARGET)
                    ? mob.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null) : null;
            var walkTarget = mob.getBrain().hasMemoryValue(MemoryModuleType.WALK_TARGET)
                    ? mob.getBrain().getMemory(MemoryModuleType.WALK_TARGET).orElse(null) : null;
            BlockPos destination = mob.getNavigation().getTargetPos();
            boolean targetingInside = target != null && context.volume().intersects(context.anchor(), target.getBoundingBox());
            boolean brainTargetingInside = brainTarget != null
                    && context.volume().intersects(context.anchor(), brainTarget.getBoundingBox());
            boolean navigatingInside = destination != null && context.volume().intersects(context.anchor(),
                    AABB.ofSize(Vec3.atBottomCenterOf(destination), 0.1, 0.1, 0.1));
            boolean brainNavigatingInside = walkTarget != null && context.volume().intersects(context.anchor(),
                    AABB.ofSize(walkTarget.getTarget().currentPosition(), 0.1, 0.1, 0.1));
            if (targetingInside || brainTargetingInside || navigatingInside || brainNavigatingInside) {
                if (targetingInside) mob.setTarget(null);
                if (brainTargetingInside) mob.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
                mob.getBrain().eraseMemory(MemoryModuleType.WALK_TARGET);
                mob.getBrain().eraseMemory(MemoryModuleType.PATH);
                mob.getNavigation().stop();
            }
        }
    }

    private static void changeTarget(LivingChangeTargetEvent event) {
        LivingEntity mob = event.getEntity();
        LivingEntity target = event.getNewAboutToBeSetTarget();
        if (!(mob instanceof Mob) || target == null || !(mob.level() instanceof ServerLevel level)) return;
        if (SpellDomains.anyActive(level, ContentDomains.FIRE_DOMAIN, context -> context.state().form() == 1
                && context.volume().intersects(context.anchor(), target.getBoundingBox())
                && !SpellRelations.isAlly(context.origin(), context.caster(), mob)
                && SpellRelations.canDamage(context.origin(), context.caster(), mob)))
            event.setNewAboutToBeSetTarget(null);
    }
}
