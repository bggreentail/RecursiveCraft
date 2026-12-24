package dev.recursivecraft.runtime;

import mekanism.common.inventory.container.slot.InventoryContainerSlot;
import net.minecraft.world.inventory.Slot;

/** Mek uses one empty Container for unrelated inputs, outputs and upgrade slots. */
final class MekanismInferenceSlots {
    static boolean isMekanism(Slot slot) {return slot instanceof InventoryContainerSlot;}
    static boolean sameGroup(Slot left,Slot right) {
        if(!(left instanceof InventoryContainerSlot a) || !(right instanceof InventoryContainerSlot b))return false;
        return a.getInventorySlot()!=b.getInventorySlot()
                && a.getSlotType()==b.getSlotType()
                && a.getSlotOverlay()==b.getSlotOverlay()
                && a.getInventorySlot().getClass()==b.getInventorySlot().getClass();
    }
}
