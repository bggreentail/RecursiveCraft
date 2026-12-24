package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.logic.DieselGeneratorLogic",remap=false)
public abstract class NativeIeDieselPowerMixin {

    @Redirect(method="tickServer(Lblusunrize/immersiveengineering/api/multiblocks/blocks/env/IMultiblockContext;)V",
        at=@At(value="INVOKE",target="Lblusunrize/immersiveengineering/common/util/EnergyHelper;distributeFlux(Ljava/util/Collection;IZ)I"),require=1)
    private int delivered(java.util.Collection<net.neoforged.neoforge.energy.IEnergyStorage> receivers,int amount,boolean simulate,
                          @Coerce Object context) {
        int remaining=blusunrize.immersiveengineering.common.util.EnergyHelper.distributeFlux(receivers,amount,simulate);
        if(!simulate)PowerGridMeter.delivered(NativePowerAccess.invoke(context,"getState"),(double)amount-remaining);
        return remaining;
    }

}
