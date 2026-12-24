package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import appeng.blockentity.misc.InscriberBlockEntity;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

public final class MachineAccess {
    private MachineAccess() {
    }

    public static boolean isAutomatable(ServerLevel level, BlockPos position) {
        return TouhouAltarAccess.supports(level,position) || !handlers(level, position).isEmpty()
                || level.getBlockEntity(position) instanceof InscriberBlockEntity;
    }

    public static long insertCapacity(ServerLevel level, BlockPos position, ItemStack template, long limit) {
        long best = 0;
        for (IItemHandler handler : handlers(level, position)) {
            best = Math.max(best, simulatedInsert(handler, template, limit));
        }
        return best;
    }

    public static long insert(ServerLevel level, BlockPos position, ItemStack template, long amount) {
        IItemHandler selected = null;
        long best = 0;
        for (IItemHandler handler : handlers(level, position)) {
            long capacity = simulatedInsert(handler, template, amount);
            if (capacity > best) {
                best = capacity;
                selected = handler;
            }
        }
        if (selected == null) return 0;
        long inserted = 0;
        for (int slot = 0; slot < selected.getSlots() && inserted < amount; slot++) {
            int request = (int) Math.min(Integer.MAX_VALUE, amount - inserted);
            ItemStack remainder = selected.insertItem(slot, template.copyWithCount(request), false);
            inserted += request - remainder.getCount();
        }
        return inserted;
    }

    public static long countExtractable(ServerLevel level, BlockPos position, Item item) {
        return countExtractable(level, position, item.getDefaultInstance());
    }

