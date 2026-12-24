package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="com.hrznstudio.titanium.block.tile.GeneratorTile",remap=false)
public abstract class NativeTitaniumPowerMixin {

    @Unique private double recursivecraft$before;
    // This lambda contains only the accepted generation write. Fuel loading and save restoration are excluded.
    @Inject(method="lambda$new$3()V",at=@At("HEAD"),require=1)
    private void beforeProduction(CallbackInfo ci) {
        recursivecraft$before=NativePowerAccess.before(NativePowerAccess.invoke(this,"getEnergyStorage"),"getEnergyStored");
    }
    @Inject(method="lambda$new$3()V",at=@At("RETURN"),require=1)
    private void afterProduction(CallbackInfo ci) {
        NativePowerAccess.after(NativePowerAccess.invoke(this,"getEnergyStorage"),"getEnergyStored",recursivecraft$before,0);
    }

}
