package dev.recursivecraft.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.api.networking.security.IActionSource;
import appeng.crafting.CraftingLink;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.recursivecraft.storage.MossCraftBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Admit only actual CPU final outputs and its own settlement. No global open-buffer flag. */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class MossCraftingBufferMixin {
    @Shadow @Final private CraftingCPUCluster cluster;
    @Shadow public abstract appeng.api.stacks.GenericStack getFinalJobOutput();
    @Shadow public abstract long getWaitingFor(AEKey key);
    @Shadow public abstract appeng.api.networking.crafting.ICraftingLink getLastLink();
    @Shadow public abstract boolean hasJob();
    @Shadow public abstract appeng.crafting.inv.ListCraftingInventory getInventory();
    @Unique private AEKey moss$deliveredKey;
    @Unique private long moss$deliveredAmount;
    @Inject(method = "trySubmitJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void retainRollback(appeng.api.networking.IGrid grid, appeng.api.networking.crafting.ICraftingPlan plan,
            IActionSource source, appeng.api.networking.crafting.ICraftingRequester requester,
            CallbackInfoReturnable<appeng.api.networking.crafting.ICraftingSubmitResult> callback) {
        if (!hasJob() && !getInventory().list.isEmpty() && MossCraftBuffer.present(grid))
            callback.setReturnValue(appeng.crafting.execution.CraftingSubmitResult.CPU_BUSY);
    }
    @Inject(method = "trySubmitJob", at = @At("RETURN"), require = 1)
    private void saveRollback(appeng.api.networking.IGrid grid, appeng.api.networking.crafting.ICraftingPlan plan,
            IActionSource source, appeng.api.networking.crafting.ICraftingRequester requester,
            CallbackInfoReturnable<appeng.api.networking.crafting.ICraftingSubmitResult> callback) {
        if (!hasJob() && !getInventory().list.isEmpty()) cluster.markDirty();
    }
    @WrapMethod(method = "insert", require = 1)
    private long boundFinalOutput(AEKey key, long amount, Actionable mode, Operation<Long> original) {
        var finalOutput = getFinalJobOutput();
        var grid = cluster.getGrid();
        if (key == null || amount <= 0 || finalOutput == null || !key.matches(finalOutput) || !MossCraftBuffer.present(grid)) return original.call(key, amount, mode);
        long waiting = Math.min(amount, getWaitingFor(key));
        if (waiting <= 0) return 0;
        var link = getLastLink();
        long requester = link instanceof CraftingLink concrete ? concrete.insert(key, waiting, Actionable.SIMULATE) : 0;
        long capacity = requester + MossCraftBuffer.store(grid, key, waiting - requester, Actionable.SIMULATE, cluster.getSrc());
        if (capacity <= 0) return 0;
        if (mode.isSimulate()) return capacity;
        // Commit destinations first. Linked cells or requester callbacks can invalidate a simulation.
        // The native CPU must decrement waiting/remaining only by the amount actually transferred.
        long delivered = link instanceof CraftingLink concrete ? concrete.insert(key, Math.min(waiting, capacity), mode) : 0;
        delivered += MossCraftBuffer.store(grid, key, Math.min(waiting, capacity) - delivered, mode, cluster.getSrc());
        if (delivered <= 0) return 0;
        AEKey previousKey = moss$deliveredKey; long previousAmount = moss$deliveredAmount;
        moss$deliveredKey = key; moss$deliveredAmount = delivered;
        try {
            original.call(key, delivered, mode);
            return delivered;
        } finally { moss$deliveredKey = previousKey; moss$deliveredAmount = previousAmount; }
    }
    @WrapOperation(method = "insert", at = @At(value = "INVOKE", target = "Lappeng/crafting/CraftingLink;insert(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J"), require = 1)
    private long finalOutput(CraftingLink link, AEKey key, long amount, Actionable mode, Operation<Long> original) {
        if (!mode.isSimulate() && key.equals(moss$deliveredKey) && amount <= moss$deliveredAmount) return amount;
        long accepted = original.call(link, key, amount, mode);
        var grid = cluster.getGrid();
        if (accepted < amount && MossCraftBuffer.present(grid))
            accepted += MossCraftBuffer.store(grid, key, amount - accepted, mode, cluster.getSrc());
        return accepted;
    }
    @WrapOperation(method = "storeItems", at = @At(value = "INVOKE", target = "Lappeng/api/storage/MEStorage;insert(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;Lappeng/api/networking/security/IActionSource;)J"), require = 1)
    private long settle(MEStorage storage, AEKey key, long amount, Actionable mode, IActionSource source, Operation<Long> original) {
        long accepted = original.call(storage, key, amount, mode, source);
        if (accepted < amount) accepted += MossCraftBuffer.overflow(cluster.getGrid(), key, amount - accepted, mode);
        return accepted;
    }
}
