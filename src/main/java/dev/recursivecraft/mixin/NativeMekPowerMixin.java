package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.PowerGridMeter;
import dev.recursivecraft.runtime.PowerTelemetrySource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="mekanism.common.capabilities.energy.BasicEnergyContainer",remap=false)
public abstract class NativeMekPowerMixin implements PowerTelemetrySource {
    @Inject(method="insert",at=@At("RETURN"),require=1)
    private void inserted(long amount,mekanism.api.Action action,mekanism.api.AutomationType automation,CallbackInfoReturnable<Long> cir){
        if(action.execute()) PowerGridMeter.record(this,automation==mekanism.api.AutomationType.INTERNAL?4:1,Math.max(0,amount-cir.getReturnValue()));
    }
    @Inject(method="extract",at=@At("RETURN"),require=1)
    private void extracted(long amount,mekanism.api.Action action,mekanism.api.AutomationType automation,CallbackInfoReturnable<Long> cir){
        if(action.execute()) {
            PowerGridMeter.record(this,2,cir.getReturnValue());
            if(automation==mekanism.api.AutomationType.INTERNAL)PowerGridMeter.record(this,3,cir.getReturnValue());
        }
    }
}
