package com.xxttcrystal.cube_magic_content.network;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Server-authoritative Blade Assassination VFX trigger for the casting three-claw swipe and per-hit triple rend marks. */
public record BladeAssassinationPayload(int kind, Vec3 origin, float pitch, float yaw, int lane, int casterId, int seed)
        implements CustomPacketPayload {
    public static final int KIND_CAST = 0;
    public static final int KIND_HIT = 1;

    public static final Type<BladeAssassinationPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "blade_assassination_vfx"));
    public static final StreamCodec<RegistryFriendlyByteBuf, BladeAssassinationPayload> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeVarInt(payload.kind);
                buf.writeDouble(payload.origin.x);
                buf.writeDouble(payload.origin.y);
                buf.writeDouble(payload.origin.z);
                buf.writeFloat(payload.pitch);
                buf.writeFloat(payload.yaw);
                buf.writeVarInt(payload.lane);
                buf.writeVarInt(payload.casterId);
                buf.writeInt(payload.seed);
            },
            buf -> new BladeAssassinationPayload(
                    buf.readVarInt(),
                    new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()),
                    buf.readFloat(),
                    buf.readFloat(),
                    buf.readVarInt(),
                    buf.readVarInt(),
                    buf.readInt()
            ));

    @Override public Type<BladeAssassinationPayload> type() { return TYPE; }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToClient(TYPE, CODEC,
                (payload, context) -> context.enqueueWork(() ->
                        com.xxttcrystal.cube_magic_content.client.BladeAssassinationEffects.add(payload))));
    }
}
