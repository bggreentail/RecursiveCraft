package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="de.ellpeck.actuallyadditions.mod.tile.CustomEnergyStorage",remap=false)
public abstract class NativeActuallyPowerMixin implements PowerTelemetrySource {
    @Inject(method="extractEnergyInternal(IZ)I",at=@At("RETURN"),require=1)
    private void consumed(int amount,boolean simulate,CallbackInfoReturnable<Integer> cir){if(!simulate)PowerGridMeter.record(this,3,cir.getReturnValue());}

    @Inject(method="receiveEnergyInternal(IZ)I",at=@At("RETURN"),require=1)
    private void generated(int amount,boolean simulate,CallbackInfoReturnable<Integer> cir) {
        if(!simulate)PowerGridMeter.record(this,0,cir.getReturnValue());
    }

}
