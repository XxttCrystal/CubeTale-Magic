package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.network.LightningJudgmentPayload;
import com.xxttcrystal.cube_magic_content.dummy.TrainingDummy;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.EntityAsh;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.ScreenFlash;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.ScreenFlashes;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.api.vitality.Vitality;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** A single locked judgment, with lightning and execution damage belonging to the same attack. */
public final class LightningJudgmentSpell extends Spell {
    public static final SpellFormula DAMAGE = ContentSpellScaling.output("lightning", 18, 0.5)
            .plus(ContentSpellScaling.LEVEL_BONUS.times(6));
    private static final TargetRule RULE = TargetRule.of(new TargetingSpec(SpellTarget.Kind.ENTITY,
            16, true, true, true, 0, 0.6, LightningJudgmentSpell::canTarget));

    public LightningJudgmentSpell() {
        super(SpellProperties.builder(CastMode.CHANT_RELEASE).chantTicks(30)
                .manaCost(100).manaCostPerLevel(45).cooldown(500)
                .primaryElement(ElementTypes.LIGHTNING.getKey()).rarity(SpellRarity.S).level(1, 5)
                .interrupt(SpellInterruptRules.DEFAULT.withDamage(true)).build());
    }

    public static boolean canTarget(LivingEntity caster, Entity candidate) {
        return TargetingSpec.LIVING_OTHERS.test(caster, candidate)
                && (candidate instanceof Enemy || candidate instanceof TrainingDummy
                        || candidate instanceof Player player && !player.getAbilities().invulnerable)
                && SpellRelations.canDamage(caster, candidate);
    }

    @Override public TargetRule targetRule() { return RULE; }
    @Override public List<SpellFormula> descriptionValues() { return List.of(DAMAGE); }

    /** Pre-hit logical health is sampled once; critical negative health means 100% missing health. */
    public static float executionDamage(double maxHealth, double health) {
        if (!Double.isFinite(maxHealth) || maxHealth <= 0 || !Double.isFinite(health)) return 0;
        return (float) Math.min(Float.MAX_VALUE, 0.20 * maxHealth * Math.clamp((maxHealth - health) / maxHealth, 0, 1));
    }

    @Override public void onResolve(SpellCastContext context) {
        if (!(context.target() instanceof SpellTarget.EntityTarget lock)
                || !(lock.resolve(context.level()) instanceof LivingEntity target) || !canTarget(context.caster(), target)) return;
        var caster = context.caster();
        var level = context.level();
        Vec3 centre = target.getBoundingBox().getCenter();
        Vec3 top = new Vec3(centre.x, target.getY() + target.getBbHeight() + 64, centre.z);
        PacketDistributor.sendToPlayersNear(level, null, centre.x, centre.y, centre.z, 96,
                new LightningJudgmentPayload(top, centre, caster.getRandom().nextInt()));
        level.playSound(null, centre.x, centre.y, centre.z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.PLAYERS, 1.5f, 1.15f);
        float damage = (float) Math.clamp(DAMAGE.evaluate(SpellFormula.Env.of(context)), 0, Float.MAX_VALUE);
        float extra = executionDamage(target.getMaxHealth(), Vitality.getLogicalHealth(target));
        var lightning = DamageHelper.source(level, ModDamageTypes.LIGHTNING, null, caster, caster, centre);
        var execution = DamageHelper.source(level, ModDamageTypes.TRUE, null, caster, caster, centre);
        long token = EntityAsh.prepare(target);
        boolean killed = false;
        try {
            killed = LightningJudgmentDamage.hurt(target, lightning, damage, execution, extra);
        } finally {
            if (killed) EntityAsh.commit(target, token); else EntityAsh.cancel(target, token);
        }
        Set<ServerPlayer> flashed = new LinkedHashSet<>();
        if (target instanceof ServerPlayer player) flashed.add(player);
        if (killed) {
            if (caster instanceof ServerPlayer player) flashed.add(player);
            for (ServerPlayer player : level.players())
                if (player.position().distanceToSqr(target.position()) <= 64) flashed.add(player);
        }
        flashed.forEach(player -> ScreenFlashes.send(player, ScreenFlash.DEFAULT));
    }

    /** Ceiling-aware cloud centre; raycasts the footprint too, so its sides cannot cut through a low roof. */
    public static Vec3 cloudPosition(LivingEntity target) {
        Vec3 head = target.position().add(0, target.getBbHeight() + 0.05, 0);
        double height = head.y + 16;
        // Include the cloud's spawn radius plus the rotated, fully-grown smoke sheet corners.
        for (double x : new double[]{-1.7, 0, 1.7}) for (double z : new double[]{-1.7, 0, 1.7}) {
            Vec3 from = head.add(x, 0, z), to = from.add(0, 16, 0);
            var hit = target.level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, target));
            if (hit.getType() != HitResult.Type.MISS) height = Math.min(height, hit.getLocation().y - 1.1);
        }
        return new Vec3(head.x, Math.max(head.y, height), head.z);
    }
}
