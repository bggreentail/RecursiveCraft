package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="aztech.modern_industrialization.machines.components.EnergyComponent",remap=false)
public abstract class NativeMiPowerMixin implements PowerTelemetrySource {
    @Inject(method="insertEu(JLaztech/modern_industrialization/util/Simulation;)J",at=@At("RETURN"),require=1)
    private void generated(long amount,@Coerce Object simulation,CallbackInfoReturnable<Long> cir) {
        if(Boolean.TRUE.equals(NativePowerAccess.invoke(simulation,"isActing")))PowerGridMeter.record(this,4,cir.getReturnValue());
    }
    @Inject(method="consumeEu(JLaztech/modern_industrialization/util/Simulation;)J",at=@At("RETURN"),require=1)
    private void output(long amount,@Coerce Object simulation,CallbackInfoReturnable<Long> cir) {
        if(Boolean.TRUE.equals(NativePowerAccess.invoke(simulation,"isActing"))) {
            PowerGridMeter.record(this,2,cir.getReturnValue());PowerGridMeter.record(this,3,cir.getReturnValue());
        }
    }
}
