package com.xxttcrystal.cube_magic_content.client.dummy;

import com.xxttcrystal.cube_magic_content.dummy.DummyConfig;
import com.xxttcrystal.cube_magic_content.dummy.DummyMenu;
import com.xxttcrystal.cube_magic_content.dummy.DummySyncPayload;
import com.xxttcrystal.cube_tale_magic_lib.combat.display.DamageNumberStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import org.lwjgl.glfw.GLFW;

/**
 * Training dummy screen in the vanilla container style. Tabs: report, attributes, equipment (real slots plus the
 * player inventory), effects and settings with presets. Every edit is a request; the server validates it and the
 * shown values come back through {@link DummyClient}.
 */
public class DummyScreen extends AbstractContainerScreen<DummyMenu> {
    static final int W = 280, H = 204, TEXT = 0x404040, LIGHT = 0xFFFFFF, MUTED = 0xA0A0A0;
    private static final String P = "gui.cube_magic_content.dummy.";
    private static final String[] TABS = {"stats", "attributes", "equipment", "effects", "settings"};
    private static final String[] VIEWS = {"branches", "types", "attackers", "entries", "history"};
    private static int tab, view;
    private static String attributeQuery = "", effectQuery = "";
    private EditBox seconds, search, value, amplifier, presetName, absorption;
    private String selectedAttribute, selectedEffect, selectedConfigured, selectedPreset;
    private int listScroll, pageIndex;
    private int configuredScroll, syncedWindow;
    private double syncedAbsorption;
    private Button timingButton;
    private final List<RuleButton> ruleButtons = new ArrayList<>();
    /** Clickable list rows of the current frame: x0, y0, x1, y1 and the action. */
    private final List<Row> rows = new ArrayList<>();

    private record Row(int x0, int y0, int x1, int y1, Runnable action) {}
    private record RuleButton(Button button, String tag, boolean defaultValue, String on, String off) {}

    public DummyScreen(DummyMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = W;
        imageHeight = H;
        DummyClient.open(menu.dummyId());
    }

    private static net.minecraft.network.chat.MutableComponent t(String key, Object... args) { return Component.translatable(P + key, args); }

    private CompoundTag config() { return DummyClient.summary.getCompound("Config"); }

