package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.PowerGridMeter;
import net.neoforged.neoforge.energy.IEnergyStorage;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

/** Only work-site debits count as use; another mod extracting from a port does not. */
@Pseudo
@Mixin(targets={"com.buuz135.industrial.block.tile.IndustrialProcessingTile",
    "com.buuz135.industrial.block.tile.IndustrialWorkingTile"},remap=false)
public abstract class NativeIndustrialConsumptionPowerMixin {
    @Redirect(method="*",at=@At(value="INVOKE",target="Lcom/hrznstudio/titanium/component/energy/EnergyStorageComponent;extractEnergy(IZ)I"),require=1)
    private int consumed(@Coerce Object storage,int amount,boolean simulate) {
        int actual=((IEnergyStorage)storage).extractEnergy(amount,simulate);
        if(!simulate)PowerGridMeter.record(storage,3,actual);
        return actual;
    }
}
