package com.xxttcrystal.cube_magic_content.dummy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Training dummy settings: test rules, attribute base overrides, configured effects and the test timing mode.
 * Presets store exactly this data; equipment and reports are never part of a preset.
 */
public final class DummyConfig {
    public static final int MIN_WINDOW = 1, MAX_WINDOW = 3600, MAX_EFFECTS = 32, MAX_AMPLIFIER = 255;
    public static final double MAX_ABSORPTION = 2048;

    /** Sustained training keeps the configured health; finite mode uses the normal health and death rules. */
    public boolean sustained = true;
    public boolean ignoreInvulnerability;
    public boolean shieldBlock;
    public boolean fixed = true;
    public boolean timed;
    public int windowSeconds = 10;
    public double absorption;
    /** Base value overrides; attributes absent here use the entity type default. */
    public final Map<ResourceLocation, Double> attributes = new LinkedHashMap<>();
    public final List<Effect> effects = new ArrayList<>();

    public record Effect(ResourceLocation id, int amplifier) {}

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putBoolean("Sustained", sustained);
        tag.putBoolean("IgnoreInvulnerability", ignoreInvulnerability);
        tag.putBoolean("ShieldBlock", shieldBlock);
        tag.putBoolean("Fixed", fixed);
        tag.putBoolean("Timed", timed);
        tag.putInt("Window", windowSeconds);
        tag.putDouble("Absorption", absorption);
        CompoundTag attrs = new CompoundTag();
        attributes.forEach((id, value) -> attrs.putDouble(id.toString(), value));
        tag.put("Attributes", attrs);
        ListTag list = new ListTag();
        for (Effect effect : effects) {
            CompoundTag e = new CompoundTag();
            e.putString("Id", effect.id().toString());
            e.putInt("Amplifier", effect.amplifier());
            list.add(e);
        }
        tag.put("Effects", list);
        return tag;
    }

    public static DummyConfig load(CompoundTag tag) {
        DummyConfig config = new DummyConfig();
        if (tag.contains("Sustained")) config.sustained = tag.getBoolean("Sustained");
        config.ignoreInvulnerability = tag.getBoolean("IgnoreInvulnerability");
        config.shieldBlock = tag.getBoolean("ShieldBlock");
        if (tag.contains("Fixed")) config.fixed = tag.getBoolean("Fixed");
        config.timed = tag.getBoolean("Timed");
        if (tag.contains("Window")) config.windowSeconds = Mth.clamp(tag.getInt("Window"), MIN_WINDOW, MAX_WINDOW);
        config.absorption = clampAbsorption(tag.getDouble("Absorption"));
        CompoundTag attrs = tag.getCompound("Attributes");
        for (String key : attrs.getAllKeys()) {
            ResourceLocation id = ResourceLocation.tryParse(key);
            double value = attrs.getDouble(key);
            if (id != null && Double.isFinite(value)) config.attributes.put(id, value);
        }
        ListTag list = tag.getList("Effects", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size() && config.effects.size() < MAX_EFFECTS; i++) {
            CompoundTag e = list.getCompound(i);
            ResourceLocation id = ResourceLocation.tryParse(e.getString("Id"));
            if (id != null) config.effects.add(new Effect(id, Mth.clamp(e.getInt("Amplifier"), 0, MAX_AMPLIFIER)));
        }
        return config;
    }

    public DummyConfig copy() { return load(save()); }

    public static double clampAbsorption(double value) {
        return Double.isFinite(value) ? Mth.clamp(value, 0, MAX_ABSORPTION) : 0;
    }
}
