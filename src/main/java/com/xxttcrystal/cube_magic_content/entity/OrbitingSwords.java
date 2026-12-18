package com.xxttcrystal.cube_magic_content.entity;

import com.xxttcrystal.cube_magic_content.effect.OrbitingSwordMotion;
import com.xxttcrystal.cube_magic_content.spell.OrbitingSwordsSpell;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshotSource;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.*;
import java.util.*;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.entity.IEntityWithComplexSpawn;

/** One bounded summon carries three weapons, saved attack attributes and per-sword hit timers. */
public final class OrbitingSwords extends Entity implements IEntityWithComplexSpawn, OffensiveSnapshotSource {
    private static final EntityDataAccessor<Integer> OWNER_ID =
            SynchedEntityData.defineId(OrbitingSwords.class, EntityDataSerializers.INT);
    private int age, spellLevel = 1, missingOwnerTicks;
    @Nullable private UUID ownerUuid;
    @Nullable private LivingEntity boundOwner;
    private float damage;
    private OffensiveSnapshot snapshot = new OffensiveSnapshot(null, Map.of());
    private final ItemStack[] swords = {ItemStack.EMPTY, ItemStack.EMPTY, ItemStack.EMPTY};
    private final List<Map<UUID, Integer>> lastHits = List.of(new HashMap<>(), new HashMap<>(), new HashMap<>());

