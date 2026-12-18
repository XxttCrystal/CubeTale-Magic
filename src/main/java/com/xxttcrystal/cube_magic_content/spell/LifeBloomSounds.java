package com.xxttcrystal.cube_magic_content.spell;

import com.xxttcrystal.cube_magic_content.registry.ContentSounds;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellCues;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellPhase;
import com.xxttcrystal.cube_tale_magic_lib.api.spell.SpellSound;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Life Bloom music (piano, harp, strings, flute, celesta; FluidR3 GM samples). The flower plays one melody note per
 * pulse, so a whole bloom performs a phrase in D major; healing adds a string swell and attacking a pizzicato bar on
 * the same beat. Every phrase is pre-rendered at its real pitch, so nothing here detunes or randomises.
 */
public final class LifeBloomSounds {
    public static final SpellCues CUES = SpellCues.EMPTY
            .withSound(SpellPhase.CHANT_START, SpellSound.of(ContentSounds.LIFE_BLOOM_CHANT.getId()).volume(0.9f));

    private LifeBloomSounds() {}

    /** Called only after a new spell flower has successfully joined the level, never when a chunk loads. */
    public static void created(Level level, Vec3 position) { play(level, position, ContentSounds.LIFE_BLOOM_CREATE, 1); }

    /**
     * The melody note for {@code pulseIndex} always sounds, so the phrase keeps its rhythm even when nothing is in
     * range; the accompaniment follows what the pulse actually did. Volume follows the pulse's output efficiency.
     */
    public static void pulse(Level level, Vec3 position, int pulseIndex, boolean attacked, boolean healed,
                             double efficiency) {
        float gain = (float) (0.35 + 0.65 * Math.clamp(efficiency, 0, 1));
        int step = Math.floorMod(pulseIndex, ContentSounds.LIFE_BLOOM_MELODY.size());
        int bar = step / 4;
        play(level, position, ContentSounds.LIFE_BLOOM_MELODY.get(step), (attacked || healed ? 1 : 0.6f) * gain);
        if (healed) play(level, position, ContentSounds.LIFE_BLOOM_HEAL.get(bar), gain);
        if (attacked) play(level, position, ContentSounds.LIFE_BLOOM_ATTACK.get(bar), gain);
    }

    /** Natural lifetime expiry only; removing or unloading the entity does not call this. */
    public static void disappeared(Level level, Vec3 position) {
        play(level, position, ContentSounds.LIFE_BLOOM_DISAPPEAR, 1);
    }

    private static void play(Level level, Vec3 position, Holder<SoundEvent> sound, float volume) {
        if (!(level instanceof ServerLevel)) return;
        level.playSound(null, position.x, position.y + 0.5, position.z, sound, SoundSource.NEUTRAL, volume, 1);
    }
}
