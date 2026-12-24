package dev.recursivecraft.mixin;
import appeng.api.config.*;
import appeng.api.networking.energy.IEnergyService;
import dev.recursivecraft.runtime.AePowerTelemetry;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Mixin(targets={"appeng.blockentity.crafting.MolecularAssemblerBlockEntity",
    "appeng.blockentity.spatial.SpatialIOPortBlockEntity",
    "appeng.blockentity.storage.MEChestBlockEntity"},remap=false)
public abstract class AeMachinePowerMixin {
    @Redirect(method="*",at=@At(value="INVOKE",target="Lappeng/api/networking/energy/IEnergyService;extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D"),require=1)
    private double consumed(IEnergyService source,double amount,Actionable mode,PowerMultiplier multiplier) {
        return AePowerTelemetry.extract(this,source,amount,mode,multiplier);
    }
}
