package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;

/** Standard NeoForge item/fluid capability access with no optional-mod dependency. */
final class CapabilityMachineAccess {
    private CapabilityMachineAccess() {
    }

    static boolean supports(ServerLevel level, BlockPos position) {
        return level != null && level.isLoaded(position)
                && (MachineAccess.isAutomatable(level, position) || !fluidHandlers(level, position).isEmpty()
                        || AeGenericMachineAccess.supports(level, position));
    }

    static long insertCapacity(
            ServerLevel level, BlockPos position, CraftResource resource, long amount) {
        return insert(level, position, resource, amount, true);
    }

    static long insert(
            ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        if (resource == null || amount <= 0) return 0;
        long standard = insertStandard(level, position, resource, amount, true);
        long ae = AeGenericMachineAccess.insert(level, position, resource, amount, true);
        return MachineIoRoute.transfer(standard, ae, simulate,
                () -> insertStandard(level, position, resource, amount, false),
                () -> AeGenericMachineAccess.insert(level, position, resource, amount, false));
    }

    static long standardInsertCapacity(ServerLevel level, BlockPos position, CraftResource resource, long amount) {
        return insertStandard(level, position, resource, amount, true);
    }

    static long insertStandard(
            ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        return switch (resource.kind()) {
            case ITEM -> {
                ItemStack stack = resource.itemStack(level.registryAccess());
                yield stack.isEmpty() ? 0
                        : simulate ? MachineAccess.insertCapacity(level, position, stack, amount)
                                : MachineAccess.insert(level, position, stack, amount);
            }
            case FLUID -> insertFluid(level, position, resource, amount, simulate);
            case CHEMICAL, LIGHTNING, EXPERIENCE -> 0;
        };
    }

    static long countExtractable(
            ServerLevel level, BlockPos position, CraftResource resource) {
        if (resource == null) return 0;
        return Math.max(countStandard(level, position, resource),
                AeGenericMachineAccess.extract(level, position, resource, Long.MAX_VALUE, true));
    }

    static long countCollectable(ServerLevel level, BlockPos position, CraftResource resource) {
        if (resource.kind() != CraftResource.Kind.ITEM) return countExtractable(level, position, resource);
        return Math.max(MachineAccess.countCollectable(level, position, resource.itemStack(level.registryAccess())),
                AeGenericMachineAccess.extract(level, position, resource, Long.MAX_VALUE, true));
    }

    static long extractBatch(ServerLevel level, BlockPos position, CraftResource resource, long amount) {
        if (resource.kind() != CraftResource.Kind.ITEM) return extract(level, position, resource, amount, false);
        var stack = resource.itemStack(level.registryAccess());
        long standard = Math.min(amount, MachineAccess.countCollectable(level, position, stack));
        long ae = AeGenericMachineAccess.extract(level, position, resource, amount, true);
        return MachineIoRoute.transfer(standard, ae, false,
                () -> MachineAccess.extractBatch(level, position, stack, amount).stream().mapToLong(ItemStack::getCount).sum(),
                () -> AeGenericMachineAccess.extract(level, position, resource, amount, false));
    }

    private static long countStandard(ServerLevel level, BlockPos position, CraftResource resource) {
        return switch (resource.kind()) {
            case ITEM -> {
                ItemStack stack = resource.itemStack(level.registryAccess());
                yield stack.isEmpty() ? 0 : MachineAccess.countExtractable(level, position, stack);
            }
            case FLUID -> extractFluid(level, position, resource, Long.MAX_VALUE, true);
            case CHEMICAL, LIGHTNING, EXPERIENCE -> 0;
        };
    }

    static long extract(
            ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        if (resource == null || amount <= 0) return 0;
        long standard = extractStandard(level, position, resource, amount, true);
        long ae = AeGenericMachineAccess.extract(level, position, resource, amount, true);
        return MachineIoRoute.transfer(standard, ae, simulate,
                () -> extractStandard(level, position, resource, amount, false),
                () -> AeGenericMachineAccess.extract(level, position, resource, amount, false));
    }

