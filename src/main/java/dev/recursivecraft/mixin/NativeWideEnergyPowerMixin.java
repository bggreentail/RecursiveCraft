package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import it.zerono.mods.zerocore.lib.data.WideAmount;

@Pseudo
@Mixin(targets="it.zerono.mods.zerocore.lib.energy.WideEnergyBuffer",remap=false)
public abstract class NativeWideEnergyPowerMixin implements PowerTelemetrySource {

    @Shadow public abstract WideAmount getEnergyStored();
    @Unique private WideAmount recursivecraft$before;
    @Inject(method={"grow(D)Lit/zerono/mods/zerocore/lib/energy/WideEnergyBuffer;",
        "grow(Lit/zerono/mods/zerocore/lib/data/WideAmount;)Lit/zerono/mods/zerocore/lib/energy/WideEnergyBuffer;",
        "shrink(D)Lit/zerono/mods/zerocore/lib/energy/WideEnergyBuffer;",
        "shrink(Lit/zerono/mods/zerocore/lib/data/WideAmount;)Lit/zerono/mods/zerocore/lib/energy/WideEnergyBuffer;",
        "extractEnergy(Lit/zerono/mods/zerocore/lib/energy/EnergySystem;Lit/zerono/mods/zerocore/lib/data/WideAmount;Lit/zerono/mods/zerocore/lib/data/stack/OperationMode;)Lit/zerono/mods/zerocore/lib/data/WideAmount;"},
        at=@At("HEAD"),require=5)
    private void beforeOperation(CallbackInfoReturnable<Object> cir){recursivecraft$before=PowerGridMeter.watching(this)?getEnergyStored():null;}
    @Inject(method={"grow(D)Lit/zerono/mods/zerocore/lib/energy/WideEnergyBuffer;",
        "grow(Lit/zerono/mods/zerocore/lib/data/WideAmount;)Lit/zerono/mods/zerocore/lib/energy/WideEnergyBuffer;"},
        at=@At("RETURN"),require=2)
    private void generated(CallbackInfoReturnable<Object> cir){
        if(recursivecraft$before==null)return;
        WideAmount after=getEnergyStored();
        if(after.greaterThan(recursivecraft$before))PowerGridMeter.record(this,0,after.subtract(recursivecraft$before).doubleValue());
        recursivecraft$before=null;
    }
    @Inject(method={"shrink(D)Lit/zerono/mods/zerocore/lib/energy/WideEnergyBuffer;",
        "shrink(Lit/zerono/mods/zerocore/lib/data/WideAmount;)Lit/zerono/mods/zerocore/lib/energy/WideEnergyBuffer;",
        "extractEnergy(Lit/zerono/mods/zerocore/lib/energy/EnergySystem;Lit/zerono/mods/zerocore/lib/data/WideAmount;Lit/zerono/mods/zerocore/lib/data/stack/OperationMode;)Lit/zerono/mods/zerocore/lib/data/WideAmount;"},
        at=@At("RETURN"),require=3)
    private void output(CallbackInfoReturnable<Object> cir){
        if(recursivecraft$before==null)return;
        WideAmount after=getEnergyStored();
        if(recursivecraft$before.greaterThan(after))PowerGridMeter.record(this,2,recursivecraft$before.subtract(after).doubleValue());
        recursivecraft$before=null;
    }

}