    @Override
    protected void init() {
        super.init();
        ruleButtons.clear();
        timingButton = null;
        menu.slotsVisible = tab == 2;
        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            Button button = Button.builder(t("tab." + TABS[i]), b -> switchTab(index))
                    .bounds(leftPos + 6 + i * 54, topPos + 5, 52, 16).build();
            button.active = i != tab;
            addRenderableWidget(button);
        }
        switch (tab) {
            case 0 -> initStats();
            case 1 -> initAttributes();
            case 2 -> initEquipment();
            case 3 -> initEffects();
            default -> initSettings();
        }
    }

    /** Shows a tab: 0 report, 1 attributes, 2 equipment, 3 effects, 4 settings. */
    public void showTab(int index) { switchTab(Math.clamp(index, 0, TABS.length - 1)); }

    private void switchTab(int index) {
        tab = index;
        listScroll = 0;
        rebuildWidgets();
    }

    private Button button(Component label, int x, int y, int w, Button.OnPress press) {
        return addRenderableWidget(Button.builder(label, press).bounds(leftPos + x, topPos + y, w, 16).build());
    }

    private EditBox box(int x, int y, int w, String initial, int max, Consumer<String> responder) {
        EditBox box = new EditBox(font, leftPos + x, topPos + y, w, 14, Component.empty());
        box.setMaxLength(max);
        box.setValue(initial);
        if (responder != null) box.setResponder(responder);
        return addRenderableWidget(box);
    }

    private static CompoundTag data(Object... pairs) {
        CompoundTag tag = new CompoundTag();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            String key = (String) pairs[i];
            switch (pairs[i + 1]) {
                case String s -> tag.putString(key, s);
                case Boolean b -> tag.putBoolean(key, b);
                case Integer n -> tag.putInt(key, n);
                case Float f -> tag.putFloat(key, f);
                case Double d -> tag.putDouble(key, d);
                default -> throw new IllegalArgumentException(key);
            }
        }
        return tag;
    }

    static String num(double v) {
        if (!Double.isFinite(v)) return v > 0 ? "∞" : v < 0 ? "-∞" : "NaN";
        if (Math.abs(v) >= 1.0E7) return String.format(Locale.ROOT, "%.3g", v);
        String s = String.format(Locale.ROOT, "%.2f", v);
        return s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
    }

    private static String seconds(long ticks) { return String.format(Locale.ROOT, "%.2fs", ticks / 20.0); }

    // ---- report tab ----

    private void initStats() {
        CompoundTag config = config();
        boolean timed = config.getBoolean("Timed");
        int window = config.contains("Window") ? config.getInt("Window") : 10;
        timingButton = button(t(timed ? "timing.timed" : "timing.continuous"), 8, 128, 62,
                b -> sendTiming(!config().getBoolean("Timed"), parseSeconds()));
        syncedWindow = window;
        seconds = box(73, 129, 30, String.valueOf(window), 4, null);
        seconds.setFilter(s -> s.matches("[0-9]*"));
        button(t("apply"), 106, 128, 28, b -> sendTiming(config().getBoolean("Timed"), parseSeconds()));
        int[] quick = {10, 30, 60};
        for (int i = 0; i < quick.length; i++) {
            int s = quick[i];
            button(Component.literal(s + "s"), 8 + i * 42, 146, 40, b -> sendTiming(true, s));
        }
        button(t("stop"), 8, 166, 62, b -> DummyClient.send("stop"));
        button(t("reset"), 72, 166, 62, b -> DummyClient.send("reset"));
        button(t("clear"), 8, 184, 62, b -> DummyClient.send("clear_report"));
        button(t("export"), 72, 184, 62, b -> DummyClient.send("export"));
        for (int i = 0; i < VIEWS.length; i++) {
            int index = i;
            Button b = button(t("view." + VIEWS[i]), 140 + i * 27, 26, 26, x -> {
                view = index;
                listScroll = 0;
                if (index == 3) requestPage(0);
                rebuildWidgets();
            });
            b.active = i != view;
        }
        if (view == 3) {
            button(Component.literal("<"), 140, 184, 20, b -> requestPage(pageIndex - 1));
            button(Component.literal(">"), 252, 184, 20, b -> requestPage(pageIndex + 1));
            requestPage(pageIndex);
        }
    }

    private int parseSeconds() {
        try {
            return Math.clamp(Integer.parseInt(seconds.getValue()), DummyConfig.MIN_WINDOW, DummyConfig.MAX_WINDOW);
        } catch (NumberFormatException e) {
            return 10;
        }
    }

    private void sendTiming(boolean timed, int window) {
        DummyClient.send("timing", data("Timed", timed, "Seconds", window));
        CompoundTag config = config();
        config.putBoolean("Timed", timed);
        config.putInt("Window", window);
        rebuildWidgets();
    }

    private void requestPage(int index) {
        int total = DummyClient.page.getInt("Total");
        int pages = Math.max(1, (total + DummySyncPayload.PAGE_SIZE - 1) / DummySyncPayload.PAGE_SIZE);
        pageIndex = Math.clamp(index, 0, Math.max(0, pages - 1));
        listScroll = 0;
        DummyClient.send("page", data("Page", pageIndex));
    }

    private void renderStats(GuiGraphics g, int mouseX, int mouseY) {
        CompoundTag s = DummyClient.summary.getCompound("Summary");
        int x = leftPos + 8, y = topPos + 28;
        boolean empty = s.isEmpty() || s.getBoolean("Empty");
        boolean sustained = !config().contains("Sustained") || config().getBoolean("Sustained");
        Component state = empty ? t("state.idle") : s.getBoolean("Running") ? t("state.running") : t("state.ended");
        line(g, x, y, t("stat.state"), state.getString());
        line(g, x, y + 9, t("stat.duration"), empty ? "-" : seconds(s.getLong("Duration"))
                + (s.getBoolean("Timed") ? " / " + s.getInt("Window") + "s" : ""));
        double health = s.getDouble("Health"), absorbed = s.getDouble("Absorbed");
        line(g, x, y + 18, t("stat.total"), num(health + absorbed));
        line(g, x, y + 27, t("stat.split"), num(health) + " + " + num(absorbed));
        line(g, x, y + 36, t("stat.hits"), String.valueOf(s.getInt("Hits")));
        line(g, x, y + 45, t("stat.max_hit"), num(s.getDouble("MaxHit")));
        line(g, x, y + 54, t("stat.avg"), num(s.getDouble("Avg")));
        line(g, x, y + 63, t("stat.last1"), num(s.getDouble("Last1")));
        line(g, x, y + 72, t("stat.last5"), num(s.getDouble("Last5")));
        line(g, x, y + 81, t("stat.best1"), num(s.getDouble("Best1")));
        Component note = DummyClient.summary.getBoolean("AwaitingReset") ? t("awaiting_reset")
                : sustained ? t("mode.sustained_note") : t("mode.finite_note");
        g.drawString(font, font.plainSubstrByWidth(note.getString(), 126), x, y + 91,
                sustained ? 0x2E6B2E : 0x8B3A1A, false);
        int lx0 = leftPos + 140, ly0 = topPos + 44, lx1 = leftPos + 272, ly1 = topPos + (view == 3 ? 180 : 198);
        inset(g, lx0, ly0, lx1, ly1);
        List<String[]> lines = new ArrayList<>();
        switch (view) {
            case 0 -> amounts(s.getList("Branches", Tag.TAG_COMPOUND), lines, true);
            case 1 -> amounts(s.getList("Types", Tag.TAG_COMPOUND), lines, false);
            case 2 -> {
                ListTag list = s.getList("Attackers", Tag.TAG_COMPOUND);
                for (int i = 0; i < list.size(); i++) {
                    CompoundTag a = list.getCompound(i);
                    String name = a.getBoolean("Unknown") ? t("unknown_source").getString() : a.getString("Name");
                    lines.add(new String[] {name, num(a.getDouble("V")) + " ×" + a.getInt("Hits"), "FFFFFF"});
                }
            }
            case 3 -> {
                ListTag list = DummyClient.page.getList("Entries", Tag.TAG_COMPOUND);
                for (int i = 0; i < list.size(); i++) {
                    CompoundTag e = list.getCompound(i);
                    String who = e.getBoolean("U") ? t("unknown_source").getString() : e.getString("A");
                    String amount = num(e.getDouble("H")) + (e.getDouble("Ab") > 0 ? "+" + num(e.getDouble("Ab")) : "");
                    lines.add(new String[] {seconds(e.getLong("T")) + " " + who, amount, colour(e.getString("B"))});
                }
                int total = DummyClient.page.getInt("Total");
                int pages = Math.max(1, (total + DummySyncPayload.PAGE_SIZE - 1) / DummySyncPayload.PAGE_SIZE);
                g.drawCenteredString(font, (pageIndex + 1) + " / " + pages + " (" + total + ")", leftPos + 206, topPos + 188, LIGHT);
            }
            default -> {
                ListTag list = DummyClient.summary.getList("History", Tag.TAG_COMPOUND);
                for (int i = 0; i < list.size(); i++) {
                    CompoundTag h = list.getCompound(i);
                    lines.add(new String[] {"#" + (i + 1) + " " + seconds(h.getLong("Duration")) + " " + num(h.getDouble("Health") + h.getDouble("Absorbed")),
                            num(h.getDouble("Avg")) + " DPS", "FFFFFF"});
                }
            }
        }
        if (lines.isEmpty()) g.drawCenteredString(font, t("no_data"), (lx0 + lx1) / 2, ly0 + 6, MUTED);
        int visible = (ly1 - ly0 - 4) / 10;
        listScroll = Math.clamp(listScroll, 0, Math.max(0, lines.size() - visible));
        for (int i = 0; i < visible && i + listScroll < lines.size(); i++) {
            String[] line = lines.get(i + listScroll);
            int ry = ly0 + 3 + i * 10;
            String value = line[1];
            int vw = font.width(value);
            g.drawString(font, font.plainSubstrByWidth(line[0], lx1 - lx0 - vw - 10), lx0 + 3, ry, Integer.parseInt(line[2], 16), false);
            g.drawString(font, value, lx1 - 3 - vw, ry, LIGHT, false);
        }
    }

    private static String colour(String branch) {
        ResourceLocation id = ResourceLocation.tryParse(branch);
        if (id == null) return "FFFFFF";
        int rgb = DamageNumberStyle.forBranch(ResourceKey.create(
                com.xxttcrystal.cube_tale_magic_lib.registry.DamageBranches.REGISTRY_KEY, id)).rgb();
        // Keep dark branch colours readable on the black list.
        if (rgb == 0x000000 || rgb == 0x555555 || rgb == 0x2454A4) rgb = rgb == 0x2454A4 ? 0x5A86D6 : 0x9A9A9A;
        return String.format(Locale.ROOT, "%06X", rgb);
    }

    private void amounts(ListTag list, List<String[]> lines, boolean branch) {
        for (int i = 0; i < list.size(); i++) {
            CompoundTag e = list.getCompound(i);
            String id = e.getString("Id");
            ResourceLocation location = ResourceLocation.tryParse(id);
            String name = id;
            if (branch && location != null) name = Component.translatable("damage_branch." + location.getNamespace() + "." + location.getPath()).getString();
            else if (location != null && location.getNamespace().equals("minecraft")) name = location.getPath();
            lines.add(new String[] {name, num(e.getDouble("V")), branch ? colour(id) : "FFFFFF"});
        }
    }

    private void line(GuiGraphics g, int x, int y, Component label, String value) {
        g.drawString(font, label, x, y, TEXT, false);
        g.drawString(font, value, x + 126 - font.width(value), y, 0x1F1F1F, false);
    }

    // ---- attributes tab ----

    private void initAttributes() {
        search = box(8, 26, 128, attributeQuery, 40, q -> {
            attributeQuery = q;
            listScroll = 0;
        });
        search.setHint(t("search").withColor(MUTED));
        value = box(148, 150, 70, "", 24, null);
        button(t("set"), 222, 149, 50, b -> {
            if (selectedAttribute == null) return;
            try {
                double v = Double.parseDouble(value.getValue().trim());
                DummyClient.send("attr_set", data("Id", selectedAttribute, "Value", v));
            } catch (NumberFormatException ignored) {
                value.setTextColor(0xFF5555);
            }
        });
        button(t("reset_one"), 148, 168, 60, b -> {
            if (selectedAttribute != null) DummyClient.send("attr_reset", data("Id", selectedAttribute));
        });
        button(t("reset_all"), 212, 168, 60, b -> DummyClient.send("attr_reset_all"));
    }

    private List<CompoundTag> attributeRows() {
        ListTag list = DummyClient.attributes.getList("Rows", Tag.TAG_COMPOUND);
        List<CompoundTag> rows = new ArrayList<>();
        String query = attributeQuery.toLowerCase(Locale.ROOT).trim();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag row = list.getCompound(i);
            if (query.isEmpty() || row.getString("Id").contains(query)
                    || attributeName(row.getString("Id")).getString().toLowerCase(Locale.ROOT).contains(query)) rows.add(row);
        }
        rows.sort((a, b) -> Boolean.compare(b.getBoolean("Override"), a.getBoolean("Override")) != 0
                ? Boolean.compare(b.getBoolean("Override"), a.getBoolean("Override"))
                : a.getString("Id").compareTo(b.getString("Id")));
        return rows;
    }

    private static Component attributeName(String id) {
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) return Component.literal(id);
        return BuiltInRegistries.ATTRIBUTE.getOptional(location)
                .<Component>map(a -> Component.translatable(a.getDescriptionId())).orElse(Component.literal(id));
    }

    private void renderAttributes(GuiGraphics g) {
        int x0 = leftPos + 8, y0 = topPos + 44, x1 = leftPos + 140, y1 = topPos + 198;
        inset(g, x0, y0, x1, y1);
        List<CompoundTag> list = attributeRows();
        int visible = (y1 - y0 - 4) / 10;
        listScroll = Math.clamp(listScroll, 0, Math.max(0, list.size() - visible));
        CompoundTag selected = null;
        for (CompoundTag row : list) if (row.getString("Id").equals(selectedAttribute)) selected = row;
        for (int i = 0; i < visible && i + listScroll < list.size(); i++) {
            CompoundTag row = list.get(i + listScroll);
            int ry = y0 + 3 + i * 10;
            String id = row.getString("Id");
            boolean chosen = id.equals(selectedAttribute);
            if (chosen) g.fill(x0 + 1, ry - 1, x1, ry + 9, 0xFF3A3A6A);
            String v = num(row.getDouble("Value"));
            int colour = row.getBoolean("Override") ? 0xFFFF80 : LIGHT;
            g.drawString(font, font.plainSubstrByWidth(attributeName(id).getString(), x1 - x0 - font.width(v) - 10), x0 + 3, ry, colour, false);
            g.drawString(font, v, x1 - 3 - font.width(v), ry, colour, false);
            CompoundTag pick = row;
            rows.add(new Row(x0, ry - 1, x1, ry + 9, () -> {
                selectedAttribute = id;
                value.setValue(num(pick.getDouble("Base")));
                value.setTextColor(0xE0E0E0);
            }));
        }
        int x = leftPos + 148, y = topPos + 46;
        if (selected == null) {
            g.drawString(font, t("select_attribute"), x, y, TEXT, false);
            return;
        }
        drawWrapped(g, attributeName(selectedAttribute), x, y, 124, 0x1F1F1F);
        g.drawString(font, font.plainSubstrByWidth(selectedAttribute, 124), x, y + 20, MUTED, false);
        line2(g, x, y + 32, t("attr.base"), num(selected.getDouble("Base")));
        line2(g, x, y + 42, t("attr.modifiers"), num(selected.getDouble("Value") - selected.getDouble("Base")));
        line2(g, x, y + 52, t("attr.final"), num(selected.getDouble("Value")));
        line2(g, x, y + 62, t("attr.default"), num(selected.getDouble("Default")));
        line2(g, x, y + 72, t("attr.range"), num(selected.getDouble("Min")) + " ~ " + num(selected.getDouble("Max")));
        g.drawString(font, t("attr.input"), x, y + 94, TEXT, false);
    }

    private void line2(GuiGraphics g, int x, int y, Component label, String value) {
        g.drawString(font, label, x, y, TEXT, false);
        g.drawString(font, font.plainSubstrByWidth(value, 70), x + 124 - Math.min(70, font.width(value)), y, 0x1F1F1F, false);
    }

    private void drawWrapped(GuiGraphics g, Component text, int x, int y, int width, int colour) {
        var lines = font.split(text, width);
        for (int i = 0; i < lines.size() && i < 2; i++) g.drawString(font, lines.get(i), x, y + i * 9, colour, false);
    }

    // ---- equipment tab ----

    private void initEquipment() {
        button(Component.literal("⟲ 45°"), 8, 166, 46, b -> DummyClient.send("rotate", data("Delta", -45f)));
        button(Component.literal("45° ⟳"), 56, 166, 46, b -> DummyClient.send("rotate", data("Delta", 45f)));
        button(t("restore"), 8, 184, 94, b -> DummyClient.send("reset"));
    }

    private void renderEquipment(GuiGraphics g, int mouseX, int mouseY) {
        inset(g, leftPos + 8, topPos + 26, leftPos + 102, topPos + 162);
        if (minecraft != null && minecraft.level != null
                && minecraft.level.getEntity(menu.dummyId()) instanceof net.minecraft.world.entity.LivingEntity dummy)
            InventoryScreen.renderEntityInInventoryFollowsMouse(g, leftPos + 9, topPos + 27, leftPos + 101, topPos + 161,
                    40, 0.0625f, mouseX, mouseY, dummy);
        for (Slot slot : menu.slots) {
            if (!slot.isActive()) continue;
            int sx = leftPos + slot.x, sy = topPos + slot.y;
            g.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0xFFFFFFFF);
            g.fill(sx - 1, sy - 1, sx + 16, sy + 16, 0xFF373737);
            g.fill(sx, sy, sx + 16, sy + 16, 0xFF8B8B8B);
        }
        g.drawString(font, t("equipment.mainhand"), leftPos + 184, topPos + 48, TEXT, false);
        g.drawString(font, t("equipment.offhand"), leftPos + 184, topPos + 66, TEXT, false);
        boolean shield = config().getBoolean("ShieldBlock");
        g.drawString(font, t(shield ? "equipment.shield_on" : "equipment.shield_off"), leftPos + 132, topPos + 88, shield ? 0x2E6B2E : MUTED, false);
        g.drawString(font, playerInventoryTitle, leftPos + 108, topPos + 111, TEXT, false);
    }

    // ---- effects tab ----

    private void initEffects() {
        search = box(8, 26, 128, effectQuery, 40, q -> {
            effectQuery = q;
            listScroll = 0;
        });
        search.setHint(t("search").withColor(MUTED));
        amplifier = box(148, 166, 30, "1", 3, null);
        amplifier.setFilter(s -> s.matches("[0-9]*"));
        button(t("effect.add"), 182, 165, 44, b -> {
            if (selectedEffect == null) return;
            int level;
            try {
                level = Integer.parseInt(amplifier.getValue());
            } catch (NumberFormatException e) {
                level = 1;
            }
            DummyClient.send("effect_add", data("Id", selectedEffect, "Amplifier", Math.clamp(level, 1, DummyConfig.MAX_AMPLIFIER + 1) - 1));
        });
        button(t("effect.remove"), 228, 165, 44, b -> {
            if (selectedConfigured != null) DummyClient.send("effect_remove", data("Id", selectedConfigured));
            selectedConfigured = null;
        });
        button(t("effect.clear_all"), 148, 184, 124, b -> {
            ListTag list = config().getList("Effects", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) DummyClient.send("effect_remove", data("Id", list.getCompound(i).getString("Id")));
        });
    }

    private List<Holder.Reference<MobEffect>> effects() {
        String query = effectQuery.toLowerCase(Locale.ROOT).trim();
        return BuiltInRegistries.MOB_EFFECT.holders()
                .filter(h -> !h.value().isInstantenous())
                .filter(h -> query.isEmpty() || h.key().location().toString().contains(query)
                        || h.value().getDisplayName().getString().toLowerCase(Locale.ROOT).contains(query))
                .sorted((a, b) -> a.key().location().compareTo(b.key().location())).toList();
    }

    private void renderEffects(GuiGraphics g) {
        int x0 = leftPos + 8, y0 = topPos + 44, x1 = leftPos + 140, y1 = topPos + 198;
        inset(g, x0, y0, x1, y1);
        List<Holder.Reference<MobEffect>> list = effects();
        int visible = (y1 - y0 - 4) / 10;
        listScroll = Math.clamp(listScroll, 0, Math.max(0, list.size() - visible));
        for (int i = 0; i < visible && i + listScroll < list.size(); i++) {
            var holder = list.get(i + listScroll);
            String id = holder.key().location().toString();
            int ry = y0 + 3 + i * 10;
            if (id.equals(selectedEffect)) g.fill(x0 + 1, ry - 1, x1, ry + 9, 0xFF3A3A6A);
            int colour = holder.value().getCategory() == net.minecraft.world.effect.MobEffectCategory.HARMFUL ? 0xFF8080 : 0x9FE89F;
            g.drawString(font, font.plainSubstrByWidth(holder.value().getDisplayName().getString(), x1 - x0 - 6), x0 + 3, ry, colour, false);
            rows.add(new Row(x0, ry - 1, x1, ry + 9, () -> selectedEffect = id));
        }
        int cx0 = leftPos + 148, cy0 = topPos + 40, cx1 = leftPos + 272, cy1 = topPos + 150;
        g.drawString(font, t("effect.configured"), cx0, topPos + 28, TEXT, false);
        inset(g, cx0, cy0, cx1, cy1);
        ListTag configured = config().getList("Effects", Tag.TAG_COMPOUND);
        if (configured.isEmpty()) g.drawCenteredString(font, t("no_data"), (cx0 + cx1) / 2, cy0 + 6, MUTED);
        configuredScroll = Math.clamp(configuredScroll, 0, Math.max(0, configured.size() - 10));
        for (int i = 0; i < 10 && i + configuredScroll < configured.size(); i++) {
            CompoundTag e = configured.getCompound(i + configuredScroll);
            String id = e.getString("Id");
            int ry = cy0 + 3 + i * 10;
            if (id.equals(selectedConfigured)) g.fill(cx0 + 1, ry - 1, cx1, ry + 9, 0xFF3A3A6A);
            ResourceLocation location = ResourceLocation.tryParse(id);
            String name = location == null ? id : BuiltInRegistries.MOB_EFFECT.getOptional(location)
                    .map(m -> m.getDisplayName().getString()).orElse(id);
            String level = String.valueOf(e.getInt("Amplifier") + 1);
            g.drawString(font, font.plainSubstrByWidth(name, cx1 - cx0 - 20), cx0 + 3, ry, LIGHT, false);
            g.drawString(font, level, cx1 - 3 - font.width(level), ry, LIGHT, false);
            rows.add(new Row(cx0, ry - 1, cx1, ry + 9, () -> selectedConfigured = id));
        }
        g.drawString(font, t("effect.level"), cx0, topPos + 155, TEXT, false);
    }

    // ---- settings tab ----

    private void initSettings() {
        CompoundTag config = config();
        toggle("sustained", "Sustained", true, 26, "rule.sustained", "rule.finite");
        toggle("invulnerability", "IgnoreInvulnerability", false, 44, "rule.iframes_ignore", "rule.iframes_keep");
        toggle("shield", "ShieldBlock", false, 62, "rule.shield_on", "rule.shield_off");
        toggle("fixed", "Fixed", true, 80, "rule.fixed", "rule.knockback");
        syncedAbsorption = config.getDouble("Absorption");
        absorption = box(78, 99, 46, num(config.getDouble("Absorption")), 8, null);
        button(t("apply"), 96, 116, 28, b -> {
            try {
                DummyClient.send("absorption", data("Value", Double.parseDouble(absorption.getValue().trim())));
            } catch (NumberFormatException e) {
                absorption.setTextColor(0xFF5555);
            }
        });
        button(t("default_config"), 8, 148, 124, b -> DummyClient.send("default_config"));
        button(t("pickup"), 8, 184, 124, b -> DummyClient.send("pickup"));
        presetName = box(148, 150, 124, selectedPreset == null ? "" : selectedPreset, 24, null);
        presetName.setHint(t("preset.name").withColor(MUTED));
        button(t("preset.save"), 148, 167, 40, b -> {
            String name = presetName.getValue().strip();
            if (!name.isEmpty()) DummyClient.send("preset_save", data("Name", name));
        });
        button(t("preset.load"), 190, 167, 40, b -> {
            if (selectedPreset != null) DummyClient.send("preset_load", data("Name", selectedPreset));
        });
        button(t("preset.delete"), 232, 167, 40, b -> {
            if (selectedPreset != null) DummyClient.send("preset_delete", data("Name", selectedPreset));
            selectedPreset = null;
        });
    }

    private boolean ruleValue(String tag, boolean defaultValue) {
        return config().contains(tag) ? config().getBoolean(tag) : defaultValue;
    }

    private void toggle(String key, String tag, boolean defaultValue, int y, String on, String off) {
        Button button = button(t(ruleValue(tag, defaultValue) ? on : off), 8, y, 124, b -> {
            boolean next = !ruleValue(tag, defaultValue);
            DummyClient.send("rule", data("Key", key, "Value", next));
            config().putBoolean(tag, next);
            refreshRules();
        });
        ruleButtons.add(new RuleButton(button, tag, defaultValue, on, off));
    }

    /** Refresh labels from authoritative data without destroying focused text fields. */
    private void refreshRules() {
        for (RuleButton rule : ruleButtons)
            rule.button().setMessage(t(ruleValue(rule.tag(), rule.defaultValue()) ? rule.on() : rule.off()));
        if (timingButton != null)
            timingButton.setMessage(t(config().getBoolean("Timed") ? "timing.timed" : "timing.continuous"));
    }

    private void renderSettings(GuiGraphics g) {
        g.drawString(font, t("absorption"), leftPos + 8, topPos + 102, TEXT, false);
        CompoundTag s = DummyClient.summary;
        g.drawString(font, t("current_health", num(s.getDouble("Health")), num(s.getDouble("MaxHealth")),
                num(s.getDouble("Absorption"))), leftPos + 8, topPos + 136, TEXT, false);
        g.drawString(font, t("pickup_note"), leftPos + 8, topPos + 170, MUTED, false);
        int x0 = leftPos + 148, y0 = topPos + 38, x1 = leftPos + 272, y1 = topPos + 146;
        g.drawString(font, t("preset.title"), x0, topPos + 27, TEXT, false);
        inset(g, x0, y0, x1, y1);
        ListTag presets = s.getList("Presets", Tag.TAG_STRING);
        if (presets.isEmpty()) g.drawCenteredString(font, t("no_data"), (x0 + x1) / 2, y0 + 6, MUTED);
        int visible = (y1 - y0 - 4) / 10;
        listScroll = Math.clamp(listScroll, 0, Math.max(0, presets.size() - visible));
        for (int i = 0; i < visible && i + listScroll < presets.size(); i++) {
            String name = presets.getString(i + listScroll);
            int ry = y0 + 3 + i * 10;
            if (name.equals(selectedPreset)) g.fill(x0 + 1, ry - 1, x1, ry + 9, 0xFF3A3A6A);
            g.drawString(font, font.plainSubstrByWidth(name, x1 - x0 - 6), x0 + 3, ry, LIGHT, false);
            rows.add(new Row(x0, ry - 1, x1, ry + 9, () -> {
                selectedPreset = name;
                presetName.setValue(name);
            }));
        }
    }

    // ---- frame ----

    @Override
    protected void containerTick() {
        super.containerTick();
        menu.slotsVisible = tab == 2;
        refreshRules();
        if (tab == 0 && seconds != null) {
            int window = config().contains("Window") ? config().getInt("Window") : 10;
            if (window != syncedWindow && !seconds.isFocused()) {
                seconds.setValue(String.valueOf(window));
                syncedWindow = window;
            }
        }
        if (tab == 4 && absorption != null) {
            double amount = config().getDouble("Absorption");
            if (amount != syncedAbsorption && !absorption.isFocused()) {
                absorption.setValue(num(amount));
                syncedAbsorption = amount;
            }
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        super.render(g, mouseX, mouseY, partial);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partial, int mouseX, int mouseY) {
        rows.clear();
        panel(g, leftPos, topPos, W, H);
        switch (tab) {
            case 0 -> renderStats(g, mouseX, mouseY);
            case 1 -> renderAttributes(g);
            case 2 -> renderEquipment(g, mouseX, mouseY);
            case 3 -> renderEffects(g);
            default -> renderSettings(g);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {}

    /** Vanilla container panel: light grey with a white top-left and a dark bottom-right bevel. */
    static void panel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x + 1, y, x + w - 1, y + h, 0xFF000000);
        g.fill(x, y + 1, x + w, y + h - 1, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFFC6C6C6);
        g.fill(x + 1, y + 1, x + w - 2, y + 3, 0xFFFFFFFF);
        g.fill(x + 1, y + 1, x + 3, y + h - 2, 0xFFFFFFFF);
        g.fill(x + 3, y + h - 3, x + w - 1, y + h - 1, 0xFF555555);
        g.fill(x + w - 3, y + 3, x + w - 1, y + h - 1, 0xFF555555);
    }

    /** Sunken dark list area, inclusive bounds. */
    static void inset(GuiGraphics g, int x0, int y0, int x1, int y1) {
        g.fill(x0, y0, x1 + 1, y1 + 1, 0xFFFFFFFF);
        g.fill(x0, y0, x1, y1, 0xFF373737);
        g.fill(x0 + 1, y0 + 1, x1, y1, 0xFF202020);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) for (Row row : List.copyOf(rows))
            if (mouseX >= row.x0() && mouseX < row.x1() && mouseY >= row.y0() && mouseY < row.y1()) {
                row.action().run();
                return true;
            }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (tab == 3 && mouseX >= leftPos + 148 && mouseX <= leftPos + 272
                && mouseY >= topPos + 40 && mouseY <= topPos + 150) {
            configuredScroll = Math.max(0, configuredScroll - (int)Math.signum(scrollY) * 3);
            return true;
        }
        if (tab != 2) {
            listScroll -= (int) Math.signum(scrollY) * 3;
            if (listScroll < 0) listScroll = 0;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /** Typing into a text box must not close the screen with the inventory key. */
    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(key, scan, modifiers);
        if (getFocused() instanceof EditBox box && box.isFocused()) return box.keyPressed(key, scan, modifiers) || true;
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    protected boolean hasClickedOutside(double mouseX, double mouseY, int left, int top, int button) {
        return mouseX < left || mouseY < top || mouseX >= left + imageWidth || mouseY >= top + imageHeight;
    }
}
