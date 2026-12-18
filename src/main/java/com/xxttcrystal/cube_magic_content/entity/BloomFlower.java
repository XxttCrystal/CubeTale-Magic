package com.xxttcrystal.cube_magic_content.entity;

import com.xxttcrystal.cube_magic_content.spell.LifeBloomSpell;
import com.xxttcrystal.cube_magic_content.spell.LifeBloomSounds;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshotSource;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageHelper;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwave;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwaves;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellArea;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellDamage;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellFormula;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.vitality.Vitality;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.entity.IEntityWithComplexSpawn;

/** Life Bloom summon. An unconfigured /summon flower retains the original six-second visual demonstration. */
public class BloomFlower extends Entity implements IEntityWithComplexSpawn, OffensiveSnapshotSource {
    public static final int LIFETIME = 120, BLOOM = 10, INTERVAL = 40, WAVES = 3, WITHER = 15;
    public static final Shockwave WAVE = Shockwave.builder()
            .outward(0.6f, 4).duration(14).easing(Shockwave.Easing.EASE_OUT).width(0.5f)
            .color(0x98C440, 0xFD87CF).alpha(0.95f, 0).fade(Shockwave.Easing.EASE_IN).pixel(8).build();
    public static final Shockwave ECHO = Shockwave.builder()
            .outward(0.3f, 2.4f).duration(10).easing(Shockwave.Easing.EASE_OUT).width(0.3f)
            .color(0xF469BD).alpha(0.85f, 0).pixel(8).build();
    public static final Shockwave LIFE_WAVE = Shockwave.builder()
            .outward(0.3f, LifeBloomSpell.RADIUS).duration(10).easing(Shockwave.Easing.EASE_OUT).width(0.45f)
            .color(0x98C440, 0xFD87CF).alpha(0.9f, 0).fade(Shockwave.Easing.EASE_IN).pixel(8).build();

    private int age;
    private int spellLevel;
    private int pulsesEmitted;
    private float damage;
    private float healing;
    private OffensiveSnapshot snapshot = new OffensiveSnapshot(null, Map.of());
    @Nullable private SpellRelations.DamageOrigin origin;

