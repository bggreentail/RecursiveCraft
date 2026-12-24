package dev.recursivecraft.mixin;
import appeng.api.config.*;
import appeng.api.networking.IGrid;
import appeng.me.service.EnergyService;
import dev.recursivecraft.runtime.AePowerTelemetry;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Mixin(value=EnergyService.class,remap=false)
public abstract class AeIdlePowerMixin {
    @Inject(method="extractAEPower",at=@At("RETURN"),require=1)
    private void scopedDebit(double amount,Actionable mode,PowerMultiplier multiplier,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Double> cir) {
        if(mode==Actionable.MODULATE)AePowerTelemetry.scopedUsed(multiplier.multiply(cir.getReturnValue()));
    }
    @Shadow @Final private appeng.me.Grid grid;
    @Redirect(method="onServerEndTick",at=@At(value="INVOKE",target="Lappeng/me/service/EnergyService;extractAEPower(DLappeng/api/config/Actionable;Lappeng/api/config/PowerMultiplier;)D"),require=1)
    private double observed(EnergyService source,double amount,Actionable mode,PowerMultiplier multiplier) {
        double actual=source.extractAEPower(amount,mode,multiplier);
        if(mode==Actionable.MODULATE)AePowerTelemetry.idleCharged(grid,amount,actual,multiplier);
        return actual;
    }
}
