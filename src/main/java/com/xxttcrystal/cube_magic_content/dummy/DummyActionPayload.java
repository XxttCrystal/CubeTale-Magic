package com.xxttcrystal.cube_magic_content.dummy;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_tale_magic_lib.api.player.PlayerGameplayPayloadEvent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client to server: one edit of the training dummy whose menu the player has open. The server accepts it only for
 * that menu's living dummy within use distance, and validates every value itself.
 */
public record DummyActionPayload(int entityId, String action, CompoundTag data) implements CustomPacketPayload {
    public static final Type<DummyActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "dummy_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DummyActionPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, DummyActionPayload::entityId, ByteBufCodecs.stringUtf8(32), DummyActionPayload::action,
            ByteBufCodecs.COMPOUND_TAG, DummyActionPayload::data, DummyActionPayload::new);

    @Override
    public Type<DummyActionPayload> type() { return TYPE; }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterPayloadHandlersEvent event) -> {
            var registrar = event.registrar("1");
            registrar.playToServer(TYPE, CODEC, DummyActionPayload::handle);
            registrar.playToClient(DummySyncPayload.TYPE, DummySyncPayload.CODEC, (payload, context) ->
                    context.enqueueWork(() -> com.xxttcrystal.cube_magic_content.client.dummy.DummyClient.receive(payload)));
        });
    }

    private static void handle(DummyActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player) || !PlayerGameplayPayloadEvent.allows(player, payload)) return;
            if (!(player.containerMenu instanceof DummyMenu menu) || menu.dummy() == null) return;
            TrainingDummy dummy = menu.dummy();
            if (dummy.getId() != payload.entityId() || !menu.stillValid(player)) return;
            dummy.handleAction(player, payload.action(), payload.data());
        });
    }
}
