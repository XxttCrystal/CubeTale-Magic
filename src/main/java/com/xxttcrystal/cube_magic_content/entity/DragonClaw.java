package com.xxttcrystal.cube_magic_content.entity;

import com.xxttcrystal.cube_magic_content.network.BladeAssassinationPayload;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_magic_content.spell.BladeAssassinationSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshotSource;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.registry.DamageBranches;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.*;
import javax.annotation.Nullable;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** A piercing moving slash, simulated on the server, with one contact per victim for this claw. */
public final class DragonClaw extends Entity implements OffensiveSnapshotSource {
    private static final EntityDataAccessor<Integer> LANE = SynchedEntityData.defineId(DragonClaw.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> PITCH = SynchedEntityData.defineId(DragonClaw.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> HEADING = SynchedEntityData.defineId(DragonClaw.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DISTANCE = SynchedEntityData.defineId(DragonClaw.class, EntityDataSerializers.FLOAT);
    private final Set<UUID> hitTargets = new HashSet<>();
    private OffensiveSnapshot snapshot = new OffensiveSnapshot(null, Map.of());
    @Nullable private SpellRelations.DamageOrigin origin;
    private float damage;
    private double travelled;
    private int life;

    public DragonClaw(EntityType<? extends DragonClaw> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    public static void launch(SpellCastContext context, int lane, float aimPitch, float aimYaw) {
        var claw = new DragonClaw(ContentEntities.DRAGON_CLAW.get(), context.level());
        var caster = context.caster();
        claw.setPos(caster.position().add(0, 0.08, 0));
        claw.entityData.set(LANE, lane);
        claw.entityData.set(PITCH, aimPitch);
        claw.entityData.set(HEADING, aimYaw);
        claw.origin = SpellRelations.DamageOrigin.capture(caster);
        claw.snapshot = OffensiveSnapshot.capture(caster);
        claw.damage = (float) Math.clamp(caster.getAttributeValue(Attributes.ATTACK_DAMAGE)
                * BladeAssassinationSpell.damageMultiplier(lane), 0, Float.MAX_VALUE);
        context.level().addFreshEntity(claw);
    }

    public int lane() { return entityData.get(LANE); }
    public float pitch() { return entityData.get(PITCH); }
    public float heading() { return entityData.get(HEADING); }
    public float distance() { return entityData.get(DISTANCE); }
    public Vec3 direction() { return BladeAssassinationSpell.direction(pitch(), heading(), lane()); }
    @Override public OffensiveSnapshot offensiveSnapshot() { return snapshot; }

    @Nullable private Entity owner() {
        return origin != null && level() instanceof ServerLevel server ? server.getEntity(origin.caster()) : null;
    }

    private boolean canDamage(LivingEntity target) {
        return origin != null && target.isAlive() && !target.isSpectator() && target.isAttackable()
                && !origin.caster().equals(target.getUUID())
                && SpellRelations.canDamage(origin, owner(), target);
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) {
            Vec3 fwd = direction().normalize();
            Vec3 right = Vec3.directionFromRotation(0f, heading() + 90f).normalize();
            Vec3 up = fwd.cross(right);
            if (up.lengthSqr() < 1e-8) up = new Vec3(0, 1, 0);
            else up = up.normalize();
            if (up.y < 0) up = up.scale(-1);
            double tilt = Math.toRadians(lane() == 0 ? -24.0 : (lane() < 0 ? -40.0 : 32.0));
            Vec3 spread = right.scale(Math.cos(tilt)).subtract(up.scale(Math.sin(tilt))).normalize();
            int tooth = (tickCount % 3) - 1;
            Vec3 p = position().add(0, BladeAssassinationSpell.HEIGHT * 0.5, 0).add(spread.scale(tooth * 0.52));
            level().addParticle(tooth == 0 ? ParticleTypes.DRAGON_BREATH : ParticleTypes.WITCH,
                    p.x, p.y, p.z, -fwd.x * 0.04, -fwd.y * 0.04 + 0.005, -fwd.z * 0.04);
            return;
        }
        if (origin == null || ++life > 40) { discard(); return; }
        double step = Math.min(BladeAssassinationSpell.SPEED, BladeAssassinationSpell.RANGE - travelled);
        if (step <= 0) { discard(); return; }
        var path = SpellMovement.trace(this, direction(), step);
        Vec3 delta = path.end().subtract(path.start());
        var body = getBoundingBox();
        var targets = level().getEntitiesOfClass(LivingEntity.class, body.expandTowards(delta).inflate(1e-7),
                target -> !hitTargets.contains(target.getUUID()) && canDamage(target)
                        && SpellArea.intersectsSweep(body, delta, target.getBoundingBox()));
        targets.sort(Comparator.comparingDouble(target -> target.distanceToSqr(path.start())));
        for (var target : targets) {
            // Even a wide claw touching the wall cannot hit the victim on its far side.
            Vec3 centre = target.getBoundingBox().getCenter();
            double along = delta.lengthSqr() < 1e-10 ? 0
                    : Mth.clamp(centre.subtract(path.start()).dot(delta) / delta.lengthSqr(), 0, 1);
            Vec3 point = path.start().add(delta.scale(along));
            point = new Vec3(point.x, Mth.clamp(centre.y, body.minY + 0.05, body.maxY - 0.05), point.z);
            if (level().clip(new ClipContext(point, centre, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, this)).getType() != HitResult.Type.MISS) continue;
            hitTargets.add(target.getUUID());
            var source = DamageHelper.source(level(), ModDamageTypes.PHYSICAL, DamageBranches.PHYSICAL.getKey(),
                    this, owner(), point, snapshot);
            if (SpellDamage.hurt(target, source, damage)) {
                var server = (ServerLevel) level();
                PacketDistributor.sendToPlayersNear(server, null, point.x, centre.y, point.z, 64,
                        new BladeAssassinationPayload(BladeAssassinationPayload.KIND_HIT,
                                new Vec3(point.x, centre.y, point.z), pitch(), heading(), lane(),
                                owner() != null ? owner().getId() : -1, server.getRandom().nextInt()));
                server.sendParticles(ParticleTypes.ENCHANTED_HIT, point.x, centre.y, point.z, 6, 0.18, 0.32, 0.18, 0.09);
                server.playSound(null, point.x, centre.y, point.z, SoundEvents.PLAYER_ATTACK_CRIT,
                        SoundSource.PLAYERS, 0.55f, lane() == 0 ? 0.78f : 1.08f);
            }
        }
        travelled += path.distance();
        setPos(path.end());
        entityData.set(DISTANCE, (float) travelled);
        if (path.blocked() || travelled >= BladeAssassinationSpell.RANGE - 1e-7) {
            ((ServerLevel) level()).sendParticles(ParticleTypes.REVERSE_PORTAL, getX(), getY() + 0.9,
                    getZ(), 5, 0.2, 0.45, 0.2, 0.025);
            discard();
        }
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(LANE, 0);
        builder.define(PITCH, 0f);
        builder.define(HEADING, 0f);
        builder.define(DISTANCE, 0f);
    }

    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Lane", lane());
        tag.putFloat("Pitch", pitch());
        tag.putFloat("Heading", heading());
        tag.putDouble("Travelled", travelled);
        tag.putInt("Life", life);
        tag.putFloat("Damage", damage);
        tag.put("Snapshot", snapshot.save());
        if (origin != null) tag.put("Origin", origin.save());
        ListTag hits = new ListTag();
        for (UUID id : hitTargets) { var hit = new CompoundTag(); hit.putUUID("Target", id); hits.add(hit); }
        tag.put("Hits", hits);
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(LANE, Mth.clamp(tag.getInt("Lane"), -1, 1));
        float pitch = tag.getFloat("Pitch");
        entityData.set(PITCH, Float.isFinite(pitch) ? Mth.clamp(pitch, -90f, 90f) : 0f);
        float heading = tag.getFloat("Heading");
        entityData.set(HEADING, Float.isFinite(heading) ? heading : 0);
        double distance = tag.getDouble("Travelled");
        travelled = Double.isFinite(distance) ? Math.clamp(distance, 0, BladeAssassinationSpell.RANGE) : BladeAssassinationSpell.RANGE;
        entityData.set(DISTANCE, (float) travelled);
        life = Mth.clamp(tag.getInt("Life"), 0, 40);
        damage = Float.isFinite(tag.getFloat("Damage")) ? Math.max(0, tag.getFloat("Damage")) : 0;
        origin = SpellRelations.DamageOrigin.load(tag.getCompound("Origin"));
        snapshot = OffensiveSnapshot.load(tag.getCompound("Snapshot"));
        hitTargets.clear();
        for (Tag saved : tag.getList("Hits", Tag.TAG_COMPOUND)) {
            var hit = (CompoundTag) saved;
            if (hit.hasUUID("Target")) hitTargets.add(hit.getUUID("Target"));
        }
    }

    @Override public boolean isPickable() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override public PushReaction getPistonPushReaction() { return PushReaction.IGNORE; }
    @Override public boolean shouldRenderAtSqrDistance(double distance) { return distance < 80 * 80; }
    @Override public net.minecraft.world.phys.AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(2); }
}
