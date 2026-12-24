package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/** Material slots only. Optional native adapters retain the machine's own inventory callbacks. */
final class MachineMaterialAccess {
    private MachineMaterialAccess() { }
    static boolean titanium(ServerLevel level, BlockPos pos) {
        return ModList.get().isLoaded("titanium") && Titanium.supports(level, pos);
    }
    static Map<CraftResource, Long> inputs(ServerLevel level, BlockPos pos) {
        if(TouhouAltarAccess.supports(level,pos))return TouhouAltarAccess.inputs(level,pos);
        if(EvilCraftMachineAccess.supports(level,pos))return EvilCraftMachineAccess.inputs(level,pos);
        if(FoodMachineAccess.supports(level,pos))return FoodMachineAccess.inputs(level,pos);
        if(NaturesAuraMachineAccess.supports(level,pos))return NaturesAuraMachineAccess.inputs(level,pos);
        if(ForbiddenArcanusMachineAccess.supports(level,pos))return ForbiddenArcanusMachineAccess.inputs(level,pos);
        if(OritechMachineAccess.supports(level,pos))return OritechMachineAccess.inputs(level,pos);
        if (PneumaticCraftMachineAccess.routed(level,pos)) return PneumaticCraftMachineAccess.inputs(level,pos);
        if (ImmersiveEngineeringMachineAccess.supports(level,pos))return ImmersiveEngineeringMachineAccess.inputs(level,pos);
        if (ModernIndustrializationMachineAccess.supports(level,pos)) return ModernIndustrializationMachineAccess.inputs(level,pos);
        if (titanium(level, pos)) return Titanium.inputs(level, pos);
        Map<CraftResource, Long> result = new LinkedHashMap<>(CapabilityMachineAccess.snapshotFluids(level, pos));
        for (ItemStack stack : MachineAccess.snapshotInputs(level, pos))
            result.merge(CraftResource.item(stack), (long) stack.getCount(), Long::sum);
        return result;
    }
    static MachineExecutor.ReclaimResult reclaim(ServerPlayer player, IGrid grid, ServerLevel level, BlockPos pos) {
        if(NativeOperationJobs.reserved(level,pos)){boolean complete=NativeOperationJobs.cancel(player,grid,level,pos);return new MachineExecutor.ReclaimResult(complete,complete?"":"order.recursivecraft.machine_materials_blocked",0);}
        if(TouhouAltarAccess.supports(level,pos))return TouhouAltarAccess.reclaim(player,grid,level,pos);
        if(EvilCraftMachineAccess.supports(level,pos))return EvilCraftMachineAccess.reclaim(player,grid,level,pos);
        if(FoodMachineAccess.supports(level,pos))return FoodMachineAccess.reclaim(player,grid,level,pos);
        if(NaturesAuraMachineAccess.supports(level,pos))return NaturesAuraMachineAccess.reclaim(player,grid,level,pos);
        if(ForbiddenArcanusMachineAccess.supports(level,pos))return ForbiddenArcanusMachineAccess.reclaim(player,grid,level,pos);
        if(OritechMachineAccess.supports(level,pos))return OritechMachineAccess.reclaim(player,grid,level,pos);
        if (PneumaticCraftMachineAccess.busy(level,pos)) return new MachineExecutor.ReclaimResult(false,"order.recursivecraft.machine_materials_blocked",0);
        if (ImmersiveEngineeringMachineAccess.supports(level,pos))return ImmersiveEngineeringMachineAccess.reclaim(player,grid,level,pos);
        if (ModernIndustrializationMachineAccess.supports(level,pos)) return ModernIndustrializationMachineAccess.reclaim(player,grid,level,pos);
        var items = titanium(level, pos) ? Titanium.reclaim(player, grid, level, pos)
                : MachineAccess.reclaimItems(player, grid, level, pos);
        // Preserve fluids when blocked solids remain: do not leave a half-cleared recipe.
        if (!items.complete()) return new MachineExecutor.ReclaimResult(false,
                "order.recursivecraft.machine_materials_blocked", items.returned());
        var fluids = titanium(level, pos) ? Titanium.reclaimFluids(player, grid, level, pos)
                : CapabilityMachineAccess.reclaimFluids(player, grid, level, pos);
        boolean empty = inputs(level, pos).isEmpty() && CapabilityMachineAccess.snapshotFluids(level, pos).isEmpty();
        return new MachineExecutor.ReclaimResult(fluids.complete() && empty,
                fluids.complete() && empty ? "" : "order.recursivecraft.machine_materials_blocked",
                items.returned() + fluids.returned());
    }

