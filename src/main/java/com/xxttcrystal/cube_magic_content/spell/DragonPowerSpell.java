package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.ContentDomains;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_tale_magic_lib.api.animation.PlayerAnimations;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshot;
import com.xxttcrystal.cube_tale_magic_lib.api.combat.OffensiveSnapshotSource;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.ClassifiedDamageSource;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.LivingDeathConfirmedEvent;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.ActionRestrictions;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwave;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwaves;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastEndReason;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastResult;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellArea;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellDamage;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellIndicator;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellInterruptRules;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellProperties;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellVolume;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetRule;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.DomainVisual;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.domain.SpellDomains;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModAttributes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import com.xxttcrystal.cube_tale_magic_lib.spell.SpellPipeline;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingKnockBackEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class DragonPowerSpell extends Spell {
    public static final int GROUND_TICKS = 100;
    public static final int AIR_TICKS = 40;
    public static final int FIELD_TICKS = 40;
    public static final int BURN_INTERVAL = 10;
    public static final int COOLDOWN = 320;
    public static final float CHARGE_RADIUS = 9;
    public static final float FIELD_RADIUS = 12;
    public static final int RELEASE_TICKS = 13;
    private static final double CAST_MOVEMENT_SLOW = 0.80;
    public static final ResourceLocation FIELD_TEXTURE = id("textures/gui/spell/dragon_power.png");
    public static final ResourceLocation GROUND_POSE = id("dragon_power_ground");
    public static final ResourceLocation AIR_POSE = id("dragon_power_air");
    public static final ResourceLocation SWEEP_POSE = id("dragon_power_sweep");
    public static final ResourceLocation BURST_POSE = id("dragon_power_burst");
    private static final ResourceLocation GUARD = id("dragon_power_guard");
    private static final ResourceLocation DRAG = id("dragon_power_drag");
    private static final TargetRule GROUND = TargetRule.SELF.withIndicators(
            SpellIndicator.sphere(SpellIndicator.Anchor.CASTER, CHARGE_RADIUS, 0x8FDC78FD));
    private static final TargetRule AIR = GROUND.withIndicators(
            SpellIndicator.sphere(SpellIndicator.Anchor.CASTER, CHARGE_RADIUS, 0x70DC78FD),
            SpellIndicator.sphere(SpellIndicator.Anchor.CASTER, FIELD_RADIUS, 0x8A8C71FF));
    private static final Shockwave GATHER = Shockwave.builder().inward(CHARGE_RADIUS, 0.65f).duration(10)
            .width(0.34f).color(0xBC49FF, 0xFFD0FA).alpha(0.46f, 0).pixel(8).additive().build();
    private static final Shockwave GUARD_WARD = Shockwave.builder().outward(0.38f, 2.45f).duration(11)
            .width(0.32f).color(0xFFE6A3, 0x9B3EF3).alpha(0.84f, 0).pixel(8).additive().build();
    private static final Shockwave BURN_PULSE = Shockwave.builder().outward(0.65f, CHARGE_RADIUS).duration(9)
            .width(0.38f).color(0xFFC278, 0x8B22B8).alpha(0.56f, 0).pixel(8).additive().build();
    private static final Shockwave AIR_GATHER = Shockwave.builder().inward(CHARGE_RADIUS, 0.65f).duration(5)
            .width(0.24f).color(0x6415BA, 0xA238ED).alpha(0.42f, 0).pixel(8).build();
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, CubeMagicContent.MOD_ID);
    private static final DeferredHolder<AttachmentType<?>, AttachmentType<WingState>> WINGS =
            ATTACHMENTS.register("dragon_power_wings", () -> AttachmentType.builder(() -> WingState.NONE)
                    .sync(StreamCodec.composite(
                            ByteBufCodecs.VAR_INT, WingState::phase,
                            ByteBufCodecs.VAR_LONG, WingState::started,
                            ByteBufCodecs.fromCodec(Vec3.CODEC), WingState::origin,
                            ByteBufCodecs.FLOAT, WingState::yaw,
                            ByteBufCodecs.FLOAT, WingState::power,
                            WingState::new)).build());
    private static final Map<SpellCastContext, Charge> CHARGES = new HashMap<>();
    private static final Map<LivingEntity, Integer> DRAG_COUNTS = new HashMap<>();
    private static final Map<UUID, Field> FIELDS = new HashMap<>();

    public DragonPowerSpell() {
        super(SpellProperties.builder(CastMode.CONTINUOUS).chantTicks(GROUND_TICKS).resolveInterval(BURN_INTERVAL)
                .cooldown(COOLDOWN).manaCost(0).interrupt(SpellInterruptRules.NONE.withSlow(CAST_MOVEMENT_SLOW)).noBook()
                .primaryElement(ElementTypes.DARK.getKey()).build());
    }

    public static void register(IEventBus bus) {
        ATTACHMENTS.register(bus);
        ActionRestrictions.registerControlImmunity(entity -> wingState(entity).charging());
        NeoForge.EVENT_BUS.addListener((LivingKnockBackEvent event) -> {
            if (ActionRestrictions.controlImmune(event.getEntity())) event.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) clearField(player);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) clearField(player);
        });
        NeoForge.EVENT_BUS.addListener((LivingDeathConfirmedEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) clearField(player);
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.StartTracking event) -> {
            if (!(event.getEntity() instanceof ServerPlayer viewer) || !(event.getTarget() instanceof ServerPlayer caster)) return;
            WingState state = wingState(caster);
            if (state.charging()) {
                int elapsed = (int) (caster.level().getGameTime() - state.started());
                PlayerAnimations.playTo(viewer, caster, state.phase() == 2 ? AIR_POSE : GROUND_POSE, elapsed);
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post event) -> {
            if (!(event.getEntity() instanceof ServerPlayer caster)) return;
            WingState state = wingState(caster);
            if (state.phase() >= 3 && caster.level().getGameTime() - state.started() >= RELEASE_TICKS)
                caster.removeData(WINGS);
        });
    }

    @Override public boolean characterSkill() { return true; }
    @Override public boolean fixedChannelTicks() { return true; }
    @Override public boolean resolveAtChannelStart() { return true; }
    @Override public TargetRule targetRule() { return GROUND; }

    @Override
    public TargetRule targetRule(LivingEntity caster, int formIndex) {
        int phase = wingState(caster).phase();
        return phase == 2 || (phase != 1 && caster.hasEffect(ContentEffects.AIRBORNE)) ? AIR : GROUND;
    }

    @Override
    public CastResult checkPreCast(SpellCastContext context) {
        context.data().putBoolean("Airborne", context.caster().hasEffect(ContentEffects.AIRBORNE));
        return CastResult.success();
    }

    @Override public int channelTicks(SpellCastContext context) { return airborne(context) ? AIR_TICKS : GROUND_TICKS; }

    @Override
    public void onResolve(SpellCastContext context) {
        if (context.resolveCount() == 1) {
            var caster = context.caster();
            boolean inAir = airborne(context);
            CHARGES.put(context, new Charge(caster));
            setWings(caster, inAir ? 2 : 1, 0f);
            caster.getAttribute(ModAttributes.get("final_damage_resistance")).addTransientModifier(
                    new AttributeModifier(GUARD, 0.60, AttributeModifier.Operation.ADD_VALUE));
            ContentEffects.clearControls(caster);
            caster.getAttribute(Attributes.MOVEMENT_SPEED).removeModifier(DRAG);
            PlayerAnimations.play(caster, inAir ? AIR_POSE : GROUND_POSE);
            play(context.level(), caster.position(), SoundEvents.ENDER_DRAGON_FLAP, inAir ? 0.92f : 0.72f);
            context.level().playSound(null, caster.getX(), caster.getY(), caster.getZ(),
                    SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 0.65f, inAir ? 1.25f : 0.85f);
            Shockwaves.spawn(context.level(), caster.position().add(0, 0.15, 0), inAir ? AIR_GATHER : GATHER);
            if (!inAir) Shockwaves.spawn(context.level(), caster.position().add(0, 0.08, 0), GUARD_WARD);
            return;
        }
        Charge charge = CHARGES.get(context);
        if (charge == null) return;
        Vec3 origin = context.caster().position();
        var fire = damage(context.level(), ModDamageTypes.FIRE, context.caster(), origin, charge.offense);
        for (LivingEntity target : targets(context.caster(), origin)) {
            if (context.ended()) return;
            pulse(target, fire, (float) (charge.attack * 0.20));
            context.level().sendParticles(ParticleTypes.DRAGON_BREATH,
                    target.getX(), target.getY() + target.getBbHeight() * 0.5, target.getZ(),
                    6, 0.28, 0.32, 0.28, 0.03);
        }
        boolean inAir = airborne(context);
        Shockwaves.spawn(context.level(), origin.add(0, 0.15, 0), inAir ? AIR_GATHER : GATHER);
        if (!inAir) Shockwaves.spawn(context.level(), origin.add(0, 0.10, 0), BURN_PULSE);
        context.level().playSound(null, origin.x, origin.y, origin.z,
                SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.34f, 0.56f);
    }

    @Override
    public void onChantTick(SpellCastContext context) {
        Charge charge = CHARGES.get(context);
        if (charge == null) return;
        Vec3 origin = context.caster().position();
        boolean air = airborne(context);
        int tick = (int) context.progress();
        if (tick % (air ? 2 : 5) == 0) {
            int arms = air ? 4 : 2;
            double radius = air ? 0.8 + 2.6 * (1 - Math.clamp(tick / (double) AIR_TICKS, 0, 1)) : 1.65;
            for (int arm = 0; arm < arms; arm++) {
                double angle = tick * 0.28 + arm * Math.PI * 2 / arms;
                Vec3 point = origin.add(Math.cos(angle) * radius, 0.8 + 0.6 * Math.sin(angle + tick * 0.1), Math.sin(angle) * radius);
                context.level().sendParticles(air ? ParticleTypes.REVERSE_PORTAL : ParticleTypes.FLAME,
                        point.x, point.y, point.z, air ? 5 : 2, 0.13, 0.2, 0.13, 0.05);
            }
            if (air && tick % 8 == 0) Shockwaves.spawn(context.level(), origin.add(0, 1.4, 0), AIR_GATHER);
        }
        Set<LivingEntity> pulled = new HashSet<>();
        for (LivingEntity target : targets(context.caster(), origin)) {
            if (ActionRestrictions.controlImmune(target)) continue;
            pulled.add(target);
            if (!charge.pulled.contains(target)) attachDrag(target);
            pull(target, origin);
        }
        for (LivingEntity target : charge.pulled) if (!pulled.contains(target)) detachDrag(target);
        charge.pulled = pulled;
    }

    @Override
    public void onComplete(SpellCastContext context, CastEndReason reason) {
        Charge charge = CHARGES.remove(context);
        if (charge == null) return;
        var caster = context.caster();
        caster.getAttribute(ModAttributes.get("final_damage_resistance")).removeModifier(GUARD);
        for (LivingEntity target : charge.pulled) detachDrag(target);
        caster.removeData(WINGS);
        PlayerAnimations.stop(caster, airborne(context) ? AIR_POSE : GROUND_POSE);
        if (!caster.isAlive()) return;
        switch (Release.forEnd(airborne(context), context.progress(), reason)) {
            case FIELD -> field(context, charge);
            case SWEEP -> sweep(context, charge);
            case NONE -> { }
        }
    }

    public enum Release {
        NONE, SWEEP, FIELD;

        public static Release forEnd(boolean airborne, double elapsedTicks, CastEndReason reason) {
            if (airborne) return reason == CastEndReason.COMPLETED && elapsedTicks >= AIR_TICKS ? FIELD : NONE;
            return switch (reason) {
                case COMPLETED, CANCELLED, REPLACED -> SWEEP;
                default -> NONE;
            };
        }

        public static double sweepMultiplier(double ticks) {
            return 1 + 0.10 * Math.clamp(ticks, 0, GROUND_TICKS) / 20;
        }
    }

    private static void sweep(SpellCastContext context, Charge charge) {
        var caster = context.caster();
        Vec3 origin = caster.position();
        float power = (float) Math.clamp(context.progress() / GROUND_TICKS, 0, 1);
        var physical = damage(context.level(), ModDamageTypes.PHYSICAL, caster, origin, charge.offense);
        var fire = damage(context.level(), ModDamageTypes.FIRE, caster, origin, charge.offense);
        double scaledAttack = charge.attack * Release.sweepMultiplier(context.progress());
        for (LivingEntity target : targets(caster, origin)) {
            SpellDamage.hurt(target, physical, (float) (scaledAttack * 1.20), fire, (float) (scaledAttack * 0.80));
            context.level().sendParticles(ParticleTypes.DRAGON_BREATH,
                    target.getX(), target.getY() + target.getBbHeight() * 0.55, target.getZ(),
                    10, 0.30, 0.35, 0.30, 0.06);
        }
        releasePose(caster, SWEEP_POSE, 3, power);
        play(context.level(), origin, SoundEvents.PLAYER_ATTACK_SWEEP, 0.52f);
        play(context.level(), origin, SoundEvents.PLAYER_ATTACK_CRIT, 0.72f);
        play(context.level(), origin, SoundEvents.ENDER_DRAGON_FLAP, 0.66f);
        context.level().playSound(null, origin.x, origin.y, origin.z,
                SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 0.78f + 0.35f * power, 0.58f);
        context.level().sendParticles(ParticleTypes.DRAGON_BREATH, origin.x, origin.y + 0.75, origin.z,
                48 + Math.round(32 * power), 2.8, 0.35, 2.8, 0.18);
        context.level().sendParticles(ParticleTypes.REVERSE_PORTAL, origin.x, origin.y + 0.95, origin.z,
                26 + Math.round(18 * power), 2.4, 0.45, 2.4, 0.08);
    }

    private static void field(SpellCastContext context, Charge charge) {
        var caster = (ServerPlayer) context.caster();
        clearField(caster);
        Vec3 origin = caster.position();
        CompoundTag data = new CompoundTag();
        data.put("Offense", charge.offense.save());
        UUID field = SpellDomains.spawn(context.level(), ContentDomains.DRAGON_POWER, origin.add(0, -FIELD_RADIUS, 0),
                SpellVolume.cylinder(FIELD_RADIUS, 2 * FIELD_RADIUS), FIELD_TICKS,
                SpellRelations.DamageOrigin.capture(caster), data,
                new DomainVisual(FIELD_TEXTURE, 0x00FFFFFF, context.level().random.nextInt(), false));
        FIELDS.put(caster.getUUID(), new Field(context.level(), field));
        releasePose(caster, BURST_POSE, 4, 1f);
        context.level().sendParticles(ParticleTypes.DRAGON_BREATH, origin.x, origin.y + 0.8, origin.z,
                56, 2.6, 1.8, 2.6, 0.22);
        play(context.level(), origin, SoundEvents.WARDEN_SONIC_BOOM, 0.56f);
        context.level().playSound(null, origin.x, origin.y, origin.z,
                SoundEvents.ENDER_DRAGON_GROWL, SoundSource.PLAYERS, 1.25f, 0.68f);
        context.level().playSound(null, origin.x, origin.y, origin.z,
                SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.85f, 0.62f);
    }

    public static void clear(ServerPlayer player) {
        SpellPipeline.active(player).filter(context -> context.spell() instanceof DragonPowerSpell)
                .ifPresent(context -> SpellPipeline.end(context, CastEndReason.INTERRUPTED_CONDITION));
        clearField(player);
        player.removeData(WINGS);
    }

    static void clearField(ServerPlayer player) {
        Field field = FIELDS.remove(player.getUUID());
        if (field != null) SpellDomains.cancel(field.level, field.id);
    }

    static void forgetField(UUID owner, UUID id) {
        var field = FIELDS.get(owner);
        if (field != null && field.id.equals(id)) FIELDS.remove(owner);
    }

    static boolean ownsField(UUID owner, UUID id) {
        var field = FIELDS.get(owner);
        return field != null && field.id.equals(id);
    }

    private static List<LivingEntity> targets(LivingEntity caster, Vec3 origin) {
        return SpellArea.inSphere(caster.level(), origin, CHARGE_RADIUS, entity -> entity instanceof LivingEntity target
                && target != caster && target.isAlive() && !target.isSpectator() && !target.isInvulnerable()
                && !(target instanceof ArmorStand)
                && !(target instanceof Player player && player.isCreative())
                && target.isAttackable() && !SpellRelations.isAlly(caster, target)
                && SpellRelations.canDamage(caster, target)).stream().map(LivingEntity.class::cast).toList();
    }

    private static void pull(LivingEntity target, Vec3 origin) {
        Vec3 toward = new Vec3(origin.x - target.getX(), 0, origin.z - target.getZ());
        if (toward.lengthSqr() <= 1) return;
        Vec3 direction = toward.normalize();
        double impulse = Math.clamp(0.30 - target.getDeltaMovement().dot(direction), 0, 0.04);
        if (impulse <= 0) return;
        target.setDeltaMovement(target.getDeltaMovement().add(direction.scale(impulse)));
        target.hurtMarked = true;
    }

    private static void attachDrag(LivingEntity target) {
        if (DRAG_COUNTS.merge(target, 1, Integer::sum) == 1) {
            var speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) {
                speed.addTransientModifier(
                        new AttributeModifier(DRAG, -0.35, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
        }
    }

    private static void detachDrag(LivingEntity target) {
        Integer count = DRAG_COUNTS.computeIfPresent(target, (entity, active) -> active > 1 ? active - 1 : null);
        if (count == null) {
            var speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
            if (speed != null) speed.removeModifier(DRAG);
        }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, path); }

    private static boolean airborne(SpellCastContext context) { return context.data().getBoolean("Airborne"); }
    public static WingState wingState(LivingEntity entity) {
        WingState state = entity.getExistingDataOrNull(WINGS);
        return state == null ? WingState.NONE : state;
    }

    private static void setWings(LivingEntity caster, int phase, float power) {
        caster.setData(WINGS, new WingState(phase, caster.level().getGameTime(), caster.position(),
                caster.getYRot(), Math.clamp(power, 0f, 1f)));
    }

    public record WingState(int phase, long started, Vec3 origin, float yaw, float power) {
        private static final WingState NONE = new WingState(0, 0, Vec3.ZERO, 0f, 0f);

        public boolean charging() { return phase == 1 || phase == 2; }

        public float airMovementScale() {
            return charging() ? (float) (1 - CAST_MOVEMENT_SLOW) : 1f;
        }
    }

    private static void releasePose(LivingEntity caster, ResourceLocation pose, int phase, float power) {
        setWings(caster, phase, power);
        PlayerAnimations.play(caster, pose);
    }

    private static void play(ServerLevel level, Vec3 pos, net.minecraft.sounds.SoundEvent sound, float pitch) {
        level.playSound(null, pos.x, pos.y, pos.z, sound, SoundSource.PLAYERS, 1.1f, pitch);
    }

    public static boolean preservesDamageType(DamageSource source) { return source instanceof PowerDamage; }

    static void pulse(LivingEntity target, DamageSource source, float amount) {
        Vec3 velocity = target.getDeltaMovement();
        boolean impulse = target.hasImpulse;
        boolean hurtMarked = target.hurtMarked;
        try {
            SpellDamage.hurt(target, source, amount, SpellDamage.Invulnerability.IGNORE);
        } finally {
            target.setDeltaMovement(velocity);
            target.hasImpulse = impulse;
            target.hurtMarked = hurtMarked;
        }
    }

    static DamageSource damage(ServerLevel level, ResourceKey<DamageType> type, LivingEntity caster,
                               Vec3 origin, OffensiveSnapshot offense) {
        return new PowerDamage(level, type, caster, origin, offense);
    }

    private static final class PowerDamage extends ClassifiedDamageSource implements OffensiveSnapshotSource {
        private final OffensiveSnapshot offense;

        private PowerDamage(ServerLevel level, ResourceKey<DamageType> type, LivingEntity caster, Vec3 origin,
                            OffensiveSnapshot offense) {
            super(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(type),
                    null, caster, origin, null);
            this.offense = offense;
        }

        @Override public OffensiveSnapshot offensiveSnapshot() { return offense; }
    }

    private static final class Charge {
        final OffensiveSnapshot offense;
        final double attack;
        Set<LivingEntity> pulled = Set.of();

        Charge(LivingEntity caster) {
            offense = OffensiveSnapshot.capture(caster);
            attack = caster.getAttributeValue(Attributes.ATTACK_DAMAGE);
        }
    }

    private record Field(ServerLevel level, UUID id) {}
}
