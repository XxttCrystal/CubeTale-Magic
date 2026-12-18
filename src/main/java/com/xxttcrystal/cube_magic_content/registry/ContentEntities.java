package com.xxttcrystal.cube_magic_content.registry;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.entity.BloomFlower;
import com.xxttcrystal.cube_magic_content.entity.FireballShot;
import com.xxttcrystal.cube_magic_content.entity.MagicMissile;
import com.xxttcrystal.cube_magic_content.entity.OrbitingSwords;
import com.xxttcrystal.cube_magic_content.entity.WaterRipple;
import com.xxttcrystal.cube_magic_content.dummy.TrainingDummy;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Spell projectile and summon entity types, and the training dummy. */
public final class ContentEntities {
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, CubeMagicContent.MOD_ID);

    public static final DeferredHolder<EntityType<?>, EntityType<MagicMissile>> MAGIC_MISSILE = ENTITIES.register(
            "magic_missile", () -> EntityType.Builder.<MagicMissile>of(MagicMissile::new, MobCategory.MISC)
                    .sized(0.3125f, 0.3125f).clientTrackingRange(4).updateInterval(5).build("magic_missile"));
    public static final DeferredHolder<EntityType<?>, EntityType<FireballShot>> FIREBALL = ENTITIES.register(
            "fireball", () -> EntityType.Builder.<FireballShot>of(FireballShot::new, MobCategory.MISC)
                    .sized(0.3125f, 0.3125f).fireImmune().clientTrackingRange(4).updateInterval(5).build("fireball"));
    public static final DeferredHolder<EntityType<?>, EntityType<BloomFlower>> BLOOM_FLOWER = ENTITIES.register(
            "bloom_flower", () -> EntityType.Builder.<BloomFlower>of(BloomFlower::new, MobCategory.MISC)
                    .sized(0.9f, 0.9f).clientTrackingRange(8).updateInterval(20).build("bloom_flower"));
    public static final DeferredHolder<EntityType<?>, EntityType<OrbitingSwords>> ORBITING_SWORDS = ENTITIES.register(
            "orbiting_swords", () -> EntityType.Builder.<OrbitingSwords>of(OrbitingSwords::new, MobCategory.MISC)
                    .sized(0.1f, 0.1f).fireImmune().clientTrackingRange(10).updateInterval(10).build("orbiting_swords"));
    public static final DeferredHolder<EntityType<?>, EntityType<TrainingDummy>> TRAINING_DUMMY = ENTITIES.register(
            "training_dummy", () -> EntityType.Builder.<TrainingDummy>of(TrainingDummy::new, MobCategory.MISC)
                    .sized(0.7f, 2.0f).eyeHeight(1.75f).clientTrackingRange(10).build("training_dummy"));
    public static final DeferredHolder<EntityType<?>, EntityType<WaterRipple>> WATER_RIPPLE = ENTITIES.register(
            "water_ripple", () -> EntityType.Builder.<WaterRipple>of(WaterRipple::new, MobCategory.MISC)
                    .sized(0.1f, 0.6f).fireImmune().clientTrackingRange(10).updateInterval(2).build("water_ripple"));

    public static final DeferredHolder<EntityType<?>, EntityType<com.xxttcrystal.cube_magic_content.entity.DragonClaw>> DRAGON_CLAW =
            ENTITIES.register("dragon_claw", () -> EntityType.Builder
                    .<com.xxttcrystal.cube_magic_content.entity.DragonClaw>of(
                            com.xxttcrystal.cube_magic_content.entity.DragonClaw::new, MobCategory.MISC)
                    .sized(com.xxttcrystal.cube_magic_content.spell.BladeAssassinationSpell.WIDTH,
                            com.xxttcrystal.cube_magic_content.spell.BladeAssassinationSpell.HEIGHT).fireImmune().clientTrackingRange(8).updateInterval(1).build("dragon_claw"));

    private ContentEntities() {}

    public static void register(IEventBus modEventBus) { ENTITIES.register(modEventBus); }
}