    public OrbitingSwords(EntityType<? extends OrbitingSwords> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    public void activate(SpellCastContext context) {
        ownerUuid = context.caster().getUUID();
        boundOwner = context.caster();
        entityData.set(OWNER_ID, context.caster().getId());
        spellLevel = Math.clamp(context.spellLevel(), 1, 9);
        double value = OrbitingSwordsSpell.DAMAGE.evaluate(SpellFormula.Env.of(context));
        damage = Double.isFinite(value) ? (float) Math.clamp(value, 0, Float.MAX_VALUE) : 0;
        snapshot = OffensiveSnapshot.capture(context.caster());
        for (int i = 0; i < swords.length; i++) swords[i] = OrbitingSwordsSpell.createSword(context.level(), spellLevel);
    }

    public int age() { return age; }
    public int spellLevel() { return spellLevel; }
    public int lifetimeTicks() { return OrbitingSwordsSpell.LIFE_TICKS; }
    public ItemStack sword(int index) { return swords[Objects.checkIndex(index, swords.length)]; }
    @Override public OffensiveSnapshot offensiveSnapshot() { return snapshot; }

    @Nullable
    public LivingEntity owner() {
        Entity entity = level().isClientSide ? level().getEntity(entityData.get(OWNER_ID))
                : ownerUuid == null ? null : ((ServerLevel) level()).getEntity(ownerUuid);
        return entity instanceof LivingEntity living && living.isAlive() && !living.isRemoved()
                && living.getUUID().equals(ownerUuid) ? living : null;
    }

    @Override
    public void tick() {
        super.tick();
        age++;
        var caster = owner();
        // Never transfer an active summon to the owner's replacement entity after death/respawn.
        if (!level().isClientSide && boundOwner != null && caster != boundOwner) { discard(); return; }
        if (caster != null) {
            setPos(caster.position());
            if (!level().isClientSide) {
                boundOwner = caster;
                entityData.set(OWNER_ID, caster.getId());
            }
            missingOwnerTicks = 0;
        }
        if (level().isClientSide) return;
        if (age >= lifetimeTicks() || ownerUuid == null) { discard(); return; }
        if (caster == null) {
            // A short grace lets saved owners and summons be loaded in either order. No orphan damage.
            if (++missingOwnerTicks >= 20) discard();
            return;
        }
        for (int i = 0; i < swords.length; i++) {
            var timers = lastHits.get(i);
            timers.values().removeIf(last -> age - last >= OrbitingSwordsSpell.HIT_INTERVAL);
            var centre = caster.position().add(OrbitingSwordMotion.center(i, age));
            for (Entity entity : SpellArea.inSphere(caster, centre, OrbitingSwordsSpell.RADIUS,
                    TargetingSpec.LIVING_OTHERS.and(SpellRelations::canDamage))) {
                var target = (LivingEntity) entity;
                if (timers.containsKey(target.getUUID())) continue;
                // Rate-limit attempts too: shields and cancelled damage never retry on every tick.
                timers.put(target.getUUID(), age);
                SpellWeaponHits.hurt((ServerLevel) level(), caster, target, swords[i], centre, damage, snapshot);
            }
        }
    }

    @Override public AABB getBoundingBoxForCulling() { return getBoundingBox().inflate(4); }
    @Override public boolean shouldRenderAtSqrDistance(double distance) { return distance < 128 * 128; }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) { builder.define(OWNER_ID, -1); }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Age", age);
        tag.putInt("SpellLevel", spellLevel);
        if (ownerUuid != null) tag.putUUID("Owner", ownerUuid);
        tag.putFloat("Damage", damage);
        tag.put("Offense", snapshot.save());
        ListTag weapons = new ListTag();
        for (int i = 0; i < swords.length; i++) {
            var weapon = new CompoundTag();
            weapon.put("Item", swords[i].saveOptional(registryAccess()));
            ListTag timers = new ListTag();
            lastHits.get(i).forEach((id, last) -> {
                var entry = new CompoundTag(); entry.putUUID("Target", id); entry.putInt("Last", last); timers.add(entry);
            });
            weapon.put("Hits", timers);
            weapons.add(weapon);
        }
        tag.put("Swords", weapons);
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        age = Math.clamp(tag.getInt("Age"), 0, lifetimeTicks());
        spellLevel = Math.clamp(tag.getInt("SpellLevel"), 1, 9);
        ownerUuid = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        float stored = tag.getFloat("Damage");
        damage = Float.isFinite(stored) ? Math.max(0, stored) : 0;
        snapshot = OffensiveSnapshot.load(tag.getCompound("Offense"));
        var weapons = tag.getList("Swords", Tag.TAG_COMPOUND);
        for (int i = 0; i < swords.length; i++) {
            var weapon = weapons.getCompound(i);
            swords[i] = ItemStack.parseOptional(registryAccess(), weapon.getCompound("Item"));
            lastHits.get(i).clear();
            for (Tag timer : weapon.getList("Hits", Tag.TAG_COMPOUND)) {
                var entry = (CompoundTag) timer;
                int last = entry.getInt("Last");
                if (entry.hasUUID("Target") && last <= age && age - last < OrbitingSwordsSpell.HIT_INTERVAL)
                    lastHits.get(i).put(entry.getUUID("Target"), last);
            }
        }
        var caster = owner();
        entityData.set(OWNER_ID, caster == null ? -1 : caster.getId());
    }

    @Override
    public void writeSpawnData(RegistryFriendlyByteBuf buffer) {
        var caster = owner();
        buffer.writeVarInt(caster == null ? -1 : caster.getId());
        buffer.writeBoolean(ownerUuid != null);
        if (ownerUuid != null) buffer.writeUUID(ownerUuid);
        buffer.writeVarInt(age);
        buffer.writeVarInt(spellLevel);
        for (var sword : swords) ItemStack.OPTIONAL_STREAM_CODEC.encode(buffer, sword);
    }

    @Override
    public void readSpawnData(RegistryFriendlyByteBuf buffer) {
        entityData.set(OWNER_ID, buffer.readVarInt());
        ownerUuid = buffer.readBoolean() ? buffer.readUUID() : null;
        age = Math.clamp(buffer.readVarInt(), 0, lifetimeTicks());
        spellLevel = Math.clamp(buffer.readVarInt(), 1, 9);
        for (int i = 0; i < swords.length; i++) swords[i] = ItemStack.OPTIONAL_STREAM_CODEC.decode(buffer);
    }

    @Override public boolean isPickable() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override public PushReaction getPistonPushReaction() { return PushReaction.IGNORE; }
}
