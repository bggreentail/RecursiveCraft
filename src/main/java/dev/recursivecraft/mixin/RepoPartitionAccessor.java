package dev.recursivecraft.mixin;

import appeng.client.gui.me.common.Repo;
import appeng.menu.me.common.GridInventoryEntry;
import appeng.util.prioritylist.IPartitionList;
import java.util.ArrayList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Keeps AE2's view-cell partition intact when the inline smelting filter is installed. */
@Mixin(value = Repo.class, remap = false)
public interface RepoPartitionAccessor {
    @Accessor("partitionList")
    IPartitionList recursivecraft$getPartitionList();

    @Accessor("pinnedRow")
    ArrayList<GridInventoryEntry> recursivecraft$getPinnedRow();

    @Accessor("view")
    ArrayList<GridInventoryEntry> recursivecraft$getView();
}
