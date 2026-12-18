package com.xxttcrystal.cube_magic_content.dummy;

import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_magic_content.registry.ContentItems;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageClassification;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageSettlement;
import com.xxttcrystal.cube_tale_magic_lib.api.vitality.DamageHealthOverride;
import java.util.ArrayDeque;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Configurable training dummy. Takes damage through the normal living hurt chain (reductions, absorption, shield,
 * totem, critical health, damage numbers) and reports the settled damage. Sustained training takes over only the
 * final health write so it never dies from ordinary damage; finite mode uses the normal health rules and, after the
 * death animation, rebuilds itself in place with its configuration, remaining equipment and report. Forced damage
 * (void, generic kill) always kills it for good. It has no AI and wobbles instead of flashing red when hit.
 */
public class TrainingDummy extends LivingEntity implements DamageHealthOverride {
    public static final int DEATH_TICKS = 20;
    public static final double USE_DISTANCE = 8;
    public static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND};
    private static final EntityDataAccessor<Byte> DATA_FLAGS =
            SynchedEntityData.defineId(TrainingDummy.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Float> DATA_RECENT_DPS =
            SynchedEntityData.defineId(TrainingDummy.class, EntityDataSerializers.FLOAT);
    private static final int DPS_WINDOW_TICKS = 100;
    private static final int FLAG_SUSTAINED = 1, FLAG_SHIELD = 2, FLAG_FIXED = 4;
    /** Client wobble spring: tilt vector (radians) and its velocity, per tick. */
    private static final float SPRING = 0.35f, DAMPING = 0.25f, IMPULSE = 0.19f, MAX_TILT = 0.45f;

    private final NonNullList<ItemStack> handItems = NonNullList.withSize(2, ItemStack.EMPTY);
    private final NonNullList<ItemStack> armorItems = NonNullList.withSize(4, ItemStack.EMPTY);
    private DummyConfig config = new DummyConfig();
    private final DummyReport report = new DummyReport();
    // Transient server window, independent of report rounds; at most one bucket per game tick.
    private final ArrayDeque<DamageTick> recentDamage = new ArrayDeque<>();
    private record DamageTick(long tick, double amount) {}
    private int deathTicks;
    private boolean forcedDeath, awaitingReset, summaryDirty = true, attributesDirty = true;
    private int lastSummarySync = -5;
    // Client-only presentation state.
    private float tiltX, tiltZ, tiltXO, tiltZO, spinX, spinZ, fallX = 0, fallZ = 1;

    public TrainingDummy(EntityType<? extends TrainingDummy> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return LivingEntity.createLivingAttributes().add(Attributes.MAX_HEALTH, 200);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_FLAGS, (byte)(FLAG_SUSTAINED | FLAG_FIXED));
        builder.define(DATA_RECENT_DPS, 0f);
    }

    public DummyConfig config() { return config; }

    public DummyReport report() { return report; }

    /** Settled damage in the preceding 100 game ticks, divided by five seconds; synchronized to all trackers. */
    public float recentDps() { return entityData.get(DATA_RECENT_DPS); }

    public boolean sustained() { return (entityData.get(DATA_FLAGS) & FLAG_SUSTAINED) != 0; }

    public boolean shieldBlockEnabled() { return (entityData.get(DATA_FLAGS) & FLAG_SHIELD) != 0; }

    public boolean fixed() { return (entityData.get(DATA_FLAGS) & FLAG_FIXED) != 0; }

    public boolean awaitingReset() { return awaitingReset; }

    // ---- equipment ----

    @Override
    public Iterable<ItemStack> getHandSlots() { return handItems; }

    @Override
    public Iterable<ItemStack> getArmorSlots() { return armorItems; }

    @Override
    public ItemStack getItemBySlot(EquipmentSlot slot) {
        return switch (slot.getType()) {
            case HAND -> handItems.get(slot.getIndex());
            case HUMANOID_ARMOR -> armorItems.get(slot.getIndex());
            default -> ItemStack.EMPTY;
        };
    }

    @Override
    public boolean canUseSlot(EquipmentSlot slot) { return slot != EquipmentSlot.BODY; }

    @Override
    public void setItemSlot(EquipmentSlot slot, ItemStack stack) {
        verifyEquippedItem(stack);
        switch (slot.getType()) {
            case HAND -> onEquipItem(slot, handItems.set(slot.getIndex(), stack), stack);
            case HUMANOID_ARMOR -> onEquipItem(slot, armorItems.set(slot.getIndex(), stack), stack);
            default -> {}
        }
    }

    /** A player edit through the menu: a changed test condition ends the running round. */
    public void equipFromMenu(EquipmentSlot slot, ItemStack stack) {
        setItemSlot(slot, stack);
        conditionChanged();
    }

    @Override
    public HumanoidArm getMainArm() { return HumanoidArm.RIGHT; }

    /** Shield blocking uses the vanilla direction check; it needs the rule enabled and a shield in either hand. */
    @Override
    public boolean isBlocking() {
        return shieldBlockEnabled() && shieldHand() != null && isAlive();
    }

    @Nullable
    public InteractionHand shieldHand() {
        for (InteractionHand hand : InteractionHand.values())
            if (getItemInHand(hand).canPerformAction(ItemAbilities.SHIELD_BLOCK)) return hand;
        return null;
    }

    @Override
    protected void hurtCurrentlyUsedShield(float damage) {
        InteractionHand hand = shieldHand();
        if (sustained() || hand == null || damage < 3) return;
        getItemInHand(hand).hurtAndBreak(1 + Mth.floor(damage), this,
                hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
    }

    @Override
    protected void hurtArmor(DamageSource source, float damage) {
        if (!sustained()) doHurtEquipment(source, damage, EquipmentSlot.FEET, EquipmentSlot.LEGS, EquipmentSlot.CHEST, EquipmentSlot.HEAD);
    }

    @Override
    protected void hurtHelmet(DamageSource source, float damage) {
        if (!sustained()) doHurtEquipment(source, damage, EquipmentSlot.HEAD);
    }

    // ---- damage ----

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (awaitingReset && !DamageClassification.usesForcedDamageRules(source)) return false;
        if (!level().isClientSide && config.ignoreInvulnerability) invulnerableTime = 0;
        return super.hurt(source, amount);
    }

    @Override
    public boolean overrideDamageHealth(float proposedHealth, DamageSource source) {
        return config.sustained && !level().isClientSide;
    }

    /** Called from {@code LivingDamageEvent.Post}: records the final settled damage of the hit. */
    void recordHit(LivingDamageEvent.Post event) {
        if (level().isClientSide) return;
        DamageSettlement settled = DamageSettlement.of(event);
        updateRecentDps(settled.total());
        DamageSource source = event.getSource();
        Entity attacker = source.getEntity();
        String type = source.typeHolder().unwrapKey().map(k -> k.location().toString()).orElse("unknown");
        report.record(level().getGameTime(), config, attacker == null ? "" : attacker.getStringUUID(),
                attacker == null ? "" : attacker.getName().getString(), type, settled.branch().location().toString(),
                settled.health(), settled.absorbed());
        summaryDirty = true;
    }

    private void updateRecentDps(double amount) {
        long now = level().getGameTime();
        if (!recentDamage.isEmpty() && recentDamage.peekLast().tick() > now) recentDamage.clear();
        boolean changed = amount > 0;
        if (changed) {
            double total = amount;
            if (!recentDamage.isEmpty() && recentDamage.peekLast().tick() == now)
                total += recentDamage.removeLast().amount();
            recentDamage.addLast(new DamageTick(now, total));
        }
        while (!recentDamage.isEmpty() && recentDamage.peekFirst().tick() <= now - DPS_WINDOW_TICKS) {
            recentDamage.removeFirst();
            changed = true;
        }
        if (changed || recentDamage.isEmpty()) publishRecentDps();
    }

    private void publishRecentDps() {
        double dps = 0;
        for (DamageTick hit : recentDamage) dps += hit.amount() / 5;
        entityData.set(DATA_RECENT_DPS, (float) Math.min(dps, Float.MAX_VALUE));
    }

    @Override
    public void knockback(double strength, double x, double z) {
        if (!fixed()) super.knockback(strength, x, z);
    }

    @Override
    public boolean isPushable() { return false; }

    @Override
    protected void doPush(Entity entity) {}

    @Override
    protected void pushEntities() {}

    @Override
    public boolean isAffectedByPotions() { return true; }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.ARMOR_STAND_HIT; }

    @Override
    protected SoundEvent getDeathSound() { return SoundEvents.ARMOR_STAND_BREAK; }

    @Override
    public LivingEntity.Fallsounds getFallSounds() {
        return new LivingEntity.Fallsounds(SoundEvents.ARMOR_STAND_FALL, SoundEvents.ARMOR_STAND_FALL);
    }

    @Override
    public boolean shouldDropExperience() { return false; }

    /** Equipment moves to the rebuilt dummy, so nothing is dropped at death. */
    @Override
    protected void dropAllDeathLoot(ServerLevel level, DamageSource source) {}

    @Override
    public void die(DamageSource source) {
        boolean wasDead = dead;
        super.die(source);
        if (dead && !wasDead && !level().isClientSide) {
            forcedDeath = DamageClassification.usesForcedDamageRules(source);
            report.stop(level().getGameTime());
            summaryDirty = true;
        }
    }

    /** Own death counter: the vanilla {@code deathTime} would tint the model red and flip it. */
    @Override
    protected void tickDeath() {
        deathTicks++;
        if (deathTicks < DEATH_TICKS || level().isClientSide || isRemoved()) return;
        ServerLevel level = (ServerLevel) level();
        level.broadcastEntityEvent(this, (byte)60);
        if (forcedDeath) {
            for (EquipmentSlot slot : SLOTS) {
                ItemStack stack = getItemBySlot(slot);
                if (!stack.isEmpty()) spawnAtLocation(stack);
                setItemSlot(slot, ItemStack.EMPTY);
            }
        } else {
            rebuild(level);
        }
        remove(RemovalReason.KILLED);
    }

    private void rebuild(ServerLevel level) {
        TrainingDummy fresh = ContentEntities.TRAINING_DUMMY.get().create(level);
        if (fresh == null) return;
        fresh.moveTo(getX(), getY(), getZ(), getYRot(), 0);
        fresh.config = config.copy();
        for (EquipmentSlot slot : SLOTS) {
            fresh.setItemSlot(slot, getItemBySlot(slot));
            setItemSlot(slot, ItemStack.EMPTY);
        }
        fresh.report.load(report.save());
        fresh.recentDamage.addAll(recentDamage);
        fresh.updateRecentDps(0);
        fresh.publishRecentDps();
        if (hasCustomName()) fresh.setCustomName(getCustomName());
        fresh.applyConfig();
        fresh.awaitingReset = true;
        level.addFreshEntity(fresh);
    }

    public int deathTicks() { return deathTicks; }

    // ---- ticking ----

    @Override
    protected float tickHeadTurn(float yaw, float amount) {
        yBodyRotO = yRotO;
        yBodyRot = getYRot();
        return 0;
    }

    @Override
    public void setYBodyRot(float yaw) {
        yBodyRotO = yRotO = yaw;
        yHeadRotO = yHeadRot = yaw;
    }

    @Override
    public void setYHeadRot(float yaw) {
        yBodyRotO = yRotO = yaw;
        yHeadRotO = yHeadRot = yaw;
    }

    @Override
    public void tick() {
        super.tick();
        yHeadRot = yBodyRot = getYRot();
        if (level().isClientSide) {
            tickWobble();
            return;
        }
        if (fixed()) {
            Vec3 motion = getDeltaMovement();
            if (motion.x != 0 || motion.z != 0) setDeltaMovement(0, motion.y, 0);
        }
        if (config.sustained && isAlive() && getHealth() != getMaxHealth()) setHealth(getMaxHealth());
        if (report.tick(level().getGameTime())) summaryDirty = true;
        updateRecentDps(0);
        syncViewers();
    }

    private void syncViewers() {
        if (!(level() instanceof ServerLevel level)) return;
        List<ServerPlayer> viewers = level.players().stream()
                .filter(p -> p.containerMenu instanceof DummyMenu menu && menu.dummy() == this).toList();
        if (viewers.isEmpty()) return;
        boolean summary = (summaryDirty || report.running()) && tickCount - lastSummarySync >= 5;
        boolean attributes = attributesDirty || tickCount % 20 == 0;
        for (ServerPlayer viewer : viewers) {
            if (summary) PacketDistributor.sendToPlayer(viewer, new DummySyncPayload(getId(), DummySyncPayload.SUMMARY, summaryTag()));
            if (attributes) PacketDistributor.sendToPlayer(viewer, new DummySyncPayload(getId(), DummySyncPayload.ATTRIBUTES, attributeTag()));
        }
        if (summary) {
            summaryDirty = false;
            lastSummarySync = tickCount;
        }
        attributesDirty = false;
    }

    void markViewed() {
        summaryDirty = true;
        attributesDirty = true;
    }

    CompoundTag summaryTag() {
        long now = level().getGameTime();
        CompoundTag tag = new CompoundTag();
        tag.put("Summary", report.summary(now));
        tag.put("History", report.history());
        tag.put("Config", config.save());
        tag.putBoolean("AwaitingReset", awaitingReset);
        tag.putDouble("Health", getHealth());
        tag.putDouble("MaxHealth", getMaxHealth());
        tag.putDouble("Absorption", getAbsorptionAmount());
        ListTag presets = new ListTag();
        if (level() instanceof ServerLevel level)
            for (String name : DummyPresets.get(level).names()) presets.add(net.minecraft.nbt.StringTag.valueOf(name));
        tag.put("Presets", presets);
        return tag;
    }

    /** Every attribute this dummy supports: base, final value, type default, range and override flag. */
    CompoundTag attributeTag() {
        AttributeSupplier supplier = DefaultAttributes.getSupplier(ContentEntities.TRAINING_DUMMY.get());
        ListTag rows = new ListTag();
        BuiltInRegistries.ATTRIBUTE.holders().forEach(holder -> {
            if (!supplier.hasAttribute(holder)) return;
            AttributeInstance instance = getAttribute(holder);
            if (instance == null) return;
            CompoundTag row = new CompoundTag();
            row.putString("Id", holder.key().location().toString());
            row.putDouble("Base", instance.getBaseValue());
            row.putDouble("Value", instance.getValue());
            row.putDouble("Default", supplier.getBaseValue(holder));
            double[] range = range(holder.value());
            row.putDouble("Min", range[0]);
            row.putDouble("Max", range[1]);
            row.putBoolean("Override", config.attributes.containsKey(holder.key().location()));
            rows.add(row);
        });
        CompoundTag tag = new CompoundTag();
        tag.put("Rows", rows);
        return tag;
    }

    static double[] range(Attribute attribute) {
        if (attribute instanceof net.minecraft.world.entity.ai.attributes.RangedAttribute ranged)
            return new double[] {ranged.getMinValue(), ranged.getMaxValue()};
        return new double[] {attribute.sanitizeValue(-Double.MAX_VALUE), attribute.sanitizeValue(Double.MAX_VALUE)};
    }

    // ---- configuration ----

    /** Ends the running round so one report never mixes two test conditions. */
    void conditionChanged() {
        if (level().isClientSide) return;
        if (report.stop(level().getGameTime())) summaryDirty = true;
        summaryDirty = true;
        attributesDirty = true;
    }

    /** Applies attributes, rules and effects, then restores full health and the configured absorption. */
    public void applyConfig() {
        if (level().isClientSide) return;
        conditionChanged();
        byte flags = 0;
        if (config.sustained) flags |= FLAG_SUSTAINED;
        if (config.shieldBlock) flags |= FLAG_SHIELD;
        if (config.fixed) flags |= FLAG_FIXED;
        entityData.set(DATA_FLAGS, flags);
        AttributeSupplier supplier = DefaultAttributes.getSupplier(ContentEntities.TRAINING_DUMMY.get());
        BuiltInRegistries.ATTRIBUTE.holders().forEach(holder -> {
            if (!supplier.hasAttribute(holder)) return;
            AttributeInstance instance = getAttribute(holder);
            if (instance == null) return;
            Double override = config.attributes.get(holder.key().location());
            double base = override != null ? holder.value().sanitizeValue(override) : supplier.getBaseValue(holder);
            if (holder.is(Attributes.MAX_ABSORPTION)) base = Math.max(base, config.absorption);
            if (instance.getBaseValue() != base) instance.setBaseValue(base);
        });
        removeAllEffects();
        for (DummyConfig.Effect effect : config.effects) {
            BuiltInRegistries.MOB_EFFECT.getHolder(effect.id()).ifPresent(holder -> {
                if (!holder.value().isInstantenous())
                    addEffect(new MobEffectInstance(holder, MobEffectInstance.INFINITE_DURATION, effect.amplifier(), true, true));
            });
        }
        restore();
    }

    /** Full health, configured absorption; the report and configuration stay. */
    public void restore() {
        if (level().isClientSide || !isAlive()) return;
        setHealth(getMaxHealth());
        setAbsorptionAmount((float) config.absorption);
        summaryDirty = true;
    }

    public void handleAction(ServerPlayer player, String action, CompoundTag data) {
        switch (action) {
            case "attr_set" -> {
                Holder.Reference<Attribute> holder = attribute(data.getString("Id"));
                double value = data.getDouble("Value");
                if (holder == null || !Double.isFinite(value)) return;
                config.attributes.put(holder.key().location(), holder.value().sanitizeValue(value));
                applyConfig();
            }
            case "attr_reset" -> {
                Holder.Reference<Attribute> holder = attribute(data.getString("Id"));
                if (holder != null && config.attributes.remove(holder.key().location()) != null) applyConfig();
            }
            case "attr_reset_all" -> {
                config.attributes.clear();
                applyConfig();
            }
            case "rule" -> {
                boolean value = data.getBoolean("Value");
                switch (data.getString("Key")) {
                    case "sustained" -> config.sustained = value;
                    case "invulnerability" -> config.ignoreInvulnerability = value;
                    case "shield" -> config.shieldBlock = value;
                    case "fixed" -> config.fixed = value;
                    default -> { return; }
                }
                applyConfig();
            }
            case "timing" -> {
                config.timed = data.getBoolean("Timed");
                config.windowSeconds = Mth.clamp(data.getInt("Seconds"), DummyConfig.MIN_WINDOW, DummyConfig.MAX_WINDOW);
                conditionChanged();
            }
            case "absorption" -> {
                config.absorption = DummyConfig.clampAbsorption(data.getDouble("Value"));
                applyConfig();
            }
            case "rotate" -> {
                float yaw = Mth.wrapDegrees(getYRot() + Mth.clamp(data.getFloat("Delta"), -180, 180));
                setYRot(yaw);
                setYBodyRot(yaw);
                conditionChanged();
            }
            case "effect_add" -> {
                var id = net.minecraft.resources.ResourceLocation.tryParse(data.getString("Id"));
                if (id == null || config.effects.size() >= DummyConfig.MAX_EFFECTS) return;
                var holder = BuiltInRegistries.MOB_EFFECT.getHolder(id);
                if (holder.isEmpty() || holder.get().value().isInstantenous()) return;
                config.effects.removeIf(e -> e.id().equals(id));
                config.effects.add(new DummyConfig.Effect(id, Mth.clamp(data.getInt("Amplifier"), 0, DummyConfig.MAX_AMPLIFIER)));
                applyConfig();
            }
            case "effect_remove" -> {
                String id = data.getString("Id");
                if (config.effects.removeIf(e -> e.id().toString().equals(id))) applyConfig();
            }
            case "stop" -> {
                if (report.stop(level().getGameTime())) summaryDirty = true;
            }
            case "reset" -> {
                awaitingReset = false;
                conditionChanged();
                applyConfig();
            }
            case "clear_report" -> {
                report.clear();
                summaryDirty = true;
            }
            case "page" -> {
                CompoundTag page = new CompoundTag();
                int lastPage = Math.max(0, (report.entryCount() - 1) / DummySyncPayload.PAGE_SIZE);
                int index = Mth.clamp(data.getInt("Page"), 0, lastPage);
                page.putInt("Page", index);
                page.putInt("Total", report.entryCount());
                page.put("Entries", report.entries(index, DummySyncPayload.PAGE_SIZE));
                PacketDistributor.sendToPlayer(player, new DummySyncPayload(getId(), DummySyncPayload.PAGE, page));
            }
            case "export" -> {
                CompoundTag export = summaryTag();
                export.put("Entries", report.entries(0, 0));
                export.putString("Dummy", getName().getString());
                PacketDistributor.sendToPlayer(player, new DummySyncPayload(getId(), DummySyncPayload.EXPORT, export));
            }
            case "preset_save" -> {
                if (DummyPresets.get((ServerLevel) level()).put(data.getString("Name"), config)) summaryDirty = true;
            }
            case "preset_load" -> DummyPresets.get((ServerLevel) level()).get(data.getString("Name")).ifPresent(preset -> {
                config = preset;
                applyConfig();
            });
            case "preset_delete" -> {
                if (DummyPresets.get((ServerLevel) level()).remove(data.getString("Name"))) summaryDirty = true;
            }
            case "default_config" -> {
                config = new DummyConfig();
                applyConfig();
            }
            case "pickup" -> pickUp(player);
            default -> {}
        }
    }

    @Nullable
    private static Holder.Reference<Attribute> attribute(String id) {
        var location = net.minecraft.resources.ResourceLocation.tryParse(id);
        if (location == null) return null;
        AttributeSupplier supplier = DefaultAttributes.getSupplier(ContentEntities.TRAINING_DUMMY.get());
        return BuiltInRegistries.ATTRIBUTE.getHolder(location).filter(supplier::hasAttribute).orElse(null);
    }

    /** Returns the equipment to the player and drops a dummy item carrying the configuration. */
    private void pickUp(ServerPlayer player) {
        if (!isAlive() || isRemoved()) return;
        for (EquipmentSlot slot : SLOTS) {
            ItemStack stack = getItemBySlot(slot);
            setItemSlot(slot, ItemStack.EMPTY);
            if (!stack.isEmpty()) player.getInventory().placeItemBackInInventory(stack);
        }
        spawnAtLocation(toItem());
        level().playSound(null, getX(), getY(), getZ(), SoundEvents.ARMOR_STAND_BREAK, SoundSource.NEUTRAL, 1, 1);
        player.closeContainer();
        discard();
    }

    public ItemStack toItem() {
        ItemStack stack = new ItemStack(ContentItems.TRAINING_DUMMY.get());
        CompoundTag tag = new CompoundTag();
        tag.put(TrainingDummyItem.CONFIG_KEY, config.save());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        if (hasCustomName()) stack.set(DataComponents.CUSTOM_NAME, getCustomName());
        return stack;
    }

    public void loadConfig(DummyConfig loaded) {
        config = loaded;
    }

    @Override
    public ItemStack getPickResult() { return toItem(); }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        // Name tags still apply: vanilla tries the held item only when the entity passes.
        if (!isAlive() || player.getItemInHand(hand).is(net.minecraft.world.item.Items.NAME_TAG)) return InteractionResult.PASS;
        if (player instanceof ServerPlayer serverPlayer) {
            serverPlayer.openMenu(new SimpleMenuProvider((id, inventory, p) -> new DummyMenu(id, inventory, this),
                    getDisplayName()), buf -> buf.writeVarInt(getId()));
            markViewed();
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    // ---- persistence ----

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        ListTag armor = new ListTag();
        for (ItemStack stack : armorItems) armor.add(stack.saveOptional(registryAccess()));
        tag.put("ArmorItems", armor);
        ListTag hands = new ListTag();
        for (ItemStack stack : handItems) hands.add(stack.saveOptional(registryAccess()));
        tag.put("HandItems", hands);
        tag.put("DummyConfig", config.save());
        tag.put("DummyReport", report.save());
        tag.putBoolean("AwaitingReset", awaitingReset);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        ListTag armor = tag.getList("ArmorItems", Tag.TAG_COMPOUND);
        for (int i = 0; i < armorItems.size() && i < armor.size(); i++)
            armorItems.set(i, ItemStack.parseOptional(registryAccess(), armor.getCompound(i)));
        ListTag hands = tag.getList("HandItems", Tag.TAG_COMPOUND);
        for (int i = 0; i < handItems.size() && i < hands.size(); i++)
            handItems.set(i, ItemStack.parseOptional(registryAccess(), hands.getCompound(i)));
        if (tag.contains("DummyConfig", Tag.TAG_COMPOUND)) config = DummyConfig.load(tag.getCompound("DummyConfig"));
        // A round still running at save time ended with the unload or shutdown.
        report.load(tag.getCompound("DummyReport"));
        recentDamage.clear();
        entityData.set(DATA_RECENT_DPS, 0f);
        awaitingReset = tag.getBoolean("AwaitingReset");
        byte flags = 0;
        if (config.sustained) flags |= FLAG_SUSTAINED;
        if (config.shieldBlock) flags |= FLAG_SHIELD;
        if (config.fixed) flags |= FLAG_FIXED;
        entityData.set(DATA_FLAGS, flags);
    }

    // ---- client presentation ----

    /** Replaces the red hurt flash with a wobble pushed away from the damage source. */
    @Override
    public void handleDamageEvent(DamageSource source) {
        super.handleDamageEvent(source);
        hurtTime = 0;
        Vec3 from = source.getSourcePosition();
        double dx = from == null ? -Mth.sin(getYRot() * Mth.DEG_TO_RAD) : getX() - from.x;
        double dz = from == null ? Mth.cos(getYRot() * Mth.DEG_TO_RAD) : getZ() - from.z;
        push(dx, dz, IMPULSE);
    }

    @Override
    public void animateHurt(float yaw) {
        hurtTime = 0;
    }

    @Override
    public void handleEntityEvent(byte id) {
        super.handleEntityEvent(id);
        // A shield block from the front rocks it back a little.
        if (id == 29) push(Mth.sin(getYRot() * Mth.DEG_TO_RAD), -Mth.cos(getYRot() * Mth.DEG_TO_RAD), IMPULSE * 0.4f);
        hurtTime = 0;
    }

    private void push(double dx, double dz, float strength) {
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-4) {
            dx = 0;
            dz = 1;
            length = 1;
        }
        fallX = (float)(dx / length);
        fallZ = (float)(dz / length);
        spinX += fallX * strength;
        spinZ += fallZ * strength;
    }

    private void tickWobble() {
        tiltXO = tiltX;
        tiltZO = tiltZ;
        spinX += -SPRING * tiltX - DAMPING * spinX;
        spinZ += -SPRING * tiltZ - DAMPING * spinZ;
        tiltX += spinX;
        tiltZ += spinZ;
        float tilt = Mth.sqrt(tiltX * tiltX + tiltZ * tiltZ);
        if (tilt > MAX_TILT) {
            tiltX *= MAX_TILT / tilt;
            tiltZ *= MAX_TILT / tilt;
        }
    }

    public float tiltX(float partial) { return Mth.lerp(partial, tiltXO, tiltX); }

    public float tiltZ(float partial) { return Mth.lerp(partial, tiltZO, tiltZ); }

    /** World-space direction the last hit pushed toward; the dummy topples that way. */
    public float fallX() { return fallX; }

    public float fallZ() { return fallZ; }
}
