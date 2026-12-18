package com.xxttcrystal.cube_magic_content.client.fire;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.registry.FireDomainResourceIds;
import com.xxttcrystal.cube_tale_magic_lib.client.spell.SpellIcons;
import java.util.List;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

/** Per-form icons for the casting bar and wheel; reference pages keep the default spell icon. */
@EventBusSubscriber(modid = CubeMagicContent.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class FireDomainClient {
    private FireDomainClient() {}

    @SubscribeEvent
    static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> SpellIcons.registerFormIcons(FireDomainResourceIds.SPELL,
                List.of(FireDomainResourceIds.ICON_FORM_ONE, FireDomainResourceIds.ICON_FORM_TWO)));
    }
}
