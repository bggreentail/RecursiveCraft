package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import com.enderio.enderio.foundation.block.entity.MachineInventoryHolder;
import dev.recursivecraft.data.CraftlineSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/** Uses Ender IO's declared output slots, including random/unlisted SAG mill outputs. */
final class EnderIoMachineAccess {
    private static final java.util.Map<net.minecraft.world.level.block.entity.BlockEntity,Long> QUIET=new java.util.WeakHashMap<>();

    /** Native recipe slots only: capacitor, grinding ball and upgrade sockets are machine equipment. */
    static boolean recipeInputSlot(ServerLevel level, BlockPos pos, int slot) {
        var machine = level.getBlockEntity(pos);
        if (!(machine instanceof MachineInventoryHolder holder) || !holder.hasInventory()) return true;
        Boolean declared = evolutionSlot(machine, "isMachineInputSlot", slot);
        if (declared != null) return declared;
        if (machine instanceof com.enderio.enderio.content.machines.slicer.SlicerBlockEntity)
            return com.enderio.enderio.content.machines.slicer.SlicerBlockEntity.INPUTS.contains(slot);
        if (machine instanceof com.enderio.enderio.content.machines.sag_mill.SagMillBlockEntity)
            return com.enderio.enderio.content.machines.sag_mill.SagMillBlockEntity.INPUT.isSlot(slot);
        if (machine instanceof com.enderio.enderio.content.machines.alloy.AlloySmelterBlockEntity)
            return com.enderio.enderio.content.machines.alloy.AlloySmelterBlockEntity.INPUTS.contains(slot);
        var layout = holder.getInventory().getLayout();
        return slot != layout.getCapacitorSlot() && layout.canInsert(slot);
    }

    /** Inputs and outputs may be reclaimed; installed equipment must stay in place. */
    static boolean materialSlot(ServerLevel level, BlockPos pos, int slot) {
        var machine = level.getBlockEntity(pos);
        if (!(machine instanceof MachineInventoryHolder holder) || !holder.hasInventory()) return true;
        Boolean input = evolutionSlot(machine, "isMachineInputSlot", slot);
        if (input != null) return input || Boolean.TRUE.equals(evolutionSlot(machine, "isMachineOutputSlot", slot));
        if (machine instanceof com.enderio.enderio.content.machines.slicer.SlicerBlockEntity)
            return com.enderio.enderio.content.machines.slicer.SlicerBlockEntity.INPUTS.contains(slot)
                    || com.enderio.enderio.content.machines.slicer.SlicerBlockEntity.OUTPUT.isSlot(slot);
        if (machine instanceof com.enderio.enderio.content.machines.sag_mill.SagMillBlockEntity)
            return com.enderio.enderio.content.machines.sag_mill.SagMillBlockEntity.INPUT.isSlot(slot)
                    || com.enderio.enderio.content.machines.sag_mill.SagMillBlockEntity.OUTPUT.contains(slot);
        if (machine instanceof com.enderio.enderio.content.machines.alloy.AlloySmelterBlockEntity)
            return com.enderio.enderio.content.machines.alloy.AlloySmelterBlockEntity.INPUTS.contains(slot)
                    || com.enderio.enderio.content.machines.alloy.AlloySmelterBlockEntity.OUTPUT.isSlot(slot);
        var layout = holder.getInventory().getLayout();
        return slot != layout.getCapacitorSlot() && (layout.canInsert(slot) || layout.canExtract(slot));
    }

    private static Boolean evolutionSlot(Object machine, String method, int slot) {
        if (!machine.getClass().getName().startsWith("com.sakurain.enderio_evolution.")) return null;
        // Evolution's SAG predicates repeat every five slots without a range check.
        // Slot 0 is the grinding ball; after the final work lane are the capacitor
        // and two upgrade sockets. Bound the predicate by the actual lane count.
        if (machine.getClass().getName().equals("com.sakurain.enderio_evolution.common.blockentity.SagMillBlockEntity")) {
            try {
                int lanes = machine.getClass().getField("parallelCount").getInt(machine);
                if (!(machine instanceof MachineInventoryHolder holder) || !holder.hasInventory()
                        || lanes <= 0 || (long) lanes * 5 + 4 > holder.getInventory().getSlots()
                        || slot < 1 || slot > lanes * 5) return false;
                boolean input = (slot - 1) % 5 == 0;
                return method.equals("isMachineInputSlot") ? input : !input;
            } catch (ReflectiveOperationException ignored) { return false; }
        }
        try { return (Boolean) machine.getClass().getMethod(method, int.class).invoke(machine, slot); }
        catch (ReflectiveOperationException ignored) { return false; }
    }

