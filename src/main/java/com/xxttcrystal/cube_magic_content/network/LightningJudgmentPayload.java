package com.xxttcrystal.cube_magic_content.network;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** One bounded, visual-only strike. No vanilla lightning entity or extra damage/fire is created. */
public record LightningJudgmentPayload(Vec3 top, Vec3 end, int seed) implements CustomPacketPayload {
    public static final Type<LightningJudgmentPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            CubeMagicContent.MOD_ID, "lightning_judgment"));
    public static final StreamCodec<RegistryFriendlyByteBuf, LightningJudgmentPayload> CODEC = StreamCodec.of(
            (buf, value) -> { buf.writeVec3(value.top); buf.writeVec3(value.end); buf.writeInt(value.seed); },
            buf -> new LightningJudgmentPayload(buf.readVec3(), buf.readVec3(), buf.readInt()));
    @Override public Type<LightningJudgmentPayload> type() { return TYPE; }
    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent event) -> event.registrar("1").playToClient(TYPE, CODEC,
                (payload, context) -> context.enqueueWork(() ->
                        com.xxttcrystal.cube_magic_content.client.LightningJudgmentEffects.add(payload))));
    }
}
