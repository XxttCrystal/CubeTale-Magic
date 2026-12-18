package com.xxttcrystal.cube_magic_content.network;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** 奔雷连拳 punch effect: thin current strands from the fist to each end point. Server to client, visual only. */
public record ThunderFistPayload(int entityId, Vec3 from, List<Vec3> ends, int seed) implements CustomPacketPayload {
    public static final Type<ThunderFistPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "thunder_fist"));
    private static final StreamCodec<RegistryFriendlyByteBuf, Vec3> VEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);
    public static final StreamCodec<RegistryFriendlyByteBuf, ThunderFistPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ThunderFistPayload::entityId, VEC, ThunderFistPayload::from,
            VEC.apply(ByteBufCodecs.list(16)), ThunderFistPayload::ends, ByteBufCodecs.INT, ThunderFistPayload::seed,
            ThunderFistPayload::new);

    @Override
    public Type<ThunderFistPayload> type() { return TYPE; }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToClient(TYPE, CODEC,
                (payload, context) -> context.enqueueWork(() ->
                        com.xxttcrystal.cube_magic_content.client.ThunderFistEffects.add(payload))));
    }
}
