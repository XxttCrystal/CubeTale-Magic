package com.xxttcrystal.cube_magic_content.registry;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Sound events of this mod; the variants of each event are listed in {@code assets/cube_magic_content/sounds.json}. */
public final class ContentSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, CubeMagicContent.MOD_ID);

    /** 奔雷连拳 punch: one of three variants at random. */
    public static final DeferredHolder<SoundEvent, SoundEvent> THUNDER_FIST_PUNCH = register("spell.thunder_rush_fists.punch");
    /** 领域压制 chant: a rising howl that peaks at the end of the base 3 s chant. */
    public static final DeferredHolder<SoundEvent, SoundEvent> DOMAIN_SUPPRESSION_CHANT = register("spell.domain_suppression.chant");
    /** 领域压制 loop heard inside the field (stereo, non-positional). */
    public static final DeferredHolder<SoundEvent, SoundEvent> DOMAIN_SUPPRESSION_INSIDE = register("spell.domain_suppression.inside");
    /** 领域压制 loop emitted from the field boundary to listeners outside it (mono, 24-block attenuation). */
    public static final DeferredHolder<SoundEvent, SoundEvent> DOMAIN_SUPPRESSION_OUTSIDE = register("spell.domain_suppression.outside");

    /** 生命绽放 music: phrases rendered by {@code design/sounds/life_bloom/compose.py}. */
    public static final DeferredHolder<SoundEvent, SoundEvent> LIFE_BLOOM_CHANT = register("spell.life_bloom.chant");
    public static final DeferredHolder<SoundEvent, SoundEvent> LIFE_BLOOM_CREATE = register("spell.life_bloom.create");
    public static final DeferredHolder<SoundEvent, SoundEvent> LIFE_BLOOM_DISAPPEAR = register("spell.life_bloom.disappear");
    /** One melody note per pulse, in order; the 16 notes are four bars over D, Bm, G and A. */
    public static final List<DeferredHolder<SoundEvent, SoundEvent>> LIFE_BLOOM_MELODY = IntStream.range(0, 16)
            .mapToObj(step -> register("spell.life_bloom.melody_%02d".formatted(step))).toList();
    /** Per-bar accompaniment layered on the melody: strings and flute when healing, pizzicato and bass on attack. */
    public static final List<DeferredHolder<SoundEvent, SoundEvent>> LIFE_BLOOM_HEAL = IntStream.range(0, 4)
            .mapToObj(bar -> register("spell.life_bloom.heal_" + bar)).toList();
    public static final List<DeferredHolder<SoundEvent, SoundEvent>> LIFE_BLOOM_ATTACK = IntStream.range(0, 4)
            .mapToObj(bar -> register("spell.life_bloom.attack_" + bar)).toList();

    /** 烈火领域: rising roar over the 1.5 s chant, then one burst per form when the domain opens. */
    public static final DeferredHolder<SoundEvent, SoundEvent> FIRE_DOMAIN_CHANT = register(FireDomainResourceIds.SOUND_CHANT.getPath());
    public static final DeferredHolder<SoundEvent, SoundEvent> FIRE_DOMAIN_FORM_ONE = register(FireDomainResourceIds.SOUND_FORM_ONE.getPath());
    public static final DeferredHolder<SoundEvent, SoundEvent> FIRE_DOMAIN_FORM_TWO = register(FireDomainResourceIds.SOUND_FORM_TWO.getPath());

    private ContentSounds() {}

    private static DeferredHolder<SoundEvent, SoundEvent> register(String path) {
        return SOUNDS.register(path, () -> SoundEvent.createVariableRangeEvent(
                ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, path)));
    }

    public static void register(IEventBus modEventBus) { SOUNDS.register(modEventBus); }
}
