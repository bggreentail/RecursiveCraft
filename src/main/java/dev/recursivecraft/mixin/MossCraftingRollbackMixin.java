package dev.recursivecraft.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.GenericStack;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ListCraftingInventory;
import dev.recursivecraft.storage.MossCraftBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep rejected rollback amounts in the CPU; never clear unreturned resources. */
@Mixin(value = CraftingCpuHelper.class, remap = false)
public abstract class MossCraftingRollbackMixin {
    @Inject(method = "tryExtractInitialItems", at = @At("HEAD"), cancellable = true, require = 1)
    private static void extract(ICraftingPlan plan, IGrid grid, ListCraftingInventory inventory, IActionSource source,
                                CallbackInfoReturnable<GenericStack> callback) {
        if (!MossCraftBuffer.present(grid)) return;
        var storage = grid.getStorageService().getInventory();
        for (var entry : plan.usedItems()) {
            long taken = storage.extract(entry.getKey(), entry.getLongValue(), Actionable.MODULATE, source);
            inventory.insert(entry.getKey(), taken, Actionable.MODULATE);
            if (taken < entry.getLongValue()) {
                for (var held : inventory.list) {
                    long returned = storage.insert(held.getKey(), held.getLongValue(), Actionable.MODULATE, source);
                    returned += MossCraftBuffer.overflow(grid, held.getKey(), held.getLongValue() - returned, Actionable.MODULATE);
                    held.setValue(held.getLongValue() - returned);
                }
                inventory.list.removeZeros();
                callback.setReturnValue(new GenericStack(entry.getKey(), entry.getLongValue() - taken));
                return;
            }
        }
        callback.setReturnValue(null);
    }
}
