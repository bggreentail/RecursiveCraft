package dev.recursivecraft.mixin;
import appeng.api.config.Actionable;
import appeng.blockentity.powersink.AEBasePoweredBlockEntity;
import dev.recursivecraft.runtime.AePowerTelemetry;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(value=AEBasePoweredBlockEntity.class,remap=false)
public abstract class AeBufferPowerMixin {
    @Inject(method="extractAEPower(DLappeng/api/config/Actionable;)D",at=@At("RETURN"),require=1)
    private void consumed(double amount,Actionable mode,CallbackInfoReturnable<Double> cir) {
        if(mode==Actionable.MODULATE && !((AEBasePoweredBlockEntity)(Object)this).isAEPublicPowerStorage())
            AePowerTelemetry.used(this,cir.getReturnValue());
    }
}