    public BloomFlower(EntityType<? extends BloomFlower> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    /** Called once before adding the entity. Only the server owns the combat payload. */
    public void activate(SpellCastContext context) {
        spellLevel = Math.clamp(context.spellLevel(), 1, 5);
        var env = SpellFormula.Env.of(context);
        damage = finiteAmount(LifeBloomSpell.DAMAGE.evaluate(env));
        healing = finiteAmount(LifeBloomSpell.HEAL.evaluate(env));
        snapshot = OffensiveSnapshot.capture(context.caster());
        origin = SpellRelations.DamageOrigin.capture(context.caster());
    }

    public int age() { return age; }
    public int spellLevel() { return spellLevel; }
    public int pulsesEmitted() { return pulsesEmitted; }
    public int lifetimeTicks() { return spellLevel > 0 ? LifeBloomSpell.LIFE_TICKS : LIFETIME; }
    public int pulseIntervalTicks() { return spellLevel > 0 ? LifeBloomSpell.intervalTicks(spellLevel) : INTERVAL; }
    public int pulseCount() { return spellLevel > 0 ? lifetimeTicks() / pulseIntervalTicks() : WAVES; }
    public int pulseTick(int index) { return spellLevel > 0 ? (index + 1) * pulseIntervalTicks() : waveTick(index); }
    public static int waveTick(int index) { return BLOOM + index * INTERVAL; }

    @Override public OffensiveSnapshot offensiveSnapshot() { return snapshot; }

    @Override
    public void tick() {
        super.tick();
        age++;
        if (level().isClientSide) return;
        if (age <= lifetimeTicks() && pulsesEmitted < pulseCount() && age >= pulseTick(pulsesEmitted)) {
            if (spellLevel > 0) pulse();
            else {
                Shockwaves.spawn(level(), position(), WAVE);
                Shockwaves.spawn(level(), position(), ECHO);
            }
            pulsesEmitted++;
        }
        if (age >= lifetimeTicks()) {
            if (spellLevel > 0) LifeBloomSounds.disappeared(level(), position());
            discard();
        }
    }

    private void pulse() {
        Shockwaves.spawn(level(), position(), LIFE_WAVE);
        Shockwaves.spawn(level(), position(), ECHO);
        if (origin == null) return;
        var caster = ((ServerLevel) level()).getEntity(origin.caster());
        if (caster != null && !caster.isAlive()) caster = null;
        double efficiency = LifeBloomSpell.efficiency(spellLevel, pulsesEmitted);
        var source = DamageHelper.source(level(), ModDamageTypes.WOOD, null, this, caster, null);
        boolean attacked = false;
        boolean healed = false;
        for (var entity : SpellArea.inSphere(level(), position(), LifeBloomSpell.RADIUS,
                target -> target instanceof LivingEntity living && living.isAlive() && !target.isSpectator())) {
            var target = (LivingEntity) entity;
            if (SpellRelations.isAlly(origin, caster, target)) {
                if (healing > 0 && efficiency > 0) {
                    double healthBefore = Vitality.getLogicalHealth(target);
                    float absorptionBefore = target.getAbsorptionAmount();
                    target.heal(finiteAmount(healing * efficiency));
                    // Includes critical-debt recovery and overhealing; canceled or full-health heals stay quiet.
                    healed |= Vitality.getLogicalHealth(target) > healthBefore
                            || target.getAbsorptionAmount() > absorptionBefore;
                }
            } else if (damage > 0 && efficiency > 0 && SpellRelations.canDamage(origin, caster, target)) {
                double healthBefore = Vitality.getLogicalHealth(target);
                float absorptionBefore = target.getAbsorptionAmount();
                boolean hit = SpellDamage.hurt(target, source, finiteAmount(damage * efficiency));
                attacked |= hit && (Vitality.getLogicalHealth(target) < healthBefore
                        || target.getAbsorptionAmount() < absorptionBefore || !target.isAlive());
            }
        }
        LifeBloomSounds.pulse(level(), position(), pulsesEmitted, attacked, healed, efficiency);
    }

    private static float finiteAmount(double value) {
        return Double.isFinite(value) ? (float) Math.clamp(value, 0, Float.MAX_VALUE) : 0;
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        age = Math.max(0, tag.getInt("Age"));
        spellLevel = Math.clamp(tag.getInt("SpellLevel"), 0, 5);
        pulsesEmitted = Math.clamp(tag.getInt("Pulses"), 0, pulseCount());
        damage = finiteAmount(tag.getFloat("Damage"));
        healing = finiteAmount(tag.getFloat("Healing"));
        snapshot = OffensiveSnapshot.load(tag.getCompound("Offense"));
        origin = SpellRelations.DamageOrigin.load(tag.getCompound("Origin"));
        // Old visual demonstration saves only stored Age. Do not replay earlier waves after loading.
        if (!tag.contains("Pulses"))
            while (pulsesEmitted < pulseCount() && pulseTick(pulsesEmitted) <= age) pulsesEmitted++;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Age", age);
        tag.putInt("SpellLevel", spellLevel);
        tag.putInt("Pulses", pulsesEmitted);
        tag.putFloat("Damage", damage);
        tag.putFloat("Healing", healing);
        tag.put("Offense", snapshot.save());
        if (origin != null) tag.put("Origin", origin.save());
    }

    @Override
    public void writeSpawnData(RegistryFriendlyByteBuf buffer) {
        buffer.writeVarInt(age);
        buffer.writeVarInt(spellLevel);
    }

    @Override
    public void readSpawnData(RegistryFriendlyByteBuf buffer) {
        age = buffer.readVarInt();
        spellLevel = Math.clamp(buffer.readVarInt(), 0, 5);
    }

    @Override public boolean isPickable() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean hurt(DamageSource source, float amount) { return false; }
    @Override public PushReaction getPistonPushReaction() { return PushReaction.IGNORE; }
}
