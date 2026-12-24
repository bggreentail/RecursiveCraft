package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.PowerGridMeter;
import dev.recursivecraft.runtime.PowerTelemetrySource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="net.neoforged.neoforge.energy.EnergyStorage",remap=false)
public abstract class NativeFePowerMixin implements PowerTelemetrySource {
    @Inject(method="receiveEnergy",at=@At("RETURN"),require=1)
    private void received(int amount,boolean simulate,CallbackInfoReturnable<Integer> cir){if(!simulate)PowerGridMeter.record(this,1,cir.getReturnValue());}
    @Inject(method="extractEnergy",at=@At("RETURN"),require=1)
    private void extracted(int amount,boolean simulate,CallbackInfoReturnable<Integer> cir){if(!simulate)PowerGridMeter.record(this,2,cir.getReturnValue());}
}
