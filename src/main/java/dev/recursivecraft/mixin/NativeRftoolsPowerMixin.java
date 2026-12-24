package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="mcjty.lib.tileentity.GenericEnergyStorage",remap=false)
public abstract class NativeRftoolsPowerMixin implements PowerTelemetrySource {

    @Shadow public abstract long getEnergy();
    @Unique private long recursivecraft$before;
    @Unique private boolean recursivecraft$watching;
    @Inject(method={"produceEnergy(J)V","consumeEnergy(J)V"},at=@At("HEAD"),require=2)
    private void beforeOperation(long amount,CallbackInfo ci){
        recursivecraft$watching=PowerGridMeter.watching(this);
        if(recursivecraft$watching)recursivecraft$before=getEnergy();
    }
    @Inject(method="produceEnergy(J)V",at=@At("RETURN"),require=1)
    private void generated(long amount,CallbackInfo ci){if(recursivecraft$watching)PowerGridMeter.record(this,0,getEnergy()-recursivecraft$before);}
    @Inject(method="consumeEnergy(J)V",at=@At("RETURN"),require=1)
    private void output(long amount,CallbackInfo ci){if(recursivecraft$watching)PowerGridMeter.record(this,2,recursivecraft$before-getEnergy());}

}
