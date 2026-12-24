package dev.recursivecraft.content;

import java.util.function.Predicate;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** Lossless legacy buffer return. Full inventories leave the remainder saved in the machine. */
final class LegacySpawnerEggRecovery {
    static boolean recover(Container eggs, Predicate<ItemStack> transfer) {
        boolean changed = false;
        for(int i=0;i<eggs.getContainerSize();i++) {
            ItemStack source=eggs.getItem(i);if(source.isEmpty())continue;
            int before=source.getCount();transfer.test(source);
            if(source.getCount()==before)continue;
            changed=true;
            if(source.isEmpty())eggs.setItem(i,ItemStack.EMPTY);
        }
        if(changed)eggs.setChanged();
        return changed;
    }
}
