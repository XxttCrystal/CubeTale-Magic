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

/** Server-authoritative dash endpoints, sent before moving the caster. Visual only, without client movement. */
public record GaleLightningPayload(int entityId, Vec3 from, Vec3 to, int seed) implements CustomPacketPayload {
    public static final Type<GaleLightningPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "gale_lightning"));
    private static final StreamCodec<RegistryFriendlyByteBuf, Vec3> VEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);
    public static final StreamCodec<RegistryFriendlyByteBuf, GaleLightningPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, GaleLightningPayload::entityId, VEC, GaleLightningPayload::from,
            VEC, GaleLightningPayload::to, ByteBufCodecs.INT, GaleLightningPayload::seed, GaleLightningPayload::new);

    @Override public Type<GaleLightningPayload> type() { return TYPE; }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToClient(TYPE, CODEC,
                (payload, context) -> context.enqueueWork(() ->
                        com.xxttcrystal.cube_magic_content.client.GaleLightningEffects.add(payload))));
    }
}
