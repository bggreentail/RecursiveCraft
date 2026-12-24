package dev.recursivecraft.mixin;
import appeng.api.config.*;
import appeng.api.networking.energy.IEnergyService;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import dev.recursivecraft.runtime.AePowerTelemetry;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Mixin(value=CraftingCpuLogic.class,remap=false)
public abstract class AeCraftingPowerMixin {
    @Shadow @Final CraftingCPUCluster cluster;
    @Redirect(method="*",at=@At(value="INVOKE",target="Lappeng/api/networking/energy/IEnergyService;extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D"),require=1)
    private double consumed(IEnergyService source,double amount,Actionable mode,PowerMultiplier multiplier) {
        var node=cluster.getNode();
        return AePowerTelemetry.extract(node==null?null:node.getOwner(),source,amount,mode,multiplier);
    }
}
