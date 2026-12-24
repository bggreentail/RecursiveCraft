package dev.recursivecraft.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import dev.recursivecraft.runtime.NativeOrderPlan;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Neo ECO normally stores standalone final outputs. Internal acknowledgements are consumed in place. */
@Pseudo
@Mixin(targets = "cn.dancingsnow.neoecoae.api.me.ECOCraftingCPULogic", remap = false)
public abstract class NeoEcoReceiptMixin {
    @Inject(method = "deliverFinalOutput", at = @At("HEAD"), cancellable = true, require = 1)
    private void recursivecraft$consumeReceipt(AEKey what, long amount, Actionable mode, CallbackInfoReturnable<Long> result) {
        if (NativeOrderPlan.isReceipt(what)) result.setReturnValue(Math.max(0, amount));
    }
}
