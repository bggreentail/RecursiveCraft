package dev.recursivecraft.runtime;

import appeng.api.AECapabilities;
import appeng.api.behaviors.GenericInternalInventory;
import appeng.api.config.Actionable;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

/** AE machines can expose a generic inventory instead of NeoForge fluid tanks. */
final class AeGenericMachineAccess {
    private AeGenericMachineAccess() { }

    static boolean supports(ServerLevel level, BlockPos position) {
        return !inventories(level, position).isEmpty();
    }

    static long insert(ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        AEKey key = AeStorageAccess.key(resource, level.registryAccess());
        if (key == null || amount <= 0) return 0;
        GenericInternalInventory selected = null;
        long best = 0;
        for (var inventory : inventories(level, position)) {
            if (!inventory.canInsert() || !inventory.isSupportedType(key)) continue;
            long capacity = insert(inventory, key, amount, Actionable.SIMULATE);
            if (capacity > best) { best = capacity; selected = inventory; }
        }
        return simulate || selected == null ? best : insert(selected, key, amount, Actionable.MODULATE);
    }

    private static long insert(GenericInternalInventory inventory, AEKey key, long amount, Actionable mode) {
        long inserted = 0;
        for (int slot = 0; slot < inventory.size() && inserted < amount; slot++) {
            if (inventory.isAllowedIn(slot, key)) inserted += inventory.insert(slot, key, amount - inserted, mode);
        }
        return inserted;
    }

    static long extract(ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        AEKey key = AeStorageAccess.key(resource, level.registryAccess());
        if (key == null || amount <= 0) return 0;
        GenericInternalInventory selected = null;
        long best = 0;
        for (var inventory : inventories(level, position)) {
            if (!inventory.canExtract() || !inventory.isSupportedType(key)) continue;
            long available = extract(inventory, key, amount, Actionable.SIMULATE);
            if (available > best) { best = available; selected = inventory; }
        }
        return simulate || selected == null ? best : extract(selected, key, amount, Actionable.MODULATE);
    }

    private static long extract(GenericInternalInventory inventory, AEKey key, long amount, Actionable mode) {
        long extracted = 0;
        for (int slot = 0; slot < inventory.size() && extracted < amount; slot++) {
            if (key.equals(inventory.getKey(slot))) extracted += inventory.extract(slot, key, amount - extracted, mode);
        }
        return extracted;
    }

    static Map<CraftResource, Long> fluids(ServerLevel level, BlockPos position) {
        Map<CraftResource, Long> result = new LinkedHashMap<>();
        for (var inventory : inventories(level, position)) {
            Map<CraftResource, Long> view = new LinkedHashMap<>();
            for (int slot = 0; slot < inventory.size(); slot++) {
                if (inventory.getKey(slot) instanceof AEFluidKey key && inventory.getAmount(slot) > 0) {
                    view.merge(CraftResource.fluid(key.getFluid()), inventory.getAmount(slot), Long::sum);
                }
            }
            view.forEach((key, amount) -> result.merge(key, amount, Math::max));
        }
        return result;
    }

    record InventoryView(String address, GenericInternalInventory inventory) { }
    static List<GenericInternalInventory> inventories(ServerLevel level, BlockPos position) {
        return views(level, position).stream().map(InventoryView::inventory).toList();
    }
    static List<InventoryView> views(ServerLevel level, BlockPos position) {
        if (level == null || !level.isLoaded(position)) return List.of();
        Set<GenericInternalInventory> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<InventoryView> result = new ArrayList<>();
        for (int side = -1; side < 6; side++) {
            String address = "generic:" + side;
            var inventory = inventoryAt(level, position, address);
            if (inventory != null && seen.add(inventory)) result.add(new InventoryView(address, inventory));
        }
        return result;
    }
    static GenericInternalInventory inventoryAt(ServerLevel level, BlockPos position, String address) {
        if (!address.startsWith("generic:")) return null;
        int side = Integer.parseInt(address.substring(8));
        if (side < -1 || side > 5) return null;
        return level.getCapability(AECapabilities.GENERIC_INTERNAL_INV, position, side < 0 ? null : Direction.from3DDataValue(side));
    }
}
