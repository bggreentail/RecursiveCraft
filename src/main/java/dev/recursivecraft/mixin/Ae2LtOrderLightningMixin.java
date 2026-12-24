package dev.recursivecraft.mixin;

import appeng.api.stacks.AEKey;
import dev.recursivecraft.runtime.NativeLightningPayments;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = {
        "com.moakiee.ae2lt.blockentity.LightningSimulationChamberBlockEntity",
        "com.moakiee.ae2lt.blockentity.LightningAssemblyChamberBlockEntity",
        "com.moakiee.ae2lt.blockentity.OverloadProcessingFactoryBlockEntity"
}, remap = false)
public abstract class Ae2LtOrderLightningMixin {
    @Inject(method = "simulateLightningExtract(Lcom/moakiee/ae2lt/me/key/LightningKey;J)J",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void reservedBalance(@Coerce AEKey key, long amount, CallbackInfoReturnable<Long> cir) {
        var result = NativeLightningPayments.transfer((BlockEntity) (Object) this, key, amount, true, false);
        if (result != null) cir.setReturnValue(result);
    }

    @Inject(method = "extractLightning(Lcom/moakiee/ae2lt/me/key/LightningKey;J)J",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void spendReservation(@Coerce AEKey key, long amount, CallbackInfoReturnable<Long> cir) {
        var result = NativeLightningPayments.transfer((BlockEntity) (Object) this, key, amount, false, false);
        if (result != null) cir.setReturnValue(result);
    }

    @Inject(method = "insertLightning(Lcom/moakiee/ae2lt/me/key/LightningKey;J)J",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void restorePayment(@Coerce AEKey key, long amount, CallbackInfoReturnable<Long> cir) {
        var result = NativeLightningPayments.transfer((BlockEntity) (Object) this, key, amount, false, true);
        if (result != null) cir.setReturnValue(result);
    }
}