    static boolean probabilisticMachine(ServerLevel level,BlockPos pos) {
        return level.getBlockEntity(pos) instanceof com.enderio.enderio.content.machines.sag_mill.SagMillBlockEntity;
    }
    static void started(ServerLevel level,BlockPos pos){QUIET.remove(level.getBlockEntity(pos));}
    static boolean batchEnded(ServerLevel level,BlockPos pos) {
        if(!(level.getBlockEntity(pos) instanceof com.enderio.enderio.content.machines.sag_mill.SagMillBlockEntity mill))return false;
        // No power/redstone pause is NOT completion. The native task must be gone,
        // with all dispatched inputs consumed, across consecutive server ticks.
        if(!(mill instanceof dev.recursivecraft.mixin.EnderIoSagTaskAccessor access)
                ||access.recursivecraft$taskHost().hasTask()
                ||!com.enderio.enderio.content.machines.sag_mill.SagMillBlockEntity.INPUT.getItemStack(mill).isEmpty()) {
            QUIET.remove(mill);return false;
        }
        long now=level.getGameTime();return now-QUIET.computeIfAbsent(mill,ignored->now)>=2;
    }
    static boolean impossible(ServerLevel level,BlockPos pos,net.minecraft.world.item.crafting.RecipeHolder<?> holder,CraftResource target) {
        if(!(level.getBlockEntity(pos) instanceof com.enderio.enderio.content.machines.sag_mill.SagMillBlockEntity mill)
                ||holder==null||!(holder.value() instanceof com.enderio.enderio.content.machines.sag_mill.SagMillingRecipe recipe))return false;
        var ball=mill.getGrindingBallData();
        double rolls=recipe.bonusType().canMultiply()?ball.outputMultiplier():1;
        double multiplier=recipe.bonusType().doChance()?ball.bonusMultiplier():1;
        return recipe.outputs().stream().filter(output->output.isPresent()&&target.equals(CraftResource.item(output.getItemStack())))
                .noneMatch(output->rolls>0&&output.chance()*multiplier>0);
    }
    static MachineAccess.ReclaimResult collectOutputs(ServerPlayer player, IGrid grid,
            ServerLevel level, BlockPos position, CraftResource primary) {
        if (!(level.getBlockEntity(position) instanceof MachineInventoryHolder holder) || !holder.hasInventory())
            return new MachineAccess.ReclaimResult(true, 0);
        var orderAnchor = OrderSandbox.networkAnchor(grid);
        var candidates = CraftlineSavedData.get(player.server).bindingsAt(level.dimension(), position);
        var binding = candidates.stream().filter(b -> {
            var node = dev.recursivecraft.integration.ae2.AeNetworkLink.loadedNode(player.server, b.networkAnchor());
            return node != null && node.getGrid() == grid;
        }).findFirst().orElse(null);
        var returnAnchor = orderAnchor != null ? orderAnchor : binding == null ? null : binding.networkAnchor();
        if (returnAnchor == null) return new MachineAccess.ReclaimResult(false, 0);
        var inventory = holder.getInventory();
        var layout = inventory.getLayout();
        var automation = inventory.getForSide(null);
        IItemHandler outputs = new IItemHandler() {
            public int getSlots() { return automation.getSlots(); }
            private boolean output(int slot) {
                return layout.canExtract(slot) && !layout.canInsert(slot)
                        && (primary == null || !primary.equals(CraftResource.item(automation.getStackInSlot(slot))));
            }
            public ItemStack getStackInSlot(int slot) { return output(slot) ? automation.getStackInSlot(slot) : ItemStack.EMPTY; }
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                return output(slot) ? automation.extractItem(slot, amount, simulate) : ItemStack.EMPTY;
            }
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                // Restoration only. The public raw inventory retains normal limits and callbacks.
                return inventory.insertItem(slot, stack, simulate);
            }
            public int getSlotLimit(int slot) { return automation.getSlotLimit(slot); }
            public boolean isItemValid(int slot, ItemStack stack) { return false; }
        };
        return MachineAccess.reclaimHandler(player, grid, outputs, stack -> MachineRefunds.giveBack(
                player, grid, returnAnchor, AEItemKey.of(stack), stack.getCount()));
    }
}
