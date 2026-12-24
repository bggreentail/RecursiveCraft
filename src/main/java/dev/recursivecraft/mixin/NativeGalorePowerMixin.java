package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.PowerGridMeter;
import dev.recursivecraft.runtime.PowerTelemetrySource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="cy.jdkdigital.generatorgalore.cap.ControlledEnergyStorage",remap=false)
public abstract class NativeGalorePowerMixin implements PowerTelemetrySource {
    @Inject(method="receiveEnergy(IZZ)I",at=@At("RETURN"),require=1)
    private void generated(int amount,boolean simulate,boolean internal,CallbackInfoReturnable<Integer> cir){
        if(!simulate&&internal)PowerGridMeter.record(this,0,cir.getReturnValue());
    }
}
