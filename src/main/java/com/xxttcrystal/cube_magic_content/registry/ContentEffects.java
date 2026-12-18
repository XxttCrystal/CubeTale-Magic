package com.xxttcrystal.cube_magic_content.registry;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.effect.WindPressureEffect;
import com.xxttcrystal.cube_tale_magic_lib.effect.BleedingEffect;
import com.xxttcrystal.cube_magic_content.effect.GaleAccelerationEffect;
import com.xxttcrystal.cube_magic_content.effect.WetEffect;
import com.xxttcrystal.cube_magic_content.effect.FireDomainAuraEffect;
import com.xxttcrystal.cube_magic_content.effect.AirborneEffect;
import com.xxttcrystal.cube_tale_magic_lib.api.effect.ActionRestrictions;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public final class ContentEffects {
    private static final int MASK_STUN = 1;
    private static final int MASK_DRAGON_FEAR = 2;
    private static final int MASK_AIRBORNE = 4;

    public static final DeferredRegister<MobEffect> EFFECTS =
            DeferredRegister.create(Registries.MOB_EFFECT, CubeMagicContent.MOD_ID);
    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, CubeMagicContent.MOD_ID);
    private static final DeferredHolder<AttachmentType<?>, AttachmentType<Integer>> VISUAL_STATUS_MASK =
            ATTACHMENTS.register("visual_status_mask", () ->
                    AttachmentType.builder(() -> 0).sync(ByteBufCodecs.VAR_INT).build());
    public static final DeferredHolder<MobEffect, WindPressureEffect> WIND_PRESSURE =
            EFFECTS.register("wind_pressure", WindPressureEffect::new);
    public static final DeferredHolder<MobEffect, GaleAccelerationEffect> GALE_ACCELERATION =
            EFFECTS.register("gale_acceleration", GaleAccelerationEffect::new);
    public static final DeferredHolder<MobEffect, WetEffect> WET =
            EFFECTS.register("wet", WetEffect::new);
    public static final DeferredHolder<MobEffect, FireDomainAuraEffect> FIRE_DOMAIN_AURA =
            EFFECTS.register("fire_domain_aura", FireDomainAuraEffect::new);

    public static final DeferredHolder<MobEffect, BleedingEffect> BLEEDING =
            BleedingEffect.EFFECT;

    public static final DeferredHolder<MobEffect, com.xxttcrystal.cube_magic_content.effect.StunEffect> STUN =
            EFFECTS.register("stun", com.xxttcrystal.cube_magic_content.effect.StunEffect::new);
    public static final DeferredHolder<MobEffect, com.xxttcrystal.cube_magic_content.effect.DragonFearEffect> DRAGON_FEAR =
            EFFECTS.register("dragon_fear", com.xxttcrystal.cube_magic_content.effect.DragonFearEffect::new);

    public static final DeferredHolder<MobEffect, AirborneEffect> AIRBORNE =
            EFFECTS.register("airborne", AirborneEffect::new);

    private ContentEffects() {}

    public static void register(IEventBus modBus) {
        com.xxttcrystal.cube_tale_magic_lib.api.effect.ForcedEffects.registerImmunity(
                (entity, effect) -> ActionRestrictions.controlImmune(entity) && isControl(effect.getEffect()));
        EFFECTS.register(modBus);
        ATTACHMENTS.register(modBus);
        com.xxttcrystal.cube_tale_magic_lib.api.effect.ActionRestrictions.register(
                entity -> entity.hasEffect(STUN), entity -> entity.hasEffect(DRAGON_FEAR) ? 0.5 : 1);
        NeoForge.EVENT_BUS.addListener((MobEffectEvent.Applicable event) -> {
            if (ActionRestrictions.controlImmune(event.getEntity()) && isControl(event.getEffectInstance().getEffect()))
                event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        });
        NeoForge.EVENT_BUS.addListener(WetEffect::transformFireDamage);
        NeoForge.EVENT_BUS.addListener((MobEffectEvent.Added event) -> syncStatusMask(event.getEntity(), event.getEffectInstance().getEffect(), true));
        NeoForge.EVENT_BUS.addListener((MobEffectEvent.Expired event) -> {
            if (event.getEffectInstance() != null) syncStatusMask(event.getEntity(), event.getEffectInstance().getEffect(), false);
        });
        NeoForge.EVENT_BUS.addListener((MobEffectEvent.Remove event) -> syncStatusMask(event.getEntity(), event.getEffect(), false));
    }

    public static void clearControls(LivingEntity entity) {
        for (var effect : java.util.List.copyOf(entity.getActiveEffects())) {
            if (isControl(effect.getEffect())) entity.removeEffect(effect.getEffect());
        }
    }

    private static boolean isControl(Holder<MobEffect> effect) {
        return effect.is(com.xxttcrystal.cube_tale_magic_lib.effect.Paralysis.EFFECT) || effect.is(com.xxttcrystal.cube_tale_magic_lib.effect.ExtremeSlowness.EFFECT) || effect.is(STUN) || effect.is(DRAGON_FEAR) || effect.is(WIND_PRESSURE) || effect.is(MobEffects.MOVEMENT_SLOWDOWN);
    }

    public static boolean hasSyncedStun(LivingEntity entity) {
        if (ActionRestrictions.controlImmune(entity)) return false;
        if (entity.hasEffect(STUN)) return true;
        Integer mask = entity.getExistingDataOrNull(VISUAL_STATUS_MASK);
        return mask != null && (mask & MASK_STUN) != 0;
    }

    public static boolean hasSyncedDragonFear(LivingEntity entity) {
        if (ActionRestrictions.controlImmune(entity)) return false;
        if (entity.hasEffect(DRAGON_FEAR)) return true;
        Integer mask = entity.getExistingDataOrNull(VISUAL_STATUS_MASK);
        return mask != null && (mask & MASK_DRAGON_FEAR) != 0;
    }

    public static boolean hasSyncedAirborne(LivingEntity entity) {
        if (entity.hasEffect(AIRBORNE)) return true;
        Integer mask = entity.getExistingDataOrNull(VISUAL_STATUS_MASK);
        return mask != null && (mask & MASK_AIRBORNE) != 0;
    }

    private static void syncStatusMask(LivingEntity entity, net.minecraft.core.Holder<MobEffect> effect, boolean present) {
        if (entity.level().isClientSide) return;
        int bit = effect.is(STUN) ? MASK_STUN : effect.is(DRAGON_FEAR) ? MASK_DRAGON_FEAR : effect.is(AIRBORNE) ? MASK_AIRBORNE : 0;
        if (bit == 0) return;
        Integer existing = entity.getExistingDataOrNull(VISUAL_STATUS_MASK);
        int current = existing == null ? 0 : existing;
        int next = present ? (current | bit) : (current & ~bit);
        if (next == current) return;
        if (next == 0) entity.removeData(VISUAL_STATUS_MASK);
        else entity.setData(VISUAL_STATUS_MASK, next);
    }
}
