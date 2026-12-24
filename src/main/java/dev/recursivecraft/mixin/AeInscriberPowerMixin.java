package dev.recursivecraft.mixin;
import appeng.api.config.*;
import appeng.api.networking.energy.*;
import appeng.blockentity.misc.InscriberBlockEntity;
import dev.recursivecraft.runtime.AePowerTelemetry;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Mixin(value=InscriberBlockEntity.class,remap=false)
public abstract class AeInscriberPowerMixin {
    @Redirect(method="*",at=@At(value="INVOKE",target="Lappeng/api/networking/energy/IEnergySource;extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D"),require=1)
    private double consumed(IEnergySource source,double amount,Actionable mode,PowerMultiplier multiplier) {
        // Local extraction already has its own exact buffer hook.
        return source==(Object)this?source.extractAEPower(amount,mode,multiplier):AePowerTelemetry.extract(this,source,amount,mode,multiplier);
    }
}
