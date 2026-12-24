package dev.recursivecraft.runtime;

import appeng.api.behaviors.GenericInternalInventory;
import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEFluidKey;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.items.IItemHandler;

/** Plans a complete input batch through public automation slots. No machine names,
 * private tanks, work-state reflection or forced input clearing are involved. */
final class CapabilityInputBatch {
    private final ServerLevel level;
    private final BlockPos position;
    private final Map<CraftResource, Long> amounts;
    private SlotBatchPlan<CraftResource> items, fluids, combined;
    private long operations;
    private CraftResource.Kind blocked = CraftResource.Kind.ITEM;

    CapabilityInputBatch(ServerLevel level, BlockPos position, Map<CraftResource, Long> amounts, long maximum) {
        this.level = level;
        this.position = position;
        this.amounts = amounts;
        var itemInputs = ofKind(CraftResource.Kind.ITEM);
        var fluidInputs = ofKind(CraftResource.Kind.FLUID);
        var itemViews = new ArrayList<List<SlotBatchPlan.Slot<CraftResource>>>();
        for (var view : MachineAccess.views(level, position)) itemViews.add(itemSlots(view.handler(), view.address()));
        var fluidViews = new ArrayList<List<SlotBatchPlan.Slot<CraftResource>>>();
        for (var view : AeGenericMachineAccess.views(level, position)) {
            var inventory = view.inventory();
            var whole = prepare(genericSlots(inventory, null, view.address()), amounts, maximum);
            if (whole.operations() > 0) {
                combined = whole;
                operations = whole.operations();
                return;
            }
            // Never allocate item and fluid plans independently into the same
            // mixed generic inventory: they could claim the same empty slot.
            if (fluidInputs.isEmpty()) itemViews.add(genericSlots(inventory, CraftResource.Kind.ITEM, view.address()));
            fluidViews.add(genericSlots(inventory, CraftResource.Kind.FLUID, view.address()));
        }
        operations = maximum;
        if (!itemInputs.isEmpty()) {
            items = best(itemViews, itemInputs, operations);
            operations = items == null ? 0 : items.operations();
            if (operations == 0) return;
        }
        if (!fluidInputs.isEmpty()) {
            // Generic AE tanks have slot-level insertion. Traditional NeoForge
            // tanks expose fill(), so retain their advertised simulation route.
            fluids = best(fluidViews, fluidInputs, operations);
            long standard = operations;
            for (var input : fluidInputs.entrySet()) standard = Math.min(standard,
                    CapabilityMachineAccess.standardInsertCapacity(level, position, input.getKey(),
                            input.getValue() * standard) / input.getValue());
            if (fluids != null && fluids.operations() >= standard) operations = fluids.operations();
            else { fluids = null; operations = standard; }
            if (operations == 0) { blocked = CraftResource.Kind.FLUID; return; }
        }
        // Both resource kinds must use exactly the same number of operations.
        if (items != null && items.operations() != operations) items = best(itemViews, itemInputs, operations);
    }
    long operations() { return operations; }
    CraftResource.Kind blocked() { return blocked; }
    boolean valid() {
        if (combined != null) return combined.valid();
        if (operations <= 0 || items != null && !items.valid() || fluids != null && !fluids.valid()) return false;
        if (fluids == null) for (var input : ofKind(CraftResource.Kind.FLUID).entrySet()) {
            long requested = input.getValue() * operations;
            if (CapabilityMachineAccess.standardInsertCapacity(level, position, input.getKey(), requested) != requested) return false;
        }
        return true;
    }
    long insert(CraftResource resource, long amount) {
        if (combined != null) return combined.insert(resource);
        if (resource.kind() == CraftResource.Kind.ITEM) return items == null ? 0 : items.insert(resource);
        return fluids == null ? CapabilityMachineAccess.insertStandard(level, position, resource, amount, false) : fluids.insert(resource);
    }
    List<MachineSupplyBatch.Transfer> transfers() {
        var result = new ArrayList<MachineSupplyBatch.Transfer>();
        if (combined != null) addTransfers(result, combined);
        else {
            if (items != null) addTransfers(result, items);
            if (fluids != null) addTransfers(result, fluids);
            else ofKind(CraftResource.Kind.FLUID).forEach((key, amount) -> result.add(
                    new MachineSupplyBatch.Transfer(key, "fluid", -1, -1, amount * operations)));
        }
        return result;
    }
    private void addTransfers(List<MachineSupplyBatch.Transfer> result, SlotBatchPlan<CraftResource> plan) {
        for (var p : plan.placements()) result.add(new MachineSupplyBatch.Transfer(
                p.key(), p.slot().address(), p.slot().index(), p.slot().slots(), p.amount()));
    }
    private Map<CraftResource, Long> ofKind(CraftResource.Kind kind) {
        Map<CraftResource, Long> result = new LinkedHashMap<>();
        amounts.forEach((key, amount) -> { if (key.kind() == kind) result.put(key, amount); });
        return result;
    }
    private SlotBatchPlan<CraftResource> prepare(List<SlotBatchPlan.Slot<CraftResource>> slots,
            Map<CraftResource, Long> inputs, long maximum) {
        if (MachineBatchPolicy.dissolution(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(
                level.getBlockState(position).getBlock())) && inputs.keySet().stream()
                .allMatch(key -> key.kind() == CraftResource.Kind.ITEM))
            return maximum < 1 ? SlotBatchPlan.prepare(slots, inputs, 0) : SlotBatchPlan.distinctUnits(slots, inputs);
        var plan=SlotBatchPlan.prepare(slots, inputs, maximum);
        var machine=level.getBlockEntity(position);
        if(inputs.size()==1 && machine!=null && machine.getClass().getName().equals(
                "com.sakurain.enderio_evolution.common.blockentity.SagMillBlockEntity"))
            return plan.balanced(slots,inputs.keySet().iterator().next());
        return plan;
    }
    private SlotBatchPlan<CraftResource> best(List<List<SlotBatchPlan.Slot<CraftResource>>> views,
            Map<CraftResource, Long> inputs, long maximum) {
        SlotBatchPlan<CraftResource> best = null;
        for (var view : views) {
            var candidate = prepare(view, inputs, maximum);
            if (best == null || candidate.operations() > best.operations()) best = candidate;
            if (candidate.operations() == maximum) break;
        }
        return best;
    }
    private List<SlotBatchPlan.Slot<CraftResource>> itemSlots(IItemHandler handler, String address) {
        var result = new ArrayList<SlotBatchPlan.Slot<CraftResource>>();
        for (int slot = 0; slot < Math.min(256, handler.getSlots()); slot++) {
            final int index = slot;
            result.add(new SlotBatchPlan.Slot<>() {
                public String address() { return address; }
                public int index() { return index; }
                public int slots() { return handler.getSlots(); }
                public long stored() { return handler.getStackInSlot(index).getCount(); }
                public CraftResource key() {
                    var key = AEItemKey.of(handler.getStackInSlot(index));
                    return key == null ? null : CraftResource.item(key.toStack());
                }
                public long capacity(CraftResource key, long amount) { return transfer(key, amount, true); }
                public long insert(CraftResource key, long amount) { return transfer(key, amount, false); }
                private long transfer(CraftResource key, long amount, boolean simulate) {
                    var stack = key.itemStack(level.registryAccess());
                    if (stack.isEmpty()) return 0;
                    // Upgraded inventories may accept stacks larger than the item's normal limit.
                    // Query the public handler with its advertised limit; simulation decides the actual capacity.
                    int requested = (int) Math.min(Math.min(Integer.MAX_VALUE, amount), Math.max(0, handler.getSlotLimit(index)));
                    if (requested <= 0) return 0;
                    return Math.max(0, requested - handler.insertItem(index, stack.copyWithCount(requested), simulate).getCount());
                }
            });
        }
        return result;
    }
    private List<SlotBatchPlan.Slot<CraftResource>> genericSlots(GenericInternalInventory inventory, CraftResource.Kind kind, String address) {
        var result = new ArrayList<SlotBatchPlan.Slot<CraftResource>>();
        for (int slot = 0; slot < Math.min(256, inventory.size()); slot++) {
            final int index = slot;
            result.add(new SlotBatchPlan.Slot<>() {
                public String address() { return address; }
                public int index() { return index; }
                public int slots() { return inventory.size(); }
                public CraftResource key() {
                    var key = inventory.getKey(index);
                    if (key instanceof AEItemKey item) return CraftResource.item(item.toStack());
                    if (key instanceof AEFluidKey fluid) return CraftResource.fluid(fluid.getFluid());
                    return null;
                }
                public long capacity(CraftResource key, long amount) { return transfer(key, amount, Actionable.SIMULATE); }
                public long insert(CraftResource key, long amount) { return transfer(key, amount, Actionable.MODULATE); }
                private long transfer(CraftResource resource, long amount, Actionable mode) {
                    var key = AeStorageAccess.key(resource, level.registryAccess());
                    return key == null || kind != null && resource.kind() != kind || !inventory.canInsert()
                            || !inventory.isSupportedType(key) || !inventory.isAllowedIn(index, key)
                            ? 0 : inventory.insert(index, key, amount, mode);
                }
            });
        }
        return result;
    }
}
