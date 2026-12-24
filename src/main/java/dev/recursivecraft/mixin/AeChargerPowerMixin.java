package dev.recursivecraft.mixin;
import appeng.api.config.*;
import appeng.api.networking.energy.IEnergyService;
import appeng.blockentity.misc.ChargerBlockEntity;
import dev.recursivecraft.runtime.AePowerTelemetry;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Mixin(value=ChargerBlockEntity.class,remap=false)
public abstract class AeChargerPowerMixin {
    // doWork directly charges an item. The separate lambda only fills the local buffer:
    // do not observe that charging again as work; AeBufferPowerMixin handles later use.
    @Redirect(method="doWork",at=@At(value="INVOKE",target="Lappeng/api/networking/energy/IEnergyService;extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D"),require=1)
    private double consumed(IEnergyService source,double amount,Actionable mode,PowerMultiplier multiplier) {
        return AePowerTelemetry.extract(this,source,amount,mode,multiplier);
    }
}
