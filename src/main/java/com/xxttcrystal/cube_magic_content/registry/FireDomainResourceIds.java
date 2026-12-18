package com.xxttcrystal.cube_magic_content.registry;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import net.minecraft.resources.ResourceLocation;

/**
 * Resource contract for the two Fire Domain forms. This catalog intentionally contains IDs only;
 * particle providers, sounds, textures and language files are owned by the resource/rendering line.
 */
public final class FireDomainResourceIds {
    public static final ResourceLocation SPELL = id("fire_domain");
    public static final ResourceLocation FORM_ONE = id("spell.fire_domain.form_one");
    public static final ResourceLocation FORM_TWO = id("spell.fire_domain.form_two");

    /** Shared gameplay constants consumed by the content spell and its domain behavior. */
    public static final int DURATION_TICKS = 160;
    public static final int HALF_SECOND_TICKS = 10;
    public static final double RADIUS = 3.0;

    public static final ResourceLocation ICON_FORM_ONE = texture("textures/item/spell/fire_domain_form_one.png");
    public static final ResourceLocation ICON_FORM_TWO = texture("textures/item/spell/fire_domain_form_two.png");
    public static final ResourceLocation DOMAIN_TEXTURE = texture("textures/effect/fire_domain.png");

    public static final ResourceLocation PARTICLE_LAVA = id("fire_domain_lava");
    public static final ResourceLocation PARTICLE_RED_RUNE = id("fire_domain_red_rune");
    public static final ResourceLocation PARTICLE_ORANGE_RUNE = id("fire_domain_orange_rune");
    public static final ResourceLocation PARTICLE_BOUNDARY_SMOKE = id("fire_domain_boundary_smoke");

    public static final ResourceLocation SOUND_CHANT = id("spell.fire_domain.chant");
    public static final ResourceLocation SOUND_FORM_ONE = id("spell.fire_domain.form_one");
    public static final ResourceLocation SOUND_FORM_TWO = id("spell.fire_domain.form_two");

    public static final String LANG_FORM_ONE = "spell." + CubeMagicContent.MOD_ID + ".fire_domain.form_one";
    public static final String LANG_FORM_TWO = "spell." + CubeMagicContent.MOD_ID + ".fire_domain.form_two";
    public static final String LANG_FORM_SWITCH = "key.cube_tale_magic_lib.cycle_spell_form";

    /** Frozen study-tree ids; the advancement may expose all criteria while this entry remains stable. */
    public static final ResourceLocation STUDY_ENTRY = id("spell_study/fire_domain");
    public static final ResourceLocation STUDY_PAGE = id("sea_of_fire");
    public static final ResourceLocation STUDY_PARENT_FIREBALL = id("fireball");
    public static final ResourceLocation STUDY_REQUIREMENT = id("study/fire_domain");
    public static final String CRITERION_FIREBALL = "fireball_prerequisite";
    public static final String CRITERION_FIRE_RESISTANCE = "fire_resistance";
    public static final String CRITERION_BLAZE_KILL = "blaze_kill";

    private FireDomainResourceIds() {}
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(CubeMagicContent.MOD_ID, path); }
    private static ResourceLocation texture(String path) { return id(path); }
}
