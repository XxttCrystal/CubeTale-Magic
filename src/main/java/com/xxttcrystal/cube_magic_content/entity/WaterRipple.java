package com.xxttcrystal.cube_magic_content.entity;

import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_magic_content.spell.RippleSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshotSource;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.*;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A bounded, server-authoritative fan front. Each ray follows real collision shapes independently. */
public final class WaterRipple extends Entity implements OffensiveSnapshotSource {
    public static final int SAMPLES = 65;
    public static final double RADIUS = 0.14, HEIGHT = 0.6;
    private static final int LIFE = 80;
    private static final EntityDataAccessor<CompoundTag> FRONT =
            SynchedEntityData.defineId(WaterRipple.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> CAST =
            SynchedEntityData.defineId(WaterRipple.class, EntityDataSerializers.COMPOUND_TAG);
    private final Vec3[] points = new Vec3[SAMPLES], directions = new Vec3[SAMPLES];
    private final boolean[] active = new boolean[SAMPLES];
    private Vec3[] previous;
    private int age, reflections, clientUpdateTick;
    private double travelled;
    private float physical, water;
    @Nullable private SpellRelations.DamageOrigin origin;
    private OffensiveSnapshot snapshot = new OffensiveSnapshot(null, Map.of());
    private final Set<UUID> contacts = new HashSet<>();

    public WaterRipple(EntityType<? extends WaterRipple> type, Level level) {
        super(type, level);
        noPhysics = true;
        Arrays.fill(points, Vec3.ZERO);
        Arrays.fill(directions, new Vec3(0, 0, 1));
    }

    /** Captures the cast and adds this emission to the world exactly once. */
    public static WaterRipple launch(SpellCastContext context) {
        WaterRipple wave = new WaterRipple(ContentEntities.WATER_RIPPLE.get(), context.level());
        wave.setPos(context.caster().position().add(0, 0.015, 0));
        wave.origin = SpellRelations.DamageOrigin.capture(context.caster());
        wave.snapshot = OffensiveSnapshot.capture(context.caster());
        var env = SpellFormula.Env.of(context);
        wave.physical = damage(RippleSpell.PHYSICAL_DAMAGE.evaluate(env));
        wave.water = damage(RippleSpell.WATER_DAMAGE.evaluate(env));
        for (int i = 0; i < SAMPLES; i++) {
            double yaw = Math.toRadians(context.aimYaw() - RippleSpell.ANGLE / 2.0
                    + RippleSpell.ANGLE * i / (SAMPLES - 1.0));
            wave.points[i] = wave.position();
            wave.directions[i] = new Vec3(-Math.sin(yaw), 0, Math.cos(yaw));
            wave.active[i] = true;
        }
        wave.sync();
        wave.syncCast();
        context.level().addFreshEntity(wave);
        return wave;
    }

    private static float damage(double value) {
        return Double.isFinite(value) ? (float) Math.clamp(value, 0, Float.MAX_VALUE) : 0;
    }

    public int age() { return age; }
    public double travelled() { return travelled; }
    public int remainingLifetimeTicks() { return Math.max(0, LIFE - age); }
    public int reflectionCount() { return reflections; }
    public List<Vec3> points() { return List.copyOf(Arrays.asList(points)); }
    public List<Vec3> directions() { return List.copyOf(Arrays.asList(directions)); }
    public boolean active(int index) { return active[index]; }
    @Override public OffensiveSnapshot offensiveSnapshot() { return snapshot; }
    @Nullable public LivingEntity owner() {
        if (origin == null) return null;
        Entity entity = level() instanceof ServerLevel server ? server.getEntity(origin.caster())
                : level().getEntity(entityData.get(CAST).getInt("OwnerId"));
        return entity instanceof LivingEntity living && living.getUUID().equals(origin.caster()) ? living : null;
    }
    public boolean canDamage(Entity entity) {
        return origin != null && !origin.caster().equals(entity.getUUID())
                && SpellRelations.canDamage(origin, owner(), entity);
    }

    @Override public void tick() {
        super.tick();
        age++;
        if (level().isClientSide) return;
        if (origin == null || age > LIFE) { discard(); return; }
        List<SurfaceWaveMotion.Segment> paths = new ArrayList<>(SAMPLES * 2);
        AABB bounds = null;
        boolean any = false;
        double step = Math.min(RippleSpell.SPEED, RippleSpell.RANGE - travelled);
        for (int i = 0; i < SAMPLES; i++) {
            if (!active[i]) continue;
            var motion = SurfaceWaveMotion.advance(level(), points[i], directions[i], step, RADIUS, HEIGHT, 1);
            points[i] = motion.position();
            directions[i] = motion.direction();
            active[i] = !motion.stopped();
            any |= active[i];
            reflections += motion.reflections();
            for (var segment : motion.segments()) {
                paths.add(segment);
                AABB swept = SurfaceWaveMotion.body(segment.from(), RADIUS, HEIGHT)
                        .expandTowards(segment.to().subtract(segment.from()));
                bounds = bounds == null ? swept : bounds.minmax(swept);
            }
        }
        travelled = Math.min(RippleSpell.RANGE, travelled + step);
        Set<UUID> nextContacts = new HashSet<>();
        if (bounds != null) {
            for (Entity entity : level().getEntities(this, bounds.inflate(1e-6),
                    candidate -> candidate instanceof LivingEntity living && living.isAlive() && canDamage(candidate))) {
                Vec3 anchor = null;
                for (var path : paths) {
                    if (SpellArea.intersectsSweep(SurfaceWaveMotion.body(path.from(), RADIUS, HEIGHT),
                            path.to().subtract(path.from()), entity.getBoundingBox())) { anchor = path.to(); break; }
                }
                if (anchor == null) continue;
                nextContacts.add(entity.getUUID());
                if (!contacts.contains(entity.getUUID())) hit((LivingEntity) entity, anchor);
            }
        }
        contacts.clear();
        contacts.addAll(nextContacts);
        if (age % 2 == 0 || !any) sync();
        if (age >= LIFE || travelled >= RippleSpell.RANGE - 1e-7 || !any) discard();
    }

    private void hit(LivingEntity target, Vec3 anchor) {
        var caster = owner();
        boolean hit = SpellDamage.hurt(target, DamageHelper.source(level(), ModDamageTypes.PHYSICAL,
                null, this, caster, anchor, snapshot), physical);
        hit |= SpellDamage.hurt(target, DamageHelper.source(level(), ModDamageTypes.WATER,
                null, this, caster, anchor, snapshot), water);
        // The first water component must settle against the pre-hit resistance, before Wet is installed.
        if (hit && target.isAlive()) target.addEffect(new MobEffectInstance(ContentEffects.WET,
                RippleSpell.WET_TICKS, 0), caster);
    }

    private CompoundTag front() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Age", age);
        tag.putDouble("Travelled", travelled);
        tag.putInt("Reflections", reflections);
        int[] packed = new int[SAMPLES * 6];
        for (int i = 0; i < SAMPLES; i++) {
            Vec3 p = points[i].subtract(position());
            packed[i * 6] = Float.floatToIntBits((float) p.x);
            packed[i * 6 + 1] = Float.floatToIntBits((float) p.y);
            packed[i * 6 + 2] = Float.floatToIntBits((float) p.z);
            packed[i * 6 + 3] = Float.floatToIntBits((float) directions[i].x);
            packed[i * 6 + 4] = Float.floatToIntBits((float) directions[i].z);
            packed[i * 6 + 5] = active[i] ? 1 : 0;
        }
        tag.putIntArray("Nodes", packed);
        return tag;
    }

