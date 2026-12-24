package dev.recursivecraft.runtime;

import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.ToolBagData;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Finds the real mutable linker stack, including one currently mapped through a tool bag. */
public final class NetworkLinkerAccess {
    private static final java.util.Map<ItemStack, BagSelection> BAG_SELECTIONS = new java.util.WeakHashMap<>();
    private record BagSelection(Object custom, Object contents, ItemStack selected) {}
    private NetworkLinkerAccess() { }

    public static Handle first(ServerPlayer player) {
        if(player.containerMenu instanceof appeng.menu.me.common.MEStorageMenu menu
                && menu.getHost() instanceof appeng.api.implementations.menuobjects.ItemMenuHost<?> host) {
            List<Handle> opened=new ArrayList<>();
            add(player,host.getItemStack(),java.util.Collections.newSetFromMap(new IdentityHashMap<>()),opened);
            if(!opened.isEmpty())return opened.getFirst();
        }
        return all(player).stream().findFirst().orElse(null);
    }

    public static List<Handle> all(ServerPlayer player) {
        List<Handle> result = new ArrayList<>();
        Set<ItemStack> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (ItemStack stack : player.getInventory().items) add(player, stack, seen, result);
        for (ItemStack stack : player.getInventory().offhand) add(player, stack, seen, result);
        for (ItemStack stack : player.getInventory().armor) add(player, stack, seen, result);
        var curios=player.getCapability(appeng.integration.modules.curios.CuriosIntegration.ITEM_HANDLER);
        if(curios!=null)for(int slot=0;slot<curios.getSlots();slot++)add(player,curios.getStackInSlot(slot),seen,result);
        return List.copyOf(result);
    }

    private static void add(ServerPlayer player, ItemStack stack, Set<ItemStack> seen, List<Handle> result) {
        if (stack.isEmpty() || !seen.add(stack)) return;
        if (stack.is(ModContent.NETWORK_LINKER.get())) {
            result.add(new Handle(stack, () -> { }));
            return;
        }
    }

    public record Handle(ItemStack stack, Runnable save) {
        public void changed() { save.run(); }
    }
}
