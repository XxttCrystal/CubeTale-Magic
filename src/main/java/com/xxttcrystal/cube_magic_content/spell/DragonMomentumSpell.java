package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.network.DragonMomentumPayload;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import com.xxttcrystal.cube_tale_magic_lib.api.animation.PlayerAnimations;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.ClassifiedDamageSource;
import com.xxttcrystal.cube_tale_magic_lib.api.damage.DamageClassification;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwave;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.Shockwaves;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastFailure;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastMode;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastResult;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CastSource;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.CharacterSkills;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.Spell;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellArea;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCastContext;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellDamage;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellMovement;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellTarget;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellProperties;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellRelations;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetRule;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.TargetingSpec;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.event.SpellChainEndEvent;
import com.xxttcrystal.cube_tale_magic_lib.registry.DamageBranches;
import com.xxttcrystal.cube_tale_magic_lib.registry.ElementTypes;
import com.xxttcrystal.cube_tale_magic_lib.registry.ModDamageTypes;
import java.util.Comparator;
import java.util.Optional;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityInvulnerabilityCheckEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class DragonMomentumSpell extends Spell {
    public static final ResourceLocation MARK_ANIMATION = ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "dragon_momentum_mark");
    public static final ResourceLocation BLINK_ANIMATION = ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "dragon_momentum_blink");
    public static final ResourceLocation DASH_ANIMATION = ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "dragon_momentum_dash");
    public static final int WINDOW_TICKS = 140;
    private static final double MARK_RANGE = 16;
    private static final double DASH_RANGE = 9;
    private static final double LOOK_RANGE = 5;
    private static final int PROTECTION_TICKS = 20;
    private static final double MIN_TRAVEL_SQUARED = 1e-8;
    private static final Shockwave DEPART_WAVE = Shockwave.builder().inward(1.55f, 0.2f).duration(7)
            .width(0.26f).color(0xC86AFF, 0x3D0F6E).alpha(0.88f, 0).pixel(8).additive().build();
    private static final Shockwave ARRIVE_WAVE = Shockwave.builder().outward(0.32f, 2.35f).duration(9)
            .width(0.30f).color(0xFBE8FF, 0x8F35D6).alpha(0.92f, 0).pixel(8).additive().build();
    private static final Shockwave SLASH_WAVE = Shockwave.builder().outward(0.45f, 3.15f).duration(10)
            .width(0.34f).color(0xFFF0FF, 0x9B3CE0).alpha(0.95f, 0).pixel(10).additive().build();
    private static final StreamCodec<RegistryFriendlyByteBuf, Vec3> POINT_CODEC = StreamCodec.of(
            (buf, point) -> { buf.writeDouble(point.x); buf.writeDouble(point.y); buf.writeDouble(point.z); },
            buf -> new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()));
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(
            NeoForgeRegistries.Keys.ATTACHMENT_TYPES, CubeMagicContent.MOD_ID);
    private static final DeferredHolder<AttachmentType<?>, AttachmentType<Optional<Vec3>>> MARK = ATTACHMENTS.register(
            "dragon_momentum_mark", () -> AttachmentType.builder(() -> Optional.<Vec3>empty())
                    .sync((holder, viewer) -> holder == viewer, ByteBufCodecs.optional(POINT_CODEC)).build());
    private static final DeferredHolder<AttachmentType<?>, AttachmentType<Long>> PROTECTED_UNTIL = ATTACHMENTS.register(
            "dragon_momentum_protected_until", () -> AttachmentType.builder(() -> 0L)
                    .sync(ByteBufCodecs.VAR_LONG).build());

    public DragonMomentumSpell() {
        super(SpellProperties.builder(CastMode.INSTANT).cooldown(360).manaCost(0)
                .primaryElement(ElementTypes.DARK.getKey()).noBook().build());
    }

    public static void register(IEventBus bus) {
        ATTACHMENTS.register(bus);
        NeoForge.EVENT_BUS.addListener(DragonMomentumSpell::chainEnded);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, DragonMomentumSpell::protect);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) clear(player);
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (LivingDeathEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player) clear(player);
        });
    }

    @Override public boolean characterSkill() { return true; }
    @Override public boolean interruptsCasting() { return true; }
    @Override public TargetRule targetRule() { return TargetRule.SELF; }

    @Override
    public CastResult checkPreCast(SpellCastContext context) {
        if (!(context.caster() instanceof ServerPlayer player) || context.chain() == null)
            return CastResult.fail(CastFailure.INVALID_CASTER);
        int segment = context.chain().segment();
        if (segment == 0) {
            Vec3 ground = SpellMovement.aimedGround(player, context.aimDirection(), MARK_RANGE);
            if (ground == null) return CastResult.fail(CastFailure.NO_GROUND);
            context.setTarget(new SpellTarget.PositionTarget(ground));
        } else {
            Optional<Vec3> mark = validMark(player);
            if (mark.isEmpty()) {
                if (segment == 1) return CastResult.fail(CastFailure.NO_GROUND, message("invalid_mark"));
                if (dashPath(player).distance() < 1e-4) return CastResult.fail(CastFailure.SPELL_REJECTED, message("blocked"));
            }
        }
        return CastResult.success();
    }

    @Override
    public void onResolve(SpellCastContext context) {
        ServerPlayer player = (ServerPlayer) context.caster();
        int segment = context.chain().segment();
        if (segment == 0) {
            var point = context.target().position(player.level()).orElseThrow();
            setMark(player, point, "placed");
            PlayerAnimations.play(player, MARK_ANIMATION);
            return;
        }
        var mark = validMark(player);
        if (mark.isPresent()) {
            Vec3 back = segment == 1 ? SpellMovement.groundBelow(player, player.position(), MARK_RANGE) : null;
            move(player, mark.get());
            if (back == null) clearMark(player);
            else setMark(player, back, "return_mark");
        } else if (segment == 2) {
            dash(player);
        }
    }

    @Override
    public boolean canInterleave(SpellCastContext other, int segments) {
        return (segments == 1 || segments == 2) && other.source() == CastSource.PLAYER
                && (other.spell() == ContentSpells.DRAGON_ROAR.get() || other.spell() == ContentSpells.BLADE_ASSASSINATION.get()
                    || other.spell() == ContentSpells.DRAGON_POWER.get())
                && other.caster() instanceof ServerPlayer player
                && CharacterSkills.canUse(player, this) && marker(player).isPresent();
    }

    @Override
    public boolean onInterleavedResolve(SpellCastContext other, int segments) {
        ServerPlayer player = (ServerPlayer) other.caster();
        var mark = validMark(player);
        if (mark.isEmpty()) return false;
        move(player, mark.get());
        clearMark(player);
        player.displayClientMessage(message("consumed"), true);
        return segments == 1;
    }

    public static Optional<Vec3> marker(Player player) {
        var mark = player.getExistingDataOrNull(MARK);
        return mark == null ? Optional.empty() : mark;
    }

    public static boolean isProtected(Player player) {
        Long until = player.getExistingDataOrNull(PROTECTED_UNTIL);
        return until != null && player.level().getGameTime() < until;
    }

    private static Optional<Vec3> validMark(ServerPlayer player) {
        var mark = marker(player);
        if (mark.isPresent() && !SpellMovement.canStandAt(player, mark.get())) {
            clearMark(player);
            return Optional.empty();
        }
        return mark;
    }

    private static void setMark(ServerPlayer player, Vec3 point, String hint) {
        player.setData(MARK, Optional.of(point));
        player.displayClientMessage(message(hint), true);
    }

    private static void chainEnded(SpellChainEndEvent event) {
        if (event.chain().value() == ContentSpells.DRAGON_MOMENTUM_CHAIN.get()
                && event.caster() instanceof ServerPlayer player) clearMark(player);
    }

    private static void clearMark(ServerPlayer player) {
        if (player.hasData(MARK)) player.removeData(MARK);
    }

    public static void clear(ServerPlayer player) {
        clearMark(player);
        if (player.hasData(PROTECTED_UNTIL)) player.removeData(PROTECTED_UNTIL);
    }

    private static Component message(String key) {
        return Component.translatable("message.cube_magic_content.dragon_momentum." + key);
    }

    private static void protect(EntityInvulnerabilityCheckEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                || DamageClassification.usesForcedDamageRules(event.getSource())) return;
        Long until = player.getExistingDataOrNull(PROTECTED_UNTIL);
        if (until != null && player.level().getGameTime() < until) event.setInvulnerable(true);
    }

    private static SpellMovement.Path dashPath(ServerPlayer player) {
        return SpellMovement.traceStanding(player, Vec3.directionFromRotation(0, player.getYRot()), DASH_RANGE);
    }

    private static void dash(ServerPlayer player) {
        var path = dashPath(player);
        if (path.distance() < 1e-4) return;
        var victims = SpellArea.inSweep(player, path.start(), path.end(), 0.55,
                TargetingSpec.LIVING_OTHERS.and((caster, target) -> !SpellRelations.isAlly(caster, target)
                        && SpellRelations.canDamage(caster, target)));
        var source = new SlashSource(player, path.start());
        float damage = (float) Math.min(Float.MAX_VALUE, player.getAttributeValue(Attributes.ATTACK_DAMAGE) * 1.35);
        Vec3 delta = path.end().subtract(path.start());
        var clearVictims = victims.stream().filter(victim -> {
            var centre = victim.getBoundingBox().getCenter();
            // The attack's reach cannot extend through the walls that stop the dash body.
            double fraction = Mth.clamp(centre.subtract(path.start()).dot(delta) / delta.lengthSqr(), 0, 1);
            Vec3 from = path.start().add(delta.scale(fraction));
            from = new Vec3(from.x, Mth.clamp(centre.y, from.y + 0.05, from.y + player.getBbHeight() - 0.05), from.z);
            return player.level().clip(new ClipContext(from, centre, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS;
        }).toList();
        move(player, path.end(), DragonMomentumPayload.KIND_DASH_SLASH, clearVictims.size());
        var level = player.serverLevel();
        for (var victim : clearVictims) {
            SpellDamage.hurt(victim, source, damage);
            Vec3 hitPos = victim.getBoundingBox().getCenter();
            level.sendParticles(ParticleTypes.CRIT, hitPos.x, hitPos.y, hitPos.z, 10, 0.25, 0.3, 0.25, 0.18);
            level.sendParticles(ParticleTypes.DRAGON_BREATH, hitPos.x, hitPos.y, hitPos.z, 8, 0.25, 0.25, 0.25, 0.06);
        }
        if (!clearVictims.isEmpty()) {
            level.playSound(null, path.end().x, path.end().y + 0.8, path.end().z,
                    SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.PLAYERS, 1.0f, 0.82f);
        }
    }

    private static void move(ServerPlayer player, Vec3 destination) {
        move(player, destination, DragonMomentumPayload.KIND_BLINK, 0);
    }

    private static void move(ServerPlayer player, Vec3 destination, int vfxKind, int hits) {
        Vec3 departure = player.position();

        var level = player.serverLevel();
        var nearest = level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                        new net.minecraft.world.phys.AABB(destination, destination).inflate(LOOK_RANGE),
                        candidate -> candidate != player && candidate.position().distanceToSqr(destination) <= LOOK_RANGE * LOOK_RANGE
                                && LightningJudgmentSpell.canTarget(player, candidate) && !SpellRelations.isAlly(player, candidate)
                                && SpellRelations.canDamage(player, candidate))
                .stream().min(Comparator.comparingDouble((net.minecraft.world.entity.LivingEntity candidate) -> candidate.position().distanceToSqr(destination))
                        .thenComparingInt(net.minecraft.world.entity.Entity::getId));
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        if (nearest.isPresent()) {
            Vec3 look = nearest.get().getEyePosition().subtract(destination.add(0, player.getEyeHeight(), 0));
            double horizontal = look.horizontalDistance();
            if (look.lengthSqr() > MIN_TRAVEL_SQUARED) {
                if (horizontal > 1e-4) yaw = Mth.wrapDegrees((float) Math.toDegrees(Math.atan2(look.z, look.x)) - 90);
                pitch = Mth.wrapDegrees((float) -Math.toDegrees(Math.atan2(look.y, horizontal)));
            }
        }
        if (departure.distanceToSqr(destination) < MIN_TRAVEL_SQUARED) {
            if (nearest.isPresent()) {
                player.connection.teleport(departure.x, departure.y, departure.z, yaw, pitch);
                player.setYHeadRot(yaw);
            }
            return;
        }
        player.stopRiding();
        if (player.isFallFlying()) player.stopFallFlying();
        player.connection.teleport(destination.x, destination.y, destination.z, yaw, pitch);
        player.setYHeadRot(yaw);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
        player.setData(PROTECTED_UNTIL, level.getGameTime() + PROTECTION_TICKS);

        int seed = level.random.nextInt();
        PacketDistributor.sendToPlayersNear(level, null,
                (departure.x + destination.x) * 0.5, (departure.y + destination.y) * 0.5, (departure.z + destination.z) * 0.5,
                64, new DragonMomentumPayload(vfxKind, departure, destination, player.getId(), seed, hits));

        if (vfxKind == DragonMomentumPayload.KIND_DASH_SLASH) {
            PlayerAnimations.play(player, DASH_ANIMATION);
            Shockwaves.spawn(level, destination.add(0, 0.12, 0), SLASH_WAVE);
            level.playSound(null, departure.x, departure.y + 0.8, departure.z,
                    SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 0.85f, 1.35f);
            level.playSound(null, destination.x, destination.y + 0.8, destination.z,
                    SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, 1.05f, 0.72f);
            level.playSound(null, destination.x, destination.y + 0.8, destination.z,
                    SoundEvents.TRIDENT_RIPTIDE_2.value(), SoundSource.PLAYERS, 0.72f, 1.25f);
        } else {
            PlayerAnimations.play(player, BLINK_ANIMATION);
            Shockwaves.spawn(level, departure.add(0, 0.1, 0), DEPART_WAVE);
            Shockwaves.spawn(level, destination.add(0, 0.1, 0), ARRIVE_WAVE);
            level.playSound(null, departure.x, departure.y + 0.8, departure.z,
                    SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.85f, 0.76f);
            level.playSound(null, destination.x, destination.y + 0.8, destination.z,
                    SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.95f, 1.08f);
            level.playSound(null, destination.x, destination.y + 0.8, destination.z,
                    SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.PLAYERS, 0.65f, 0.68f);
        }
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, departure.x, departure.y + 0.8, departure.z,
                16, 0.28, 0.42, 0.28, 0.10);
        level.sendParticles(ParticleTypes.DRAGON_BREATH, destination.x, destination.y + 0.75, destination.z,
                16, 0.30, 0.38, 0.30, 0.05);
    }

    public static boolean isSlash(DamageSource source) { return source instanceof SlashSource; }

    private static final class SlashSource extends ClassifiedDamageSource {
        private SlashSource(ServerPlayer player, Vec3 position) {
            super(player.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ModDamageTypes.PHYSICAL),
                    player, player, position, DamageBranches.PHYSICAL.getKey());
        }
    }
}
