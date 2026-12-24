package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.PowerGridMeter;
import dev.recursivecraft.runtime.PowerTelemetrySource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="io.github.sapporo1101.appgen.common.blockentities.FluxGeneratorBlockEntity",remap=false)
public abstract class NativeFluxPowerMixin implements PowerTelemetrySource {
    @Inject(method={"sendFEToNetwork","sendFEToAdjacentBlock"},at=@At("RETURN"),require=2)
    private void delivered(int amount,CallbackInfoReturnable<Integer> cir){PowerGridMeter.delivered(this,cir.getReturnValue());}
}
