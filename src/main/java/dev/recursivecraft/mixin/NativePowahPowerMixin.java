package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.PowerGridMeter;
import dev.recursivecraft.runtime.PowerTelemetrySource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="owmii.powah.lib.logistics.energy.Energy",remap=false)
public abstract class NativePowahPowerMixin implements PowerTelemetrySource {
    @Inject(method="produce(J)J",at=@At("RETURN"),require=1)
    private void generated(long amount,CallbackInfoReturnable<Long> cir){PowerGridMeter.record(this,0,cir.getReturnValue());}
    @Inject(method="consume(J)J",at=@At("RETURN"),require=1)
    private void output(long amount,CallbackInfoReturnable<Long> cir){PowerGridMeter.record(this,2,cir.getReturnValue());}
}
