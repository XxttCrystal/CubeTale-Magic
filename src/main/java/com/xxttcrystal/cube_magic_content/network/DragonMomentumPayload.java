package com.xxttcrystal.cube_magic_content.network;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Server-authoritative Dragon Momentum VFX trigger for blink warp trails and dash-slash arcs. */
public record DragonMomentumPayload(int kind, Vec3 start, Vec3 end, int casterId, int seed, int hits)
        implements CustomPacketPayload {
    public static final int KIND_BLINK = 0;
    public static final int KIND_DASH_SLASH = 1;

    public static final Type<DragonMomentumPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "dragon_momentum_vfx"));
    private static final StreamCodec<RegistryFriendlyByteBuf, Vec3> VEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);
    public static final StreamCodec<RegistryFriendlyByteBuf, DragonMomentumPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, DragonMomentumPayload::kind,
            VEC, DragonMomentumPayload::start,
            VEC, DragonMomentumPayload::end,
            ByteBufCodecs.VAR_INT, DragonMomentumPayload::casterId,
            ByteBufCodecs.INT, DragonMomentumPayload::seed,
            ByteBufCodecs.VAR_INT, DragonMomentumPayload::hits,
            DragonMomentumPayload::new);

    @Override public Type<DragonMomentumPayload> type() { return TYPE; }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToClient(TYPE, CODEC,
                (payload, context) -> context.enqueueWork(() ->
                        com.xxttcrystal.cube_magic_content.client.DragonMomentumEffects.add(payload))));
    }
}
