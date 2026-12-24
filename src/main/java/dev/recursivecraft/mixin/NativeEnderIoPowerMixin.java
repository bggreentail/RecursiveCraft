package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="com.enderio.enderio.foundation.energy.PoweredMachineEnergyStorage",remap=false)
public abstract class NativeEnderIoPowerMixin implements PowerTelemetrySource {
    @Inject(method="receiveEnergy(IZ)I",at=@At("RETURN"),require=1)
    private void input(int amount,boolean simulate,CallbackInfoReturnable<Integer> cir){if(!simulate)PowerGridMeter.record(this,1,cir.getReturnValue());}
    @Inject(method="consumeEnergy(IZ)I",at=@At("RETURN"),require=1)
    private void consumed(int amount,boolean simulate,CallbackInfoReturnable<Integer> cir){if(!simulate)PowerGridMeter.record(this,3,cir.getReturnValue());}

    @Inject(method="addEnergy(IZ)I",at=@At("RETURN"),require=1)
    private void generated(int amount,boolean simulate,CallbackInfoReturnable<Integer> cir) {
        if(!simulate)PowerGridMeter.record(this,0,cir.getReturnValue());
    }
    @Inject(method="extractEnergy(IZ)I",at=@At("RETURN"),require=1)
    private void output(int amount,boolean simulate,CallbackInfoReturnable<Integer> cir){if(!simulate)PowerGridMeter.record(this,2,cir.getReturnValue());}

}