    private static long extractStandard(
            ServerLevel level, BlockPos position, CraftResource resource, long amount, boolean simulate) {
        return switch (resource.kind()) {
            case ITEM -> {
                ItemStack stack = resource.itemStack(level.registryAccess());
                if (stack.isEmpty()) yield 0;
                if (simulate) yield Math.min(amount,
                        MachineAccess.countExtractable(level, position, stack));
                yield MachineAccess.extract(level, position, stack, amount).stream()
                        .mapToLong(ItemStack::getCount).sum();
            }
            case FLUID -> extractFluid(level, position, resource, amount, simulate);
            case CHEMICAL, LIGHTNING, EXPERIENCE -> 0;
        };
    }

    static Map<CraftResource, Long> snapshotFluids(ServerLevel level, BlockPos position) {
        Map<CraftResource, Long> result = new LinkedHashMap<>();
        for (IFluidHandler handler : fluidHandlers(level, position)) {
            Map<CraftResource, Long> oneView = new LinkedHashMap<>();
            for (int tank = 0; tank < handler.getTanks(); tank++) {
                FluidStack stack = handler.getFluidInTank(tank);
                if (!stack.isEmpty()) oneView.merge(CraftResource.fluid(stack.getFluid()),
                        (long) stack.getAmount(), CapabilityMachineAccess::safeAdd);
            }
            oneView.forEach((resource, amount) -> result.merge(resource, amount, Math::max));
        }
        AeGenericMachineAccess.fluids(level, position).forEach((resource, amount) -> result.merge(resource, amount, Math::max));
        return Map.copyOf(result);
    }

    static MachineAccess.ReclaimResult reclaimFluids(
            ServerPlayer player, IGrid grid, ServerLevel level, BlockPos position) {
        long returned = 0;
        boolean complete = true;
        for (var entry : snapshotFluids(level, position).entrySet()) {
            // The public snapshot includes insert-only input tanks. Recovery
            // must measure extractable output, not label locked inputs as a
            // full ME network or force-write a mod's private tank.
            long available = countExtractable(level, position, entry.getKey());
            if (available <= 0) continue;
            AEKey key = AeStorageAccess.key(entry.getKey(), player.registryAccess());
            if (key == null) {
                complete = false;
                continue;
            }
            long accepted = AeStorageAccess.insert(grid, key, available, true, player);
            if (accepted <= 0) {
                complete = false;
                continue;
            }
            long extracted = extract(level, position, entry.getKey(), accepted, false);
            long inserted = AeStorageAccess.insert(grid, key, extracted, false, player);
            if (inserted != extracted) {
                if (inserted > 0) AeStorageAccess.extract(grid, key, inserted, false, player);
                insert(level, position, entry.getKey(), extracted, false);
                complete = false;
            } else {
                returned = safeAdd(returned, inserted);
            }
            if (extracted < available) complete = false;
        }
        return new MachineAccess.ReclaimResult(complete, returned);
    }

    /** Native recovery adapter; normal capability directions remain intact. */
    static MachineAccess.ReclaimResult reclaimFluidHandler(ServerPlayer player,IGrid grid,IFluidHandler handler){
        long returned=0;boolean complete=true;
        for(int tank=0;tank<handler.getTanks();tank++){
            var stored=handler.getFluidInTank(tank).copy();if(stored.isEmpty())continue;
            var key=appeng.api.stacks.AEFluidKey.of(stored.getFluid());
            int accepted=(int)Math.min(stored.getAmount(),AeStorageAccess.insert(grid,key,stored.getAmount(),true,player));
            if(accepted<=0){complete=false;continue;}
            var drained=handler.drain(stored.copyWithAmount(accepted),IFluidHandler.FluidAction.EXECUTE);
            long inserted=AeStorageAccess.insert(grid,key,drained.getAmount(),false,player);
            if(inserted!=drained.getAmount()){
                if(AeStorageAccess.extract(grid,key,inserted,false,player)!=inserted||handler.fill(drained,IFluidHandler.FluidAction.EXECUTE)!=drained.getAmount())
                    throw new IllegalStateException("Native fluid recovery changed during rollback");
                complete=false;
            }else returned+=inserted;
            if(inserted<stored.getAmount())complete=false;
        }return new MachineAccess.ReclaimResult(complete,returned);
    }