    /** Titanium names are public component IDs, not private fields or NBT mutation. */
    private static final class Titanium {
        static boolean supports(ServerLevel level, BlockPos pos) {
            return level.getBlockEntity(pos) instanceof com.hrznstudio.titanium.block.tile.ActiveTile<?>;
        }
        static boolean input(String name) {
            return name.equals("input") || name.startsWith("input_");
        }
        static boolean material(String name) {
            return input(name) || name.equals("output") || name.startsWith("output_");
        }
        static Map<CraftResource, Long> inputs(ServerLevel level, BlockPos pos) {
            var tile = (com.hrznstudio.titanium.block.tile.ActiveTile<?>) level.getBlockEntity(pos);
            Map<CraftResource, Long> result = new LinkedHashMap<>();
            for (var inv : tile.getMultiInventoryComponent().getInventoryHandlers()) {
                if (!input(inv.getName())) continue;
                for (int i = 0; i < inv.getSlots(); i++) {
                    var stack = inv.getStackInSlot(i);
                    if (!stack.isEmpty()) result.merge(CraftResource.item(stack), (long) stack.getCount(), Long::sum);
                }
            }
            for (var tank : tile.getMultiTankComponent().getTanks()) {
                if (!input(tank.getName())) continue;
                var fluid = tank.getFluid();
                if (!fluid.isEmpty()) result.merge(CraftResource.fluid(fluid.getFluid()), (long) fluid.getAmount(), Long::sum);
            }
            return result;
        }
        static MachineAccess.ReclaimResult reclaim(ServerPlayer player, IGrid grid, ServerLevel level, BlockPos pos) {
            var tile = (com.hrznstudio.titanium.block.tile.ActiveTile<?>) level.getBlockEntity(pos);
            long returned = 0;
            boolean complete = true;
            for (var inv : tile.getMultiInventoryComponent().getInventoryHandlers()) {
                if (!material(inv.getName())) continue;
                // These are exactly the slots used by Titanium's player menu.
                for (var factory : inv.getContainerAddons()) for (var slot : factory.create().getSlots()) {
                    ItemStack visible = slot.getItem().copy();
                    if (visible.isEmpty()) continue;
                    if (!slot.mayPickup(player)) { complete = false; continue; }
                    var key = AEItemKey.of(visible);
                    long accepted = key == null ? 0 : AeStorageAccess.insert(grid, key, visible.getCount(), true, player);
                    if (accepted <= 0) { complete = false; continue; }
                    ItemStack taken = slot.remove((int) Math.min(visible.getCount(), accepted));
                    if (taken.isEmpty()) { complete = false; continue; }
                    slot.onTake(player, taken.copy());
                    var exact = AEItemKey.of(taken);
                    long inserted = exact == null ? 0 : AeStorageAccess.insert(grid, exact, taken.getCount(), false, player);
                    returned += inserted;
                    if (inserted < taken.getCount()) {
                        // Last-resort preservation if ME capacity changed during callbacks.
                        player.getInventory().placeItemBackInInventory(taken.copyWithCount((int) (taken.getCount() - inserted)));
                        complete = false;
                    }
                    if (slot.hasItem()) complete = false;
                }
            }
            tile.markForUpdate();
            return new MachineAccess.ReclaimResult(complete, returned);
        }
        static MachineAccess.ReclaimResult reclaimFluids(ServerPlayer player, IGrid grid, ServerLevel level, BlockPos pos) {
            var tile = (com.hrznstudio.titanium.block.tile.ActiveTile<?>) level.getBlockEntity(pos);
            long returned = 0;
            boolean complete = true;
            for (var tank : tile.getMultiTankComponent().getTanks()) {
                if (!material(tank.getName()) || tank.getFluid().isEmpty()) continue;
                var fluid = tank.getFluid().copy();
                var key = appeng.api.stacks.AEFluidKey.of(fluid.getFluid());
                long accepted = AeStorageAccess.insert(grid, key, fluid.getAmount(), true, player);
                if (accepted < fluid.getAmount()) { complete = false; continue; }
                // Titanium exposes this native recovery API for insert-only tanks. It invokes
                // the normal content-change callback; never edit a field or replace machine NBT.
                var taken = tank.drainForced(fluid, net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
                long inserted = AeStorageAccess.insert(grid, key, taken.getAmount(), false, player);
                returned += inserted;
                if (inserted < taken.getAmount()) {
                    int remaining = taken.getAmount() - (int) inserted;
                    int restored = tank.fillForced(taken.copyWithAmount(remaining),
                            net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE);
                    if (restored != remaining) throw new IllegalStateException("Titanium fluid recovery lost ownership");
                    complete = false;
                }
                if (!tank.getFluid().isEmpty()) complete = false;
            }
            return new MachineAccess.ReclaimResult(complete, returned);
        }
    }
}
