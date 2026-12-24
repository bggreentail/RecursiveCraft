package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="com.brandon3055.brandonscore.api.power.OPStorage",remap=false)
public abstract class NativeDraconicPowerMixin implements PowerTelemetrySource {

    @Inject(method="modifyEnergyStored(J)J",at=@At("RETURN"),require=1)
    private void generated(long amount,CallbackInfoReturnable<Long> cir) {
        PowerGridMeter.record(this,amount<0?2:0,cir.getReturnValue());
    }
    @Inject(method="extractOP(JZ)J",at=@At("RETURN"),require=1)
    private void output(long amount,boolean simulate,CallbackInfoReturnable<Long> cir) {
        if(!simulate)PowerGridMeter.record(this,2,cir.getReturnValue());
    }

}