    private void readFront(CompoundTag tag) {
        age = Math.clamp(tag.getInt("Age"), 0, LIFE);
        travelled = Math.clamp(tag.getDouble("Travelled"), 0, RippleSpell.RANGE);
        reflections = Math.max(0, tag.getInt("Reflections"));
        int[] packed = tag.getIntArray("Nodes");
        for (int i = 0; i < SAMPLES; i++) {
            if (packed.length != SAMPLES * 6) { points[i] = position(); active[i] = false; continue; }
            Vec3 p = new Vec3(Float.intBitsToFloat(packed[i * 6]), Float.intBitsToFloat(packed[i * 6 + 1]),
                    Float.intBitsToFloat(packed[i * 6 + 2]));
            Vec3 d = new Vec3(Float.intBitsToFloat(packed[i * 6 + 3]), 0, Float.intBitsToFloat(packed[i * 6 + 4]));
            boolean valid = validPoint(position().add(p))
                    && Double.isFinite(d.lengthSqr()) && d.lengthSqr() > 0.5 && d.lengthSqr() < 1.5;
            points[i] = valid ? position().add(p) : position();
            directions[i] = valid ? d.normalize() : new Vec3(0, 0, 1);
            active[i] = valid && packed[i * 6 + 5] != 0;
        }
    }

