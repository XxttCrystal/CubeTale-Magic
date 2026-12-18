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

/** Server-authoritative Dragon Roar burst trigger for client 3D ribbons, sonic arcs, void arcs and particles. */
public record DragonRoarPayload(Vec3 origin, Vec3 forward, int seed, float scale) implements CustomPacketPayload {
    public static final Type<DragonRoarPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "dragon_roar_vfx"));
    private static final StreamCodec<RegistryFriendlyByteBuf, Vec3> VEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new);
    public static final StreamCodec<RegistryFriendlyByteBuf, DragonRoarPayload> CODEC = StreamCodec.composite(
            VEC, DragonRoarPayload::origin, VEC, DragonRoarPayload::forward,
            ByteBufCodecs.INT, DragonRoarPayload::seed, ByteBufCodecs.FLOAT, DragonRoarPayload::scale,
            DragonRoarPayload::new);

    @Override public Type<DragonRoarPayload> type() { return TYPE; }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToClient(TYPE, CODEC,
                (payload, context) -> context.enqueueWork(() ->
                        com.xxttcrystal.cube_magic_content.client.DragonRoarEffects.add(payload))));
    }
}
