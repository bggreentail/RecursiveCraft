package dev.recursivecraft.client;

import net.minecraft.world.inventory.Slot;

/** Physical GUI bounds for overlays on containers whose content uses a local scale. */
interface ContainerScreenGeometry {
    InferencePanelLayout.Rect panelBounds();
    double contentScale();
    InferencePanelLayout.Rect slotBounds(Slot slot);
}
