package dev.recursivecraft.mixin;
import appeng.api.config.*;
import appeng.api.networking.security.IActionHost;
import appeng.me.helpers.ActionHostEnergySource;
import dev.recursivecraft.runtime.AePowerTelemetry;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(value=ActionHostEnergySource.class,remap=false)
public abstract class AeActionPowerMixin {
    @Shadow @Final private IActionHost actionHost;
    @Inject(method="extractAEPower",at=@At("RETURN"),require=1)
    private void consumed(double amount,Actionable mode,PowerMultiplier multiplier,CallbackInfoReturnable<Double> cir) {
        if(mode==Actionable.MODULATE)AePowerTelemetry.used(actionHost,multiplier.multiply(cir.getReturnValue()));
    }
}