    public static long countExtractable(ServerLevel level, BlockPos position, ItemStack template) {
        long best = 0;
        for (IItemHandler handler : handlers(level, position)) {
            long count = 0;
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                ItemStack visible = handler.getStackInSlot(slot);
                if (!visible.isEmpty() && ItemStack.isSameItemSameComponents(visible, template)) {
                    ItemStack simulated = handler.extractItem(slot, visible.getCount(), true);
                    if (ItemStack.isSameItemSameComponents(simulated, template)) count += simulated.getCount();
                }
            }
            best = Math.max(best, count);
        }
        return best;
    }

    /** Visible output is an upper bound, not a simulated promise. Actual partial extraction is authoritative. */
    public static long countCollectable(ServerLevel level, BlockPos position, ItemStack template) {
        return handlers(level, position).stream().mapToLong(handler -> collectable(handler, template)).max().orElse(0);
    }

    private static long collectable(IItemHandler handler, ItemStack template) {
        long count = 0;
        for (int slot = 0; slot < handler.getSlots(); slot++) {
            ItemStack visible = handler.getStackInSlot(slot);
            if (!visible.isEmpty() && ItemStack.isSameItemSameComponents(visible, template)
                    && !handler.extractItem(slot, visible.getCount(), true).isEmpty()) count += visible.getCount();
        }
        return count;
    }

    public static List<ItemStack> extractBatch(ServerLevel level, BlockPos position, ItemStack template, long amount) {
        IItemHandler selected = null; long best = 0;
        for (var handler : handlers(level, position)) {
            long count = collectable(handler, template);
            if (count > best) { best = count; selected = handler; }
        }
        if (selected == null) return List.of();
        var result = new ArrayList<ItemStack>(); long extracted = 0, deadline = System.nanoTime() + 2_000_000L;
        int calls = 0;
        for (int slot = 0; slot < selected.getSlots() && extracted < amount; slot++) {
            while (extracted < amount) {
                var visible = selected.getStackInSlot(slot);
                if (visible.isEmpty() || !ItemStack.isSameItemSameComponents(visible, template)) break;
                var taken = selected.extractItem(slot, (int)Math.min(Integer.MAX_VALUE, amount - extracted), false);
                if (taken.isEmpty()) break;
                result.add(taken); extracted += taken.getCount();
                if (++calls >= 4096 || System.nanoTime() >= deadline) return List.copyOf(result);
            }
        }
        return List.copyOf(result);
    }

    public static List<ItemStack> extract(ServerLevel level, BlockPos position, Item item, long amount) {
        return extract(level, position, item.getDefaultInstance(), amount);
    }

    public static List<ItemStack> extract(
            ServerLevel level, BlockPos position, ItemStack template, long amount) {
        IItemHandler selected = null;
        long best = 0;
        for (IItemHandler handler : handlers(level, position)) {
            long count = 0;
            for (int slot = 0; slot < handler.getSlots(); slot++) {
                ItemStack visible = handler.getStackInSlot(slot);
                if (!visible.isEmpty() && ItemStack.isSameItemSameComponents(visible, template)) {
                    count += handler.extractItem(slot, visible.getCount(), true).getCount();
                }
            }
            if (count > best) {
                best = count;
                selected = handler;
            }
        }
        if (selected == null) return List.of();
        List<ItemStack> result = new ArrayList<>();
        long extracted = 0;
        for (int slot = 0; slot < selected.getSlots() && extracted < amount; slot++) {
            ItemStack visible = selected.getStackInSlot(slot);
            if (!visible.isEmpty() && ItemStack.isSameItemSameComponents(visible, template)) {
                int request = (int) Math.min(Integer.MAX_VALUE, amount - extracted);
                ItemStack taken = selected.extractItem(slot, request, false);
                if (!taken.isEmpty()) {
                    result.add(taken);
                    extracted += taken.getCount();
                }
            }
        }
        return List.copyOf(result);
    }

    /** Stable generic slot view used by the machine inference panel. */
    public static List<ItemStack> snapshotSlots(ServerLevel level, BlockPos position) {
        IItemHandler handler = displayHandler(level, position);
        if (handler == null) return List.of();
        List<ItemStack> result = new ArrayList<>();
        for (int slot = 0; slot < handler.getSlots() && slot < 256; slot++) {
            result.add(handler.getStackInSlot(slot).copy());
        }
        return List.copyOf(result);
    }

    /** Existing recipe inputs; Ender IO's installed equipment is excluded by native slot declarations. */
    public static List<ItemStack> snapshotInputs(ServerLevel level, BlockPos position) {
        IItemHandler handler = displayHandler(level, position);
        if (handler == null) return List.of();
        List<ItemStack> result = new ArrayList<>();
        boolean nativeEnderIo = net.neoforged.fml.ModList.get().isLoaded("enderio")
                && level.getBlockEntity(position) instanceof com.enderio.enderio.foundation.block.entity.MachineInventoryHolder;
        for (int slot = 0; slot < handler.getSlots() && slot < 256; slot++) {
            if (!recipeInputSlot(level, position, slot)) continue;
            ItemStack visible = handler.getStackInSlot(slot);
            if (!visible.isEmpty() && (nativeEnderIo || handler.isItemValid(slot, visible)))
                result.add(visible.copy());
        }
        return List.copyOf(result);
    }

    public static long insertIntoSlot(
            ServerLevel level, BlockPos position, int slot, ItemStack template, long amount, boolean simulate) {
        if (slot < 0) {
            return simulate ? insertCapacity(level, position, template, amount)
                    : insert(level, position, template, amount);
        }
        IItemHandler handler = displayHandler(level, position);
        if (handler == null || slot >= handler.getSlots() || amount <= 0) return 0;
        int request = (int) Math.min(Math.min(Integer.MAX_VALUE, amount), template.getMaxStackSize());
        ItemStack remainder = handler.insertItem(slot, template.copyWithCount(request), simulate);
        return request - remainder.getCount();
    }

    public static ItemStack extractFromSlot(
            ServerLevel level, BlockPos position, int slot, int amount, boolean simulate) {
        IItemHandler handler = displayHandler(level, position);
        if (handler == null || slot < 0 || slot >= handler.getSlots() || amount <= 0) return ItemStack.EMPTY;
        return handler.extractItem(slot, amount, simulate);
    }

    /**
     * Returns every automation-extractable item in a machine to the attached ME
     * network. Non-extractable upgrade/configuration slots are deliberately left
     * alone. Each slot is committed only after the network accepted the exact
     * stack, so a full network never silently deletes a machine input.
     */
    public static ReclaimResult reclaimItems(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position) {
        IItemHandler handler = displayHandler(level, position);
        return reclaimHandler(player, grid, handler,
                stack -> player.getInventory().placeItemBackInInventory(stack),
                slot -> materialSlot(level, position, slot));
    }

    /** Clear only automation-extractable output slots holding a different item.
     * Input-only slots and the output reserved by the active batch stay intact. */
    static ReclaimResult reclaimUnexpectedOutputItems(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position,
            CraftResource expected) {
        IItemHandler handler = displayHandler(level, position);
        if (handler == null) return new ReclaimResult(true, 0);
        ItemStack target = expected != null && expected.kind() == CraftResource.Kind.ITEM
                ? expected.itemStack(level.registryAccess()) : ItemStack.EMPTY;
        return reclaimHandler(player, grid, handler,
                stack -> player.getInventory().placeItemBackInInventory(stack), slot -> {
                    if (!materialSlot(level, position, slot)) return false;
                    ItemStack visible = handler.getStackInSlot(slot);
                    return !visible.isEmpty() && !handler.isItemValid(slot, visible)
                            && (target.isEmpty() || !ItemStack.isSameItemSameComponents(visible, target));
                });
    }

    private static ReclaimResult reclaimHandler(ServerPlayer player, IGrid grid, IItemHandler handler) {
        return reclaimHandler(player, grid, handler, stack -> player.getInventory().placeItemBackInInventory(stack));
    }

    static ReclaimResult reclaimHandler(ServerPlayer player, IGrid grid, IItemHandler handler,
            java.util.function.Consumer<ItemStack> preserveRemainder) {
        return reclaimHandler(player, grid, handler, preserveRemainder, slot -> true);
    }

    private static ReclaimResult reclaimHandler(ServerPlayer player, IGrid grid, IItemHandler handler,
            java.util.function.Consumer<ItemStack> preserveRemainder,
            java.util.function.IntPredicate selectedSlot) {
        if (handler == null) return new ReclaimResult(true, 0);
        long returned = 0;
        boolean blocked = false;
        int transactions = 0;
        for (int slot = 0; slot < handler.getSlots() && slot < 256; slot++) {
            if (!selectedSlot.test(slot)) continue;
            while (transactions++ < 4_096) {
                ItemStack visible = handler.getStackInSlot(slot);
                if (visible.isEmpty()) break;
                ItemStack extractable = handler.extractItem(
                        slot, Math.min(visible.getCount(), visible.getMaxStackSize()), true);
                AEItemKey key = AEItemKey.of(extractable);
                if (extractable.isEmpty() || key == null) break;
                long accepted = AeStorageAccess.insert(
                        grid, key, extractable.getCount(), true, player);
                if (accepted <= 0) {
                    blocked = true;
                    break;
                }
                ItemStack taken = handler.extractItem(slot, (int) accepted, false);
                if (taken.isEmpty()) {
                    blocked = true;
                    break;
                }
                AEItemKey exact = AEItemKey.of(taken);
                long inserted = exact == null ? 0 : AeStorageAccess.insert(
                        grid, exact, taken.getCount(), false, player);
                returned += inserted;
                if (inserted < taken.getCount()) {
                    ItemStack remainder = taken.copyWithCount((int) (taken.getCount() - inserted));
                    ItemStack leftover = handler.insertItem(slot, remainder, false);
                    if (!leftover.isEmpty()) {
                        preserveRemainder.accept(leftover);
                    }
                    blocked = true;
                    break;
                }
            }
        }
        return new ReclaimResult(!blocked && !hasExtractableItems(handler, selectedSlot), returned);
    }

    private static boolean hasExtractableItems(IItemHandler handler) {
        return hasExtractableItems(handler, slot -> true);
    }

    private static boolean hasExtractableItems(IItemHandler handler,
            java.util.function.IntPredicate selectedSlot) {
        for (int slot = 0; slot < handler.getSlots() && slot < 256; slot++) {
            if (!selectedSlot.test(slot)) continue;
            ItemStack visible = handler.getStackInSlot(slot);
            if (!visible.isEmpty()
                    && (handler.isItemValid(slot, visible)
                        || !handler.extractItem(slot, Math.min(visible.getCount(), 64), true).isEmpty())) {
                return true;
            }
        }
        return false;
    }

    private static long simulatedInsert(IItemHandler handler, ItemStack template, long amount) {
        long accepted = 0;
        for (int slot = 0; slot < handler.getSlots() && accepted < amount; slot++) {
            int request = (int) Math.min(Integer.MAX_VALUE, amount - accepted);
            ItemStack remainder = handler.insertItem(slot, template.copyWithCount(request), true);
            accepted += request - remainder.getCount();
        }
        return accepted;
    }

    static IItemHandler displayHandler(ServerLevel level, BlockPos position) {
        List<IItemHandler> values = handlers(level, position);
        if (values.isEmpty()) return null;
        // The unsided handler is inserted first and usually represents the same
        // complete inventory that the machine screen shows. Prefer it on ties.
        IItemHandler best = values.getFirst();
        for (IItemHandler value : values) {
            if (value.getSlots() > best.getSlots()) best = value;
        }
        return best;
    }

    private static boolean recipeInputSlot(ServerLevel level, BlockPos position, int slot) {
        if (uselessFurnace(level, position)) return slot >= 0 && slot < 9;
        return !net.neoforged.fml.ModList.get().isLoaded("enderio")
                || EnderIoMachineAccess.recipeInputSlot(level, position, slot);
    }

    private static boolean materialSlot(ServerLevel level, BlockPos position, int slot) {
        if (uselessFurnace(level, position)) return slot >= 0 && slot < 18;
        return !net.neoforged.fml.ModList.get().isLoaded("enderio")
                || EnderIoMachineAccess.materialSlot(level, position, slot);
    }

    private static boolean uselessFurnace(ServerLevel level, BlockPos position) {
        var machine = level.getBlockEntity(position);
        return machine != null && machine.getClass().getName().equals(
                "com.sorrowmist.useless.content.blockentities.AdvancedAlloyFurnaceBlockEntity");
    }

    record HandlerView(String address, IItemHandler handler) { }
    static List<IItemHandler> handlers(ServerLevel level, BlockPos position) {
        return views(level, position).stream().map(HandlerView::handler).toList();
    }
    static List<HandlerView> views(ServerLevel level, BlockPos position) {
        if (!level.isLoaded(position)) return List.of();
        if(EvilCraftMachineAccess.supports(level,position))return List.of(new HandlerView("evilcraft:materials",EvilCraftMachineAccess.items(level,position)));
        if(FoodMachineAccess.supports(level,position))return List.of(new HandlerView("food:materials",FoodMachineAccess.items(level,position)));
        if(NaturesAuraMachineAccess.supports(level,position))return List.of(new HandlerView("na:materials",NaturesAuraMachineAccess.items(level,position)));
        if(ForbiddenArcanusMachineAccess.supports(level,position))return List.of(new HandlerView("fa:materials",ForbiddenArcanusMachineAccess.items(level,position)));
        if(OritechMachineAccess.supports(level,position))return List.of(new HandlerView("oritech:materials",OritechMachineAccess.items(level,position)));
        if (PneumaticCraftMachineAccess.routed(level,position)) return PneumaticCraftMachineAccess.views(level,position);
        if (ImmersiveEngineeringMachineAccess.supports(level,position))return List.of(new HandlerView("ie:materials",ImmersiveEngineeringMachineAccess.items(level,position)));
        if (ModernIndustrializationMachineAccess.supports(level,position))
            return List.of(new HandlerView("mi:all",ModernIndustrializationMachineAccess.items(level,position)));
        List<HandlerView> result = new ArrayList<>();
        Set<IItemHandler> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (String address : List.of("item:-1", "container", "item:0", "item:1", "item:2", "item:3", "item:4", "item:5")) {
            var handler = handlerAt(level, position, address);
            if (handler != null && seen.add(handler)) result.add(new HandlerView(address, handler));
        }
        return result;
    }
    static IItemHandler handlerAt(ServerLevel level, BlockPos position, String address) {
        if(address.equals("evilcraft:materials"))return EvilCraftMachineAccess.supports(level,position)?EvilCraftMachineAccess.items(level,position):null;
        if(address.equals("food:materials"))return FoodMachineAccess.supports(level,position)?FoodMachineAccess.items(level,position):null;
        if(address.equals("na:materials"))return NaturesAuraMachineAccess.supports(level,position)?NaturesAuraMachineAccess.items(level,position):null;
        if(address.equals("fa:materials"))return ForbiddenArcanusMachineAccess.supports(level,position)?ForbiddenArcanusMachineAccess.items(level,position):null;
        if(address.equals("oritech:materials"))return OritechMachineAccess.supports(level,position)?OritechMachineAccess.items(level,position):null;
        if (address.startsWith("pnc:")) return PneumaticCraftMachineAccess.handler(level,position,address);
        if (address.equals("ie:materials"))return ImmersiveEngineeringMachineAccess.supports(level,position)?ImmersiveEngineeringMachineAccess.items(level,position):null;
        if (address.equals("mi:all")) return ModernIndustrializationMachineAccess.supports(level,position)
                ? ModernIndustrializationMachineAccess.items(level,position) : null;
        boolean ae = level.getBlockEntity(position) instanceof appeng.blockentity.AEBaseInvBlockEntity;
        if (address.equals("container")) return !ae && level.getBlockEntity(position) instanceof Container c ? new InvWrapper(c) : null;
        if (!address.startsWith("item:")) return null;
        int ordinal = Integer.parseInt(address.substring(5));
        if (ordinal < -1 || ordinal > 5 || ae && ordinal == -1) return null;
        Direction side = ordinal < 0 ? null : Direction.from3DDataValue(ordinal);
        var handler = level.getCapability(Capabilities.ItemHandler.BLOCK, position, side);
        if (handler == null && side != null && level.getBlockEntity(position) instanceof appeng.blockentity.AEBaseInvBlockEntity machine)
            return machine instanceof appeng.blockentity.misc.CondenserBlockEntity condenser
                    ? condenser.getExternalInv().toItemHandler() : machine.getExposedItemHandler(side);
        return handler;
    }

    public record ReclaimResult(boolean complete, long returned) {
    }
}
