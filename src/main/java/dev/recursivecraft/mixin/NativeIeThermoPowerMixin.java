package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.metal.ThermoelectricGenBlockEntity",remap=false)
public abstract class NativeIeThermoPowerMixin implements PowerTelemetrySource {

    @Redirect(method="outputEnergy(I)V",at=@At(value="INVOKE",target="Lnet/neoforged/neoforge/energy/IEnergyStorage;receiveEnergy(IZ)I"),require=1)
    private int delivered(net.neoforged.neoforge.energy.IEnergyStorage receiver,int amount,boolean simulate) {
        int accepted=receiver.receiveEnergy(amount,simulate);
        if(!simulate)PowerGridMeter.delivered(this,accepted);
        return accepted;
    }

}