    private void sync() { entityData.set(FRONT, front()); }
    private boolean validPoint(Vec3 point) {
        // Terrain can accumulate elevation independently of the horizontal travel budget.
        return Double.isFinite(point.lengthSqr())
                && point.subtract(position()).horizontalDistanceSqr() <= (RippleSpell.RANGE + 1) * (RippleSpell.RANGE + 1)
                && point.y >= level().getMinBuildHeight() - 0.001
                && point.y + HEIGHT <= level().getMaxBuildHeight() + 0.001;
    }
    private void syncCast() {
        CompoundTag tag = new CompoundTag();
        if (origin != null) tag.put("Origin", origin.save());
        tag.put("Offense", snapshot.save());
        var caster = owner();
        tag.putInt("OwnerId", caster == null ? -1 : caster.getId());
        entityData.set(CAST, tag);
    }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(FRONT, new CompoundTag()); builder.define(CAST, new CompoundTag());
    }
    @Override public void onSyncedDataUpdated(EntityDataAccessor<?> accessor) {
        super.onSyncedDataUpdated(accessor);
        if (level().isClientSide && CAST.equals(accessor)) {
            var tag = entityData.get(CAST);
            origin = SpellRelations.DamageOrigin.load(tag.getCompound("Origin"));
            snapshot = OffensiveSnapshot.load(tag.getCompound("Offense"));
        }
        if (level().isClientSide && FRONT.equals(accessor)) {
            Vec3[] old = points.clone();
            boolean initial = previous == null;
            readFront(entityData.get(FRONT));
            previous = initial ? points.clone() : old;
            clientUpdateTick = tickCount;
        }
    }
    public Vec3 renderPoint(int index, float partial) {
        return previous == null ? points[index] : previous[index].lerp(points[index],
                Math.clamp((tickCount - clientUpdateTick + partial) / 2.0, 0, 1));
    }
    @Override public AABB getBoundingBoxForCulling() {
        AABB box = getBoundingBox();
        for (int i = 0; i < SAMPLES; i++) if (active[i]) box = box.minmax(new AABB(points[i], points[i]));
        return box.inflate(1);
    }
    @Override public boolean shouldRenderAtSqrDistance(double distance) { return distance < 160 * 160; }

    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        tag.put("Front", front());
        // Disk saves retain doubles; compact float offsets are only for rendering updates.
        ListTag nodes = new ListTag();
        for (int i = 0; i < SAMPLES; i++) {
            CompoundTag node = new CompoundTag();
            node.putDouble("X", points[i].x); node.putDouble("Y", points[i].y); node.putDouble("Z", points[i].z);
            node.putDouble("DX", directions[i].x); node.putDouble("DZ", directions[i].z);
            nodes.add(node);
        }
        tag.put("PreciseNodes", nodes);
        if (origin != null) tag.put("Origin", origin.save());
        tag.put("Offense", snapshot.save());
        tag.putFloat("Physical", physical); tag.putFloat("Water", water);
        ListTag saved = new ListTag();
        for (UUID id : contacts) { CompoundTag entry = new CompoundTag(); entry.putUUID("Target", id); saved.add(entry); }
        tag.put("Contacts", saved);
    }
    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        readFront(tag.getCompound("Front"));
        var nodes = tag.getList("PreciseNodes", Tag.TAG_COMPOUND);
        if (nodes.size() == SAMPLES) for (int i = 0; i < SAMPLES; i++) {
            var node = nodes.getCompound(i);
            var p = new Vec3(node.getDouble("X"), node.getDouble("Y"), node.getDouble("Z"));
            var d = new Vec3(node.getDouble("DX"), 0, node.getDouble("DZ"));
            if (validPoint(p)
                    && Double.isFinite(d.lengthSqr()) && d.lengthSqr() > 0.5 && d.lengthSqr() < 1.5) {
                points[i] = p; directions[i] = d;
            } else active[i] = false;
        }
        origin = SpellRelations.DamageOrigin.load(tag.getCompound("Origin"));
        snapshot = OffensiveSnapshot.load(tag.getCompound("Offense"));
        physical = damage(tag.getFloat("Physical")); water = damage(tag.getFloat("Water"));
        contacts.clear();
        for (Tag saved : tag.getList("Contacts", Tag.TAG_COMPOUND)) {
            var entry = (CompoundTag) saved;
            if (entry.hasUUID("Target")) contacts.add(entry.getUUID("Target"));
        }
        sync();
        syncCast();
    }
    @Override public boolean isPickable() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override public PushReaction getPistonPushReaction() { return PushReaction.IGNORE; }
}
