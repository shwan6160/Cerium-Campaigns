package com.cerium.campaigns.minecraft.gui;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * Isolated read-only vanilla 3-row ChestMenu adapter.
 * Blocks all item movement/swapping/pickup and routes top-inventory clicks to a callback.
 * Keeping ChestMenu version-specific overrides isolated here simplifies future MC upgrades.
 */
public final class ReadOnlyChestMenu extends ChestMenu {

    private final int topSize;
    private final IntConsumer onSlotClick;

    public ReadOnlyChestMenu(
            int containerId,
            Inventory playerInventory,
            Container container,
            IntConsumer onSlotClick
    ) {
        super(MenuType.GENERIC_9x3, containerId, playerInventory, container, 3);
        this.topSize = container.getContainerSize();
        this.onSlotClick = Objects.requireNonNull(onSlotClick, "onSlotClick");
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player player) {
        // Never allow any item extraction, swap, or shift-move
        if (slotId >= 0 && slotId < topSize && (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
            onSlotClick.accept(slotId);
        }
        // Resync client inventory state so phantom cursor items never linger
        broadcastFullState();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slotIndex) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return false;
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }
}
