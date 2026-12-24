package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="com.mrh0.createaddition.energy.InternalEnergyStorage",remap=false)
public abstract class NativeCreateAlternatorPowerMixin implements PowerTelemetrySource {
    @Inject(method="internalConsumeEnergy(I)I",at=@At("RETURN"),require=1)
    private void consumed(int amount,CallbackInfoReturnable<Integer> cir) {
        PowerGridMeter.record(this,3,cir.getReturnValue());
    }

    @Inject(method="internalProduceEnergy(I)I",at=@At("RETURN"),require=1)
    private void generated(int amount,CallbackInfoReturnable<Integer> cir) {
        // Native API returns old minus new (negative for production).
        PowerGridMeter.record(this,0,-(double)cir.getReturnValue());
    }

}
