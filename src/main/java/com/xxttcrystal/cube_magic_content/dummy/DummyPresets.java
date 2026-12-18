package com.xxttcrystal.cube_magic_content.dummy;

import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Named training dummy presets shared by every player of the server, saved with the overworld. */
public final class DummyPresets extends SavedData {
    public static final int MAX_PRESETS = 32, MAX_NAME = 24;
    private static final String ID = "cube_magic_content_dummy_presets";
    private final TreeMap<String, CompoundTag> presets = new TreeMap<>();

    public static DummyPresets get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(new SavedData.Factory<>(DummyPresets::new, DummyPresets::load), ID);
    }

    private static DummyPresets load(CompoundTag tag, HolderLookup.Provider registries) {
        DummyPresets presets = new DummyPresets();
        for (String name : tag.getAllKeys())
            if (presets.presets.size() < MAX_PRESETS && valid(name)) presets.presets.put(name, tag.getCompound(name));
        return presets;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        presets.forEach(tag::put);
        return tag;
    }

    public List<String> names() { return List.copyOf(presets.keySet()); }

    public Optional<DummyConfig> get(String name) {
        CompoundTag tag = presets.get(name);
        return tag == null ? Optional.empty() : Optional.of(DummyConfig.load(tag));
    }

    /** Saves or replaces a preset; a new name is refused when the list is full. */
    public boolean put(String name, DummyConfig config) {
        name = name.strip();
        if (!valid(name) || !presets.containsKey(name) && presets.size() >= MAX_PRESETS) return false;
        presets.put(name, config.save());
        setDirty();
        return true;
    }

    public boolean remove(String name) {
        if (presets.remove(name) == null) return false;
        setDirty();
        return true;
    }

    private static boolean valid(String name) {
        return !name.isBlank() && name.length() <= MAX_NAME && name.chars().noneMatch(Character::isISOControl);
    }
}
