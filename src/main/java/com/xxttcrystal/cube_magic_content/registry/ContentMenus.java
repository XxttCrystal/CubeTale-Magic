package com.xxttcrystal.cube_magic_content.registry;

import com.xxttcrystal.cube_magic_content.CubeMagicContent;
import com.xxttcrystal.cube_magic_content.dummy.DummyMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.inventory.MenuType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ContentMenus {
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, CubeMagicContent.MOD_ID);
    public static final DeferredHolder<MenuType<?>, MenuType<DummyMenu>> TRAINING_DUMMY =
            MENUS.register("training_dummy", () -> IMenuTypeExtension.create(DummyMenu::new));

    private ContentMenus() {}

    public static void register(IEventBus modBus) { MENUS.register(modBus); }
}
