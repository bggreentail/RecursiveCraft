package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;

/** Native brewing with owned, persistent supplies and distinct reagent/fuel slots. */
final class BrewingExecutor {
    private BrewingExecutor() { }

    static MachineExecutor.FeedResult feed(ServerPlayer player, IGrid grid, MachineBinding binding,
            RecipeSpec<CraftResource> spec, List<CraftResource> preferred, long requested) {
        if (spec == null || spec.outputCount() != 3 || requested < 1)
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        ServerLevel level = player.server.getLevel(binding.dimension());
        if (level == null || !level.isLoaded(binding.position())
                || !binding.blockId().equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(binding.position()).getBlock()))
                || !(level.getBlockEntity(binding.position()) instanceof BrewingStandBlockEntity stand))
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        var state = stand.saveWithoutMetadata(level.registryAccess());
        if (state.getShort("BrewTime") > 0)
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_processing");
        for (int slot = 0; slot < 4; slot++) if (!stand.getItem(slot).isEmpty())
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
        if (!stand.getItem(4).isEmpty() && !stand.getItem(4).is(Items.BLAZE_POWDER))
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_materials_blocked");

        int bottles = -1, reagent = -1;
        for (int i = 0; i < spec.ingredients().size(); i++) {
            var input = spec.ingredients().get(i);
            if (fuel(input)) continue;
            if (input.amount() == 3 && input.usesPerUnit() == 1
                    && input.alternatives().stream().allMatch(BrewingBatchPolicy::isPotion) && bottles < 0) bottles = i;
            else if (input.amount() == 1 && input.usesPerUnit() == 1 && reagent < 0) reagent = i;
            else return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        }
        if (bottles < 0 || reagent < 0)
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        long operations = Math.min(requested, BrewingBatchPolicy.BREWS_PER_POWDER);
        long powder = powderNeeded(operations, state.getByte("Fuel"), stand.getItem(4).getCount());
        var inventory = AeStorageAccess.snapshotItemKeys(grid);
        var expected = spec.output().itemStack(player.registryAccess());
        for (var bottleKey : inventory.keySet()) {
            var bottle = CraftResource.item(bottleKey.getReadOnlyStack());
            if (!VirtualRecipeTransactions.accepts(spec.ingredients().get(bottles), choice(preferred, bottles), bottle)
                    || inventory.get(bottleKey) < operations * 3) continue;
            for (var reagentKey : inventory.keySet()) {
                var material = CraftResource.item(reagentKey.getReadOnlyStack());
                if (!VirtualRecipeTransactions.accepts(spec.ingredients().get(reagent), choice(preferred, reagent), material)
                        || !level.potionBrewing().hasMix(bottleKey.getReadOnlyStack(), reagentKey.getReadOnlyStack())
                        || !ItemStack.isSameItemSameComponents(expected,
                            level.potionBrewing().mix(reagentKey.getReadOnlyStack(), bottleKey.getReadOnlyStack()))) continue;
                var transfers = new ArrayList<MachineSupplyBatch.Transfer>();
                for (int slot = 0; slot < 3; slot++)
                    transfers.add(new MachineSupplyBatch.Transfer(bottle, "brewing/" + bottle.wire(), slot, 5, operations));
                transfers.add(new MachineSupplyBatch.Transfer(material, "brewing/" + bottle.wire(), 3, 5, operations));
                if (powder > 0) transfers.add(new MachineSupplyBatch.Transfer(BrewingBatchPolicy.FUEL, "brewing/" + bottle.wire(), 4, 5, powder));
                // Powder may be BOTH the ingredient and fuel. Validate their combined demand before any withdrawal.
                var required = new java.util.LinkedHashMap<CraftResource, Long>();
                transfers.forEach(t -> required.merge(t.resource, t.total, Long::sum));
                if (required.entrySet().stream().anyMatch(e -> MachineInputResources.available(grid, e.getKey(), e.getValue(), player) < e.getValue())) continue;
                return MachineSupplyBatch.acquire(player, grid, binding, spec.id(), transfers, Map.of(), operations * 3, 0, operations);
            }
        }
        return MachineExecutor.FeedResult.retryable("order.recursivecraft.inputs_changed");
    }

    static boolean fuel(RecipeSpec.IngredientSpec<CraftResource> input) {
        return input.amount() == 1 && input.usesPerUnit() == BrewingBatchPolicy.BREWS_PER_POWDER
                && input.alternatives().equals(List.of(BrewingBatchPolicy.FUEL));
    }

    static long powderNeeded(long operations, int fuel, int storedPowder) {
        long missing = Math.max(0, operations - Math.max(0, fuel) - Math.max(0, storedPowder) * 20L);
        return missing / 20 + (missing % 20 == 0 ? 0 : 1);
    }

    static long deliver(ServerLevel level, BlockPos pos, MachineSupplyBatch.Transfer transfer) {
        if (!(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity stand) || transfer.slots != 5) return 0;
        var stack = transfer.resource.itemStack(level.registryAccess());
        if (stack.isEmpty()) return 0;
        if (transfer.slot < 3) {
            // Do not start another brew with only the bottles whose outputs happened to be collected first.
            if (stand.saveWithoutMetadata(level.registryAccess()).getShort("BrewTime") > 0) return 0;
            for (int slot = 0; slot < 3; slot++) {
                var existing = stand.getItem(slot);
                if (!existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing, stack)) return 0;
            }
        }
        if (transfer.slot == 3) {
            if (stand.saveWithoutMetadata(level.registryAccess()).getShort("BrewTime") > 0 || !stand.getItem(3).isEmpty()) return 0;
            var bottle = CraftResource.parse(transfer.address.substring("brewing/".length())).itemStack(level.registryAccess());
            for (int slot = 0; slot < 3; slot++)
                if (!ItemStack.isSameItemSameComponents(stand.getItem(slot), bottle)) return 0;
        }
        var handler = MachineAccess.handlerAt(level, pos, "container");
        if (handler == null || transfer.slot < 0 || transfer.slot >= handler.getSlots()) return 0;
        stack.setCount((int) Math.min(transfer.remaining, transfer.slot == 3 ? 1 : stack.getMaxStackSize()));
        return stack.getCount() - handler.insertItem(transfer.slot, stack, false).getCount();
    }

    private static CraftResource choice(List<CraftResource> preferred, int index) {
        return index < preferred.size() ? preferred.get(index) : null;
    }
}
