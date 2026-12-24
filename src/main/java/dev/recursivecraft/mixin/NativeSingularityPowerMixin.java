package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.PowerGridMeter;
import dev.recursivecraft.runtime.PowerTelemetrySource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="io.github.sapporo1101.appgen.common.blockentities.SingularityGeneratorBlockEntity",remap=false)
public abstract class NativeSingularityPowerMixin implements PowerTelemetrySource {
    @Inject(method={"sendFEToNetwork","sendFEToAdjacentBlock"},at=@At("RETURN"),require=2)
    private void delivered(long amount,CallbackInfoReturnable<Long> cir){PowerGridMeter.delivered(this,cir.getReturnValue());}
}
