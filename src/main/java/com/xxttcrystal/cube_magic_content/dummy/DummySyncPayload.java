package com.xxttcrystal.cube_magic_content.dummy;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: report summary, attribute rows, a detail page or the full export of an open dummy menu. */
public record DummySyncPayload(int entityId, int kind, CompoundTag data) implements CustomPacketPayload {
    public static final int SUMMARY = 0, ATTRIBUTES = 1, PAGE = 2, EXPORT = 3, PAGE_SIZE = 50;
    public static final Type<DummySyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, "dummy_sync"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DummySyncPayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, DummySyncPayload::entityId, ByteBufCodecs.VAR_INT, DummySyncPayload::kind,
            ByteBufCodecs.TRUSTED_COMPOUND_TAG, DummySyncPayload::data, DummySyncPayload::new);

    @Override
    public Type<DummySyncPayload> type() { return TYPE; }
}
