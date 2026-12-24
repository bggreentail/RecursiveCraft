package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import mekanism.api.chemical.IChemicalTank;
import mekanism.api.fluid.IExtendedFluidTank;
import mekanism.api.inventory.IInventorySlot;
import mekanism.common.capabilities.Capabilities;
import mekanism.common.tile.base.TileEntityMekanism;
import mekanism.common.tile.machine.TileEntityRotaryCondensentrator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/** Sided machine IO for item, fluid and Mekanism chemical resources. */
final class MekanismMachineAccess {
    private MekanismMachineAccess() {
    }

    /** World-fluid pickup protection plus the source machine's own owner/security rules. */
    static boolean canPlayerExtract(ServerPlayer player, BlockPos position) {
        var level = player.serverLevel();
        if (!player.isAlive() || player.isSpectator() || !player.mayBuild() || !level.hasChunkAt(position)
                || !level.getWorldBorder().isWithinBounds(position)
                || !player.mayInteract(level, position) || !level.mayInteract(player, position)) return false;
        if (!mekanism.api.security.IBlockSecurityUtils.INSTANCE.canAccess(player, level, position)) return false;
        // Permission probe only: no block removal, menu opening or item use.
        var event = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(
                level, position, level.getBlockState(position), player);
        return !net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event).isCanceled();
    }

    static boolean supports(ServerLevel level, BlockPos position) {
        return isMekanismMachine(level, position)
                || MachineAccess.isAutomatable(level, position)
                || !fluidHandlers(level, position).isEmpty()
                || !chemicalHandlers(level, position).isEmpty();
    }

    static boolean isMekanismMachine(ServerLevel level, BlockPos position) {
        return level != null && level.isLoaded(position)
                && level.getBlockEntity(position) instanceof TileEntityMekanism;
    }

    /** Rotary IO permissions and recipe direction both depend on its native mode. */
    static void prepareOutput(ServerLevel level, BlockPos position, CraftResource output) {
        if (level == null || !level.isLoaded(position) || output == null
                || !(level.getBlockEntity(position) instanceof TileEntityRotaryCondensentrator rotary)) return;
        if (output.kind() != CraftResource.Kind.FLUID && output.kind() != CraftResource.Kind.CHEMICAL) return;
        // Mek 10.7: true consumes fluid and produces chemical; false is the reverse.
        boolean fluidToChemical = output.kind() == CraftResource.Kind.CHEMICAL;
        if (rotary.getMode() != fluidToChemical) rotary.nextMode();
    }

    static long insertCapacity(ServerLevel level, BlockPos position, CraftResource resource, long amount) {
        return insert(level, position, resource, amount, true);
    }

    static long insert(ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        if (amount <= 0) return 0;
        return switch (resource.kind()) {
            case ITEM -> {
                ItemStack stack = resource.itemStack(level.registryAccess());
                if (stack.isEmpty()) yield 0;
                List<IInventorySlot> slots = directItemSlots(level, position);
                yield slots.isEmpty()
                        ? simulate ? MachineAccess.insertCapacity(level, position, stack, amount)
                                : MachineAccess.insert(level, position, stack, amount)
                        : insertItems(slots, stack, amount, simulate);
            }
            case FLUID -> insertFluid(level, position, resource, amount, simulate);
            case LIGHTNING, EXPERIENCE -> 0;
            case CHEMICAL -> insertChemical(level, position, resource, amount, simulate);
        };
    }

    static long countExtractable(ServerLevel level, BlockPos position, CraftResource resource) {
        return switch (resource.kind()) {
            case ITEM -> {
                ItemStack item = resource.itemStack(level.registryAccess());
                if (item.isEmpty()) yield 0;
                List<IInventorySlot> slots = directItemSlots(level, position);
                yield slots.isEmpty() ? MachineAccess.countExtractable(level, position, item)
                        : extractItems(slots, item, Long.MAX_VALUE, true);
            }
            case FLUID -> extractFluid(level, position, resource, Long.MAX_VALUE, true);
            case LIGHTNING, EXPERIENCE -> 0;
            case CHEMICAL -> extractChemical(level, position, resource, Long.MAX_VALUE, true);
        };
    }

    static long countCollectable(ServerLevel level, BlockPos position, CraftResource resource) {
        if (resource.kind() != CraftResource.Kind.ITEM) return countExtractable(level, position, resource);
        var item = resource.itemStack(level.registryAccess());
        var slots = directItemSlots(level, position);
        if (slots.isEmpty()) return MachineAccess.countCollectable(level, position, item);
        long result = 0;
        for (var slot : slots) if (!slot.isEmpty() && ItemStack.isSameItemSameComponents(slot.getStack(), item)
                && !slot.extractItem(slot.getStack().getCount(), Action.SIMULATE, AutomationType.EXTERNAL).isEmpty()) result += slot.getStack().getCount();
        return result;
    }

    static long extractBatch(ServerLevel level, BlockPos position, CraftResource resource, long amount) {
        if (resource.kind() != CraftResource.Kind.ITEM) return extract(level, position, resource, amount, false);
        var item = resource.itemStack(level.registryAccess()); var slots = directItemSlots(level, position);
        if (slots.isEmpty()) return MachineAccess.extractBatch(level, position, item, amount).stream().mapToLong(ItemStack::getCount).sum();
        long extracted = 0, deadline = System.nanoTime() + 2_000_000L; int calls = 0;
        for (var slot : slots) while (extracted < amount && !slot.isEmpty() && ItemStack.isSameItemSameComponents(slot.getStack(), item)) {
            var taken = slot.extractItem((int)Math.min(Integer.MAX_VALUE, amount-extracted), Action.EXECUTE, AutomationType.EXTERNAL);
            if (taken.isEmpty()) break;
            extracted += taken.getCount();
            if (++calls >= 4096 || System.nanoTime() >= deadline) return extracted;
        }
        return extracted;
    }

    static long extract(ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        if (amount <= 0) return 0;
        return switch (resource.kind()) {
            case ITEM -> {
                ItemStack item = resource.itemStack(level.registryAccess());
                if (item.isEmpty()) yield 0;
                List<IInventorySlot> slots = directItemSlots(level, position);
                if (!slots.isEmpty()) yield extractItems(slots, item, amount, simulate);
                if (simulate) yield Math.min(amount, MachineAccess.countExtractable(level, position, item));
                yield MachineAccess.extract(level, position, item, amount).stream()
                        .mapToLong(ItemStack::getCount).sum();
            }
            case FLUID -> extractFluid(level, position, resource, amount, simulate);
            case LIGHTNING, EXPERIENCE -> 0;
            case CHEMICAL -> extractChemical(level, position, resource, amount, simulate);
        };
    }

    /** Current non-item tank contents used by the inference panel's reverse-transfer picker. */
    static Map<CraftResource, Long> snapshotResources(ServerLevel level, BlockPos position) {
        Map<CraftResource, Long> result = new LinkedHashMap<>();
        List<IExtendedFluidTank> directFluids = directFluidTanks(level, position);
        if (!directFluids.isEmpty()) {
            for (IExtendedFluidTank tank : directFluids) {
                FluidStack stack = tank.getFluid();
                if (!stack.isEmpty()) merge(result, CraftResource.fluid(stack.getFluid()), stack.getAmount());
            }
        } else {
            IFluidHandler handler = largestFluidHandler(level, position);
            if (handler != null) {
                for (int tank = 0; tank < handler.getTanks(); tank++) {
                    FluidStack stack = handler.getFluidInTank(tank);
                    if (!stack.isEmpty()) merge(result, CraftResource.fluid(stack.getFluid()), stack.getAmount());
                }
            }
        }

        List<IChemicalTank> directChemicals = directChemicalTanks(level, position);
        if (!directChemicals.isEmpty()) {
            for (IChemicalTank tank : directChemicals) {
                ChemicalStack stack = tank.getStack();
                if (!stack.isEmpty()) merge(result,
                        CraftResource.chemical(stack.getTypeRegistryName()), stack.getAmount());
            }
        } else {
            IChemicalHandler handler = largestChemicalHandler(level, position);
            if (handler != null) {
                for (int tank = 0; tank < handler.getChemicalTanks(); tank++) {
                    ChemicalStack stack = handler.getChemicalInTank(tank);
                    if (!stack.isEmpty()) merge(result,
                            CraftResource.chemical(stack.getTypeRegistryName()), stack.getAmount());
                }
            }
        }
        return Map.copyOf(result);
    }

    /** Returns direct Mekanism item/fluid/chemical contents to ME storage. */
    static MachineAccess.ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position) {
        return reclaimAll(player, grid, level, position, true);
    }

    static MachineAccess.ReclaimResult reclaimAll(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position, boolean force) {
        long returned = 0;
        boolean complete = true;
        // Explicit reclaim/cancellation has the same native permissions as removing inputs in the GUI.
        // Normal collection and pre-feed cleanup retain external automation permissions.
        var automation = force ? AutomationType.MANUAL : AutomationType.EXTERNAL;

        for (IInventorySlot slot : directItemSlots(level, position)) {
            int guard = 0;
            while (guard++ < 256) {
                ItemStack visible = slot.getStack();
                if (visible.isEmpty()) break;
                ItemStack simulated = slot.extractItem(
                        visible.getCount(), Action.SIMULATE, automation);
                AEItemKey key = AEItemKey.of(simulated);
                if (simulated.isEmpty() || key == null) { if (force) complete = false; break; }
                long accepted = AeStorageAccess.insert(grid, key, simulated.getCount(), true, player);
                if (accepted <= 0) {
                    complete = false;
                    break;
                }
                ItemStack taken = slot.extractItem(
                        (int) accepted, Action.EXECUTE, automation);
                AEItemKey exact = AEItemKey.of(taken);
                long inserted = exact == null ? 0
                        : AeStorageAccess.insert(grid, exact, taken.getCount(), false, player);
                returned += inserted;
                if (inserted < taken.getCount()) {
                    ItemStack remainder = taken.copyWithCount((int) (taken.getCount() - inserted));
                    var rejected = slot.insertItem(remainder, Action.EXECUTE, automation);
                    if (!rejected.isEmpty()) {
                        var restored = slot.getStack().copy();
                        if (restored.isEmpty()) restored = rejected.copy(); else restored.grow(rejected.getCount());
                        slot.setStack(restored);
                    }
                    complete = false;
                    break;
                }
            }
        }

        if (force && isMekanismMachine(level, position)) {
            for (var tank : directFluidTanks(level, position)) {
                var original = tank.getFluid().copy();
                if (original.isEmpty()) continue;
                var key = appeng.api.stacks.AEFluidKey.of(original);
                var result = reclaimTank(player, grid, key, original.getAmount(),
                        amount -> tank.extract((int) amount, Action.EXECUTE, AutomationType.MANUAL).getAmount(),
                        amount -> { var restored = original.copy(); restored.setAmount(tank.getFluidAmount() + (int) amount); tank.setStack(restored); });
                returned += result.returned(); complete &= result.complete();
            }
            for (var tank : directChemicalTanks(level, position)) {
                var original = tank.getStack().copy();
                if (original.isEmpty()) continue;
                var key = AeStorageAccess.key(CraftResource.chemical(original.getTypeRegistryName()), player.registryAccess());
                var result = reclaimTank(player, grid, key, original.getAmount(),
                        amount -> tank.extract(amount, Action.EXECUTE, AutomationType.MANUAL).getAmount(),
                        amount -> { var restored = original.copy(); restored.setAmount(tank.getStored() + amount); tank.setStack(restored); });
                returned += result.returned(); complete &= result.complete();
            }
            return new MachineAccess.ReclaimResult(complete, returned);
        }
        for (var entry : snapshotResources(level, position).entrySet()) {
            CraftResource resource = entry.getKey();
            long amount = entry.getValue();
            AEKey key = AeStorageAccess.key(resource, player.registryAccess());
            if (key == null) {
                complete = false;
                continue;
            }
            long accepted = AeStorageAccess.insert(grid, key, amount, true, player);
            if (accepted <= 0) {
                complete = false;
                continue;
            }
            long extracted = extract(level, position, resource, accepted, false);
            long inserted = AeStorageAccess.insert(grid, key, extracted, false, player);
            returned += inserted;
            if (inserted < extracted) {
                if (inserted > 0) {
                    AeStorageAccess.extract(grid, key, inserted, false, player);
                    returned -= inserted;
                }
                insert(level, position, resource, extracted, false);
                complete = false;
            }
            if (extracted < amount) complete = false;
        }
        return new MachineAccess.ReclaimResult(complete, returned);
    }

    private static MachineAccess.ReclaimResult reclaimTank(ServerPlayer player, IGrid grid, AEKey key,
            long amount, java.util.function.LongUnaryOperator take, java.util.function.LongConsumer restore) {
        if (key == null) return new MachineAccess.ReclaimResult(false, 0);
        long accepted = AeStorageAccess.insert(grid, key, amount, true, player);
        if (accepted <= 0) return new MachineAccess.ReclaimResult(false, 0);
        long taken = take.applyAsLong(accepted);
        long inserted = AeStorageAccess.insert(grid, key, taken, false, player);
        if (inserted < taken) restore.accept(taken - inserted);
        return new MachineAccess.ReclaimResult(inserted == amount, inserted);
    }

    private static IFluidHandler largestFluidHandler(ServerLevel level, BlockPos position) {
        IFluidHandler best = null;
        for (IFluidHandler handler : fluidHandlers(level, position)) {
            if (best == null || handler.getTanks() > best.getTanks()) best = handler;
        }
        return best;
    }

    private static IChemicalHandler largestChemicalHandler(ServerLevel level, BlockPos position) {
        IChemicalHandler best = null;
        for (IChemicalHandler handler : chemicalHandlers(level, position)) {
            if (best == null || handler.getChemicalTanks() > best.getChemicalTanks()) best = handler;
        }
        return best;
    }

    private static void merge(Map<CraftResource, Long> values, CraftResource resource, long amount) {
        if (resource == null || amount <= 0) return;
        values.merge(resource, amount,
                (left, right) -> left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right);
    }

    private static long insertFluid(
            ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        Fluid fluid = BuiltInRegistries.FLUID.get(resource.id());
        List<IExtendedFluidTank> tanks = directFluidTanks(level, position);
        if (!tanks.isEmpty()) {
            IExtendedFluidTank selected = null;
            int best = 0;
            for (IExtendedFluidTank tank : tanks) {
                int request = (int) Math.min(Integer.MAX_VALUE, amount);
                FluidStack remainder = tank.insert(new FluidStack(fluid, request),
                        Action.SIMULATE, AutomationType.EXTERNAL);
                int accepted = request - remainder.getAmount();
                if (accepted > best) {
                    best = accepted;
                    selected = tank;
                }
            }
            if (simulate || selected == null) return best;
            int request = (int) Math.min(best, amount);
            FluidStack remainder = selected.insert(new FluidStack(fluid, request),
                    Action.EXECUTE, AutomationType.EXTERNAL);
            return request - remainder.getAmount();
        }
        long accepted = 0;
        for (IFluidHandler handler : fluidHandlers(level, position)) {
            int request = (int) Math.min(Integer.MAX_VALUE, amount - accepted);
            if (request <= 0) break;
            accepted += handler.fill(new FluidStack(fluid, request),
                    simulate ? IFluidHandler.FluidAction.SIMULATE : IFluidHandler.FluidAction.EXECUTE);
        }
        return accepted;
    }

    private static long extractFluid(
            ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        Fluid fluid = BuiltInRegistries.FLUID.get(resource.id());
        List<IExtendedFluidTank> tanks = directFluidTanks(level, position);
        if (!tanks.isEmpty()) {
            long extracted = 0;
            for (IExtendedFluidTank tank : tanks) {
                if (tank.isEmpty() || tank.getFluid().getFluid() != fluid) continue;
                int request = (int) Math.min(Integer.MAX_VALUE, amount - extracted);
                if (request <= 0) break;
                FluidStack drained = tank.extract(request,
                        simulate ? Action.SIMULATE : Action.EXECUTE, AutomationType.EXTERNAL);
                if (!drained.isEmpty() && drained.getFluid() == fluid) extracted += drained.getAmount();
            }
            return extracted;
        }
        long extracted = 0;
        for (IFluidHandler handler : fluidHandlers(level, position)) {
            int request = (int) Math.min(Integer.MAX_VALUE, amount - extracted);
            if (request <= 0) break;
            FluidStack drained = handler.drain(new FluidStack(fluid, request),
                    simulate ? IFluidHandler.FluidAction.SIMULATE : IFluidHandler.FluidAction.EXECUTE);
            if (!drained.isEmpty() && drained.getFluid() == fluid) extracted += drained.getAmount();
        }
        return extracted;
    }

    private static long insertChemical(
            ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        Chemical chemical = MekanismAPI.CHEMICAL_REGISTRY.get(resource.id());
        if (chemical == null || chemical == MekanismAPI.EMPTY_CHEMICAL) return 0;
        List<IChemicalTank> tanks = directChemicalTanks(level, position);
        if (!tanks.isEmpty()) {
            IChemicalTank selected = null;
            long best = 0;
            for (IChemicalTank tank : tanks) {
                long request = amount;
                ChemicalStack remainder = tank.insert(new ChemicalStack(chemical, request),
                        Action.SIMULATE, AutomationType.EXTERNAL);
                long accepted = request - remainder.getAmount();
                if (accepted > best) {
                    best = accepted;
                    selected = tank;
                }
            }
            if (simulate || selected == null) return best;
            long request = Math.min(best, amount);
            ChemicalStack remainder = selected.insert(new ChemicalStack(chemical, request),
                    Action.EXECUTE, AutomationType.EXTERNAL);
            return request - remainder.getAmount();
        }
        long accepted = 0;
        for (IChemicalHandler handler : chemicalHandlers(level, position)) {
            long request = amount - accepted;
            if (request <= 0) break;
            ChemicalStack remainder = handler.insertChemical(
                    new ChemicalStack(chemical, request), simulate ? Action.SIMULATE : Action.EXECUTE);
            accepted += request - remainder.getAmount();
        }
        return accepted;
    }

    private static long extractChemical(
            ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        Chemical chemical = MekanismAPI.CHEMICAL_REGISTRY.get(resource.id());
        if (chemical == null || chemical == MekanismAPI.EMPTY_CHEMICAL) return 0;
        List<IChemicalTank> tanks = directChemicalTanks(level, position);
        if (!tanks.isEmpty()) {
            long extracted = 0;
            for (IChemicalTank tank : tanks) {
                if (tank.isEmpty() || tank.getType() != chemical) continue;
                long request = amount - extracted;
                if (request <= 0) break;
                ChemicalStack drained = tank.extract(request,
                        simulate ? Action.SIMULATE : Action.EXECUTE, AutomationType.EXTERNAL);
                if (!drained.isEmpty() && drained.getChemical() == chemical) extracted += drained.getAmount();
            }
            return extracted;
        }
        long extracted = 0;
        for (IChemicalHandler handler : chemicalHandlers(level, position)) {
            long request = amount - extracted;
            if (request <= 0) break;
            ChemicalStack drained = handler.extractChemical(
                    new ChemicalStack(chemical, request), simulate ? Action.SIMULATE : Action.EXECUTE);
            if (!drained.isEmpty() && drained.getChemical() == chemical) extracted += drained.getAmount();
        }
        return extracted;
    }

    private static List<IFluidHandler> fluidHandlers(ServerLevel level, BlockPos position) {
        List<IFluidHandler> result = new ArrayList<>();
        Set<IFluidHandler> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        IFluidHandler unsided = level.getCapability(
                net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK, position, null);
        if (unsided != null && seen.add(unsided)) result.add(unsided);
        for (Direction side : Direction.values()) {
            IFluidHandler handler = level.getCapability(
                    net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK, position, side);
            if (handler != null && seen.add(handler)) result.add(handler);
        }
        return result;
    }

    private static List<IChemicalHandler> chemicalHandlers(ServerLevel level, BlockPos position) {
        List<IChemicalHandler> result = new ArrayList<>();
        Set<IChemicalHandler> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        IChemicalHandler unsided = level.getCapability(Capabilities.CHEMICAL.block(), position, null);
        if (unsided != null && seen.add(unsided)) result.add(unsided);
        for (Direction side : Direction.values()) {
            IChemicalHandler handler = level.getCapability(Capabilities.CHEMICAL.block(), position, side);
            if (handler != null && seen.add(handler)) result.add(handler);
        }
        return result;
    }

    static boolean recoverConversionInput(ServerPlayer player,IGrid grid,net.minecraft.core.GlobalPos anchor,
            ServerLevel level,BlockPos position,mekanism.api.recipes.ingredients.ItemStackIngredient ingredient,long amount){
        if(amount<=0)return false;
        var slots=directItemSlots(level,position);long available=0;
        for(var slot:slots)if(ingredient.testType(slot.getStack()))available+=slot.extractItem(slot.getCount(),Action.SIMULATE,AutomationType.MANUAL).getCount();
        if(available<amount)return false;
        long left=amount;
        var removed=new java.util.LinkedHashMap<IInventorySlot,ItemStack>();
        for(var slot:slots)if(left>0&&ingredient.testType(slot.getStack())){
            var stack=slot.extractItem((int)Math.min(Integer.MAX_VALUE,left),Action.EXECUTE,AutomationType.MANUAL);
            if(!stack.isEmpty()){removed.put(slot,stack);left-=stack.getCount();}
        }
        if(left>0){
            // No AE mutation until every stranded input was taken. Restore exact source slots.
            removed.forEach((slot,stack)->{var restored=slot.getStack().copy();if(restored.isEmpty())restored=stack.copy();else restored.grow(stack.getCount());slot.setStack(restored);});
            return false;
        }
        // A concurrent capacity change must not lose resources or strand a partially recovered wait.
        removed.values().forEach(stack->MachineRefunds.giveBack(player,grid,anchor,AEItemKey.of(stack),stack.getCount()));
        return true;
    }

    private static List<IInventorySlot> directItemSlots(ServerLevel level, BlockPos position) {
        if (level.getBlockEntity(position) instanceof TileEntityMekanism tile) {
            return tile.getInventorySlots(null);
        }
        return List.of();
    }

    private static List<IExtendedFluidTank> directFluidTanks(ServerLevel level, BlockPos position) {
        if (level.getBlockEntity(position) instanceof TileEntityMekanism tile) {
            return tile.getFluidTanks(null);
        }
        return List.of();
    }

    private static List<IChemicalTank> directChemicalTanks(ServerLevel level, BlockPos position) {
        if (level.getBlockEntity(position) instanceof TileEntityMekanism tile) {
            return tile.getChemicalTanks(null);
        }
        return List.of();
    }

    static long insertItems(
            List<IInventorySlot> slots, ItemStack template, long amount, boolean simulate) {
        long inserted = 0;
        for (IInventorySlot slot : slots) {
            int request = (int) Math.min(Integer.MAX_VALUE, amount - inserted);
            if (request <= 0) break;
            ItemStack remainder = slot.insertItem(template.copyWithCount(request),
                    simulate ? Action.SIMULATE : Action.EXECUTE, AutomationType.EXTERNAL);
            inserted += request - remainder.getCount();
        }
        return inserted;
    }

    private static long extractItems(
            List<IInventorySlot> slots, ItemStack item, long amount, boolean simulate) {
        long extracted = 0;
        for (IInventorySlot slot : slots) {
            ItemStack stack = slot.getStack();
            if (stack.isEmpty() || !ItemStack.isSameItemSameComponents(stack,item)) continue;
            int request = (int) Math.min(stack.getCount(), Math.min(Integer.MAX_VALUE, amount - extracted));
            if (request <= 0) break;
            ItemStack taken = slot.extractItem(request,
                    simulate ? Action.SIMULATE : Action.EXECUTE, AutomationType.EXTERNAL);
            if (!taken.isEmpty() && ItemStack.isSameItemSameComponents(taken,item)) extracted += taken.getCount();
        }
        return extracted;
    }
}
