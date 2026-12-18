package com.xxttcrystal.cube_magic_content.client.dummy;

import com.google.gson.GsonBuilder;
import com.mojang.serialization.JsonOps;
import com.xxttcrystal.cube_magic_content.dummy.DummyActionPayload;
import com.xxttcrystal.cube_magic_content.dummy.DummySyncPayload;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client mirror of the open training dummy menu's report and attributes, and the report export. */
public final class DummyClient {
    static CompoundTag summary = new CompoundTag(), attributes = new CompoundTag(), page = new CompoundTag();
    static int entityId = -1;

    private DummyClient() {}

    /** The latest report/config sync of the open menu; empty before the first one arrives. */
    public static CompoundTag summary() { return summary; }

    static void open(int id) {
        if (id != entityId) {
            summary = new CompoundTag();
            attributes = new CompoundTag();
            page = new CompoundTag();
        }
        entityId = id;
    }

    static void send(String action, CompoundTag data) {
        PacketDistributor.sendToServer(new DummyActionPayload(entityId, action, data));
    }

    static void send(String action) { send(action, new CompoundTag()); }

    public static void receive(DummySyncPayload payload) {
        if (payload.entityId() != entityId) return;
        switch (payload.kind()) {
            case DummySyncPayload.SUMMARY -> summary = payload.data();
            case DummySyncPayload.ATTRIBUTES -> attributes = payload.data();
            case DummySyncPayload.PAGE -> page = payload.data();
            case DummySyncPayload.EXPORT -> export(payload.data());
            default -> {}
        }
    }

    /** Writes the full report as JSON under the game directory and links it in chat. */
    private static void export(CompoundTag report) {
        Minecraft minecraft = Minecraft.getInstance();
        try {
            Path dir = minecraft.gameDirectory.toPath().resolve("cube_magic_content").resolve("dummy_reports");
            Files.createDirectories(dir);
            Path file = dir.resolve("report-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".json");
            String json = new GsonBuilder().setPrettyPrinting().create()
                    .toJson(NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, report));
            Files.writeString(file, json, StandardCharsets.UTF_8);
            if (minecraft.player != null) minecraft.player.displayClientMessage(Component.translatable(
                    "gui.cube_magic_content.dummy.exported", Component.literal(file.getFileName().toString())
                            .withStyle(s -> s.withUnderlined(true).withColor(ChatFormatting.GREEN)
                                    .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, file.toAbsolutePath().toString())))), false);
        } catch (Exception e) {
            if (minecraft.player != null) minecraft.player.displayClientMessage(
                    Component.translatable("gui.cube_magic_content.dummy.export_failed", e.getMessage()).withStyle(ChatFormatting.RED), false);
        }
    }
}
