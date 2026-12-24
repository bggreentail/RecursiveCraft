package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.MekanismFactoryInputGroups;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Scoped to owned Recursive Craft batches; normal machine sorting retains its native behavior. */
@Pseudo
@Mixin(targets = "com.jerry.mekextras.common.integration.mekaf.tile.factory.base.TileEntityExtraItemToChemicalFactory$ICRecipeProcessInfo", remap = false)
public abstract class MekExtrasFactoryInputGroupsMixin {
    @Shadow private Object item;

    @Inject(method = "getMinPerSlot", at = @At("RETURN"), cancellable = true, require = 1)
    private void completeRecipeGroups(@Coerce Object factory, CallbackInfoReturnable<Integer> cir) {
        int corrected = MekanismFactoryInputGroups.minimum(factory, item, cir.getReturnValue());
        if (corrected != cir.getReturnValue()) cir.setReturnValue(corrected);
    }
}
