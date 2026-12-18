package com.xxttcrystal.cube_magic_content.dummy;

import com.xxttcrystal.cube_magic_content.registry.ContentEntities;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/** Training dummy attribute defaults and damage reporting. */
public final class DummyEvents {
    private DummyEvents() {}

    public static void register(IEventBus modBus) {
        modBus.addListener((EntityAttributeCreationEvent event) ->
                event.put(ContentEntities.TRAINING_DUMMY.get(), TrainingDummy.createAttributes().build()));
        // Post carries the final settled amount; lowest priority reads it after every other listener.
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (LivingDamageEvent.Post event) -> {
            if (event.getEntity() instanceof TrainingDummy dummy) dummy.recordHit(event);
        });
    }
}