    private static long insertFluid(
            ServerLevel level, BlockPos position, CraftResource resource,
            long amount, boolean simulate) {
        Fluid fluid = net.minecraft.core.registries.BuiltInRegistries.FLUID.get(resource.id());
        IFluidHandler selected = null;
        int best = 0;
        int request = (int) Math.min(Integer.MAX_VALUE, amount);
        for (IFluidHandler handler : fluidHandlers(level, position)) {
            int accepted = handler.fill(new FluidStack(fluid, request),
                    IFluidHandler.FluidAction.SIMULATE);
            if (accepted > best) {
                best = accepted;
                selected = handler;
            }
        }
        if (simulate || selected == null || best <= 0) return best;
        return selected.fill(new FluidStack(fluid, Math.min(request, best)),
                IFluidHandler.FluidAction.EXECUTE);
    }

    private static long extractFluid(
            ServerLevel level, BlockPos position, CraftResource resource,
            long amount, boolean simulate) {
        Fluid fluid = net.minecraft.core.registries.BuiltInRegistries.FLUID.get(resource.id());
        IFluidHandler selected = null;
        int best = 0;
        int request = (int) Math.min(Integer.MAX_VALUE, amount);
        for (IFluidHandler handler : fluidHandlers(level, position)) {
            FluidStack drained = handler.drain(new FluidStack(fluid, request),
                    IFluidHandler.FluidAction.SIMULATE);
            if (!drained.isEmpty() && drained.getFluid() == fluid && drained.getAmount() > best) {
                best = drained.getAmount();
                selected = handler;
            }
        }
        if (simulate || selected == null || best <= 0) return best;
        FluidStack drained = selected.drain(new FluidStack(fluid, Math.min(request, best)),
                IFluidHandler.FluidAction.EXECUTE);
        return drained.isEmpty() || drained.getFluid() != fluid ? 0 : drained.getAmount();
    }

    private static List<IFluidHandler> fluidHandlers(ServerLevel level, BlockPos position) {
        if (level == null || !level.isLoaded(position)) return List.of();
        if(EvilCraftMachineAccess.supports(level,position))return List.of(EvilCraftMachineAccess.fluids(level,position));
        if(OritechMachineAccess.supports(level,position))return List.of(OritechMachineAccess.fluids(level,position));
        if (PneumaticCraftMachineAccess.refinery(level,position))return List.of(PneumaticCraftMachineAccess.fluids(level,position));
        if (ImmersiveEngineeringMachineAccess.supports(level,position))return List.of(ImmersiveEngineeringMachineAccess.fluids(level,position));
        if (ModernIndustrializationMachineAccess.supports(level,position))
            return List.of(ModernIndustrializationMachineAccess.fluids(level,position));
        List<IFluidHandler> result = new ArrayList<>();
        Set<IFluidHandler> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        IFluidHandler unsided = level.getCapability(
                Capabilities.FluidHandler.BLOCK, position, null);
        if (unsided != null && seen.add(unsided)) result.add(unsided);
        for (Direction side : Direction.values()) {
            IFluidHandler handler = level.getCapability(
                    Capabilities.FluidHandler.BLOCK, position, side);
            if (handler != null && seen.add(handler)) result.add(handler);
        }
        return List.copyOf(result);
    }

    private static long safeAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }
}
