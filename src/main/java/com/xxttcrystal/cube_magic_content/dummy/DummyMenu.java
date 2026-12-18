package com.xxttcrystal.cube_magic_content.dummy;

import com.xxttcrystal.cube_magic_content.registry.ContentMenus;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Training dummy menu. The six equipment slots hold the dummy's real items on the server (the client mirrors them
 * through the menu sync), followed by the player inventory. The screen shows the slots only on its equipment tab.
 */
public class DummyMenu extends AbstractContainerMenu {
    public static final int EQUIPMENT = TrainingDummy.SLOTS.length, PLAYER_START = EQUIPMENT, PLAYER_END = EQUIPMENT + 36;
    private static final ResourceLocation[] EMPTY_ICONS = {InventoryMenu.EMPTY_ARMOR_SLOT_HELMET,
            InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE, InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS,
            InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS, null, InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD};
    @Nullable private final TrainingDummy dummy;
    private final int dummyId;
    /** Set by the screen; slots are only interactive on the equipment tab. */
    public boolean slotsVisible;

    public DummyMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buf) {
        this(id, inventory, buf.readVarInt());
    }

    private DummyMenu(int id, Inventory inventory, int dummyId) {
        super(ContentMenus.TRAINING_DUMMY.get(), id);
        this.dummy = inventory.player.level().getEntity(dummyId) instanceof TrainingDummy d ? d : null;
        this.dummyId = dummyId;
        addSlots(new SimpleContainer(EQUIPMENT), inventory);
    }

    public DummyMenu(int id, Inventory inventory, TrainingDummy dummy) {
        super(ContentMenus.TRAINING_DUMMY.get(), id);
        this.dummy = dummy;
        this.dummyId = dummy.getId();
        addSlots(new EquipmentContainer(dummy), inventory);
    }

    /** Slot positions are relative to the screen's equipment panel. */
    public static final int EQUIP_X = 108, EQUIP_Y = 34, INV_X = 108, INV_Y = 121;

    private void addSlots(Container equipment, Inventory inventory) {
        BooleanSupplier visible = () -> slotsVisible;
        for (int i = 0; i < EQUIPMENT; i++) {
            int x = i < 4 ? EQUIP_X : EQUIP_X + 54;
            int y = i < 4 ? EQUIP_Y + i * 18 : EQUIP_Y + (i - 4) * 18 + 9;
            addSlot(new EquipmentSlotView(equipment, i, x, y, visible, inventory.player));
        }
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 9; col++)
                addSlot(new ToggledSlot(inventory, col + row * 9 + 9, INV_X + col * 18, INV_Y + row * 18, visible));
        for (int col = 0; col < 9; col++) addSlot(new ToggledSlot(inventory, col, INV_X + col * 18, INV_Y + 58, visible));
    }

    @Nullable
    public TrainingDummy dummy() { return dummy; }

    public int dummyId() { return dummyId; }

    @Override
    public boolean stillValid(Player player) {
        return dummy != null && dummy.isAlive() && !dummy.isRemoved() && dummy.level() == player.level()
                && player.distanceToSqr(dummy) <= TrainingDummy.USE_DISTANCE * TrainingDummy.USE_DISTANCE;
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < EQUIPMENT) {
            if (!moveItemStackTo(stack, PLAYER_START, PLAYER_END, true)) return ItemStack.EMPTY;
        } else {
            boolean moved = false;
            for (int i = 0; i < EQUIPMENT && !moved; i++) {
                Slot target = slots.get(i);
                if (!target.hasItem() && target.mayPlace(stack)) moved = moveItemStackTo(stack, i, i + 1, false);
            }
            if (!moved) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return copy;
    }

    private static class ToggledSlot extends Slot {
        private final BooleanSupplier visible;

        ToggledSlot(Container container, int index, int x, int y, BooleanSupplier visible) {
            super(container, index, x, y);
            this.visible = visible;
        }

        @Override
        public boolean isActive() { return visible.getAsBoolean(); }
    }

    private static final class EquipmentSlotView extends ToggledSlot {
        private final EquipmentSlot equipment;
        private final Player player;

        EquipmentSlotView(Container container, int index, int x, int y, BooleanSupplier visible, Player player) {
            super(container, index, x, y, visible);
            this.equipment = TrainingDummy.SLOTS[index];
            this.player = player;
            if (EMPTY_ICONS[index] != null) setBackground(InventoryMenu.BLOCK_ATLAS, EMPTY_ICONS[index]);
        }

        @Override
        public int getMaxStackSize() { return 1; }

        @Override
        public boolean mayPlace(ItemStack stack) {
            if (equipment.getType() == EquipmentSlot.Type.HAND) return true;
            // Any living entity resolves the item's equipment slot the same way; the player exists on both sides.
            return stack.canEquip(equipment, player);
        }
    }

    /** Server view of the dummy's equipment; every write is a player edit that ends the running round. */
    private static final class EquipmentContainer implements Container {
        private final TrainingDummy dummy;

        EquipmentContainer(TrainingDummy dummy) { this.dummy = dummy; }

        @Override
        public int getContainerSize() { return EQUIPMENT; }

        @Override
        public boolean isEmpty() {
            for (EquipmentSlot slot : TrainingDummy.SLOTS) if (!dummy.getItemBySlot(slot).isEmpty()) return false;
            return true;
        }

        @Override
        public ItemStack getItem(int index) { return dummy.getItemBySlot(TrainingDummy.SLOTS[index]); }

        @Override
        public ItemStack removeItem(int index, int count) {
            ItemStack current = getItem(index);
            if (current.isEmpty() || count <= 0) return ItemStack.EMPTY;
            ItemStack rest = current.copy();
            ItemStack taken = rest.split(count);
            dummy.equipFromMenu(TrainingDummy.SLOTS[index], rest);
            return taken;
        }

        @Override
        public ItemStack removeItemNoUpdate(int index) {
            ItemStack current = getItem(index);
            dummy.equipFromMenu(TrainingDummy.SLOTS[index], ItemStack.EMPTY);
            return current;
        }

        @Override
        public void setItem(int index, ItemStack stack) { dummy.equipFromMenu(TrainingDummy.SLOTS[index], stack); }

        @Override
        public int getMaxStackSize() { return 1; }

        @Override
        public void setChanged() {}

        @Override
        public boolean stillValid(Player player) { return dummy.isAlive(); }

        @Override
        public void clearContent() {
            for (EquipmentSlot slot : TrainingDummy.SLOTS) dummy.equipFromMenu(slot, ItemStack.EMPTY);
        }
    }
}
