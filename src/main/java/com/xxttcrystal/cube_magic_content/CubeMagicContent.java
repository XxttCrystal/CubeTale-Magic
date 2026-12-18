package com.xxttcrystal.cube_magic_content;

import com.mojang.logging.LogUtils;
import com.xxttcrystal.cube_magic_content.client.ThunderFistVisualConfig;
import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import com.xxttcrystal.cube_magic_content.registry.ContentDomains;
import com.xxttcrystal.cube_magic_content.registry.ContentEffects;
import com.xxttcrystal.cube_magic_content.registry.ContentItems;
import com.xxttcrystal.cube_magic_content.registry.ContentMenus;
import com.xxttcrystal.cube_magic_content.dummy.DummyActionPayload;
import com.xxttcrystal.cube_magic_content.network.BladeAssassinationPayload;
import com.xxttcrystal.cube_magic_content.network.DragonMomentumPayload;
import com.xxttcrystal.cube_magic_content.network.DragonRoarPayload;
import com.xxttcrystal.cube_magic_content.network.ThunderFistPayload;
import com.xxttcrystal.cube_magic_content.network.GaleLightningPayload;
import com.xxttcrystal.cube_magic_content.registry.ContentParticles;
import com.xxttcrystal.cube_magic_content.registry.ContentSounds;
import com.xxttcrystal.cube_magic_content.registry.ContentSpells;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import org.slf4j.Logger;

/** 方块传说魔法: actual magic content registered on top of CubeTaleMagicLib. */
@Mod(CubeMagicContent.MOD_ID)
public final class CubeMagicContent {
    public static final String MOD_ID = "cube_magic_content";
    private static final Logger LOGGER = LogUtils.getLogger();

    public CubeMagicContent(IEventBus modEventBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, ThunderFistVisualConfig.SPEC, "cube_magic_content-lightning-client.toml");
        ContentSounds.register(modEventBus);
        ContentParticles.register(modEventBus);
        ContentSpells.register(modEventBus);
        com.xxttcrystal.cube_magic_content.spell.DragonMomentumSpell.register(modEventBus);
        com.xxttcrystal.cube_magic_content.spell.DragonPowerSpell.register(modEventBus);
        com.xxttcrystal.cube_magic_content.network.LightningJudgmentPayload.register(modEventBus);
        com.xxttcrystal.cube_magic_content.spell.LightningJudgmentDamage.register();
        ContentEntities.register(modEventBus);
        ContentEffects.register(modEventBus);
        ContentDomains.register(modEventBus);
        ContentItems.register(modEventBus);
        ContentMenus.register(modEventBus);
        ThunderFistPayload.register(modEventBus);
        GaleLightningPayload.register(modEventBus);
        DragonRoarPayload.register(modEventBus);
        DragonMomentumPayload.register(modEventBus);
        BladeAssassinationPayload.register(modEventBus);
        DummyActionPayload.register(modEventBus);
        com.xxttcrystal.cube_magic_content.dummy.DummyEvents.register(modEventBus);
        LOGGER.info("Initializing {} {}", container.getModInfo().getDisplayName(),
                container.getModInfo().getVersion());
    }
}
