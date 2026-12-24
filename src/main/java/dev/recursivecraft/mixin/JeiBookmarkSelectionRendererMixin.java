package dev.recursivecraft.mixin;

import dev.recursivecraft.client.JeiSelectionOverlay;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The group pass paints each item once. Padding consumes a grid cell without rendering a fake item. */
@Pseudo
@Mixin(targets={"mezz.jei.gui.overlay.IngredientListRenderer","mezz.jei.gui.overlay.ingredients.IngredientListRenderer"},remap=false)
public abstract class JeiBookmarkSelectionRendererMixin {
    @Inject(method="addRenderElement",at=@At("HEAD"),cancellable=true,require=1)
    private void skipGroup(@Coerce Object slot,CallbackInfo ci){
        if(JeiSelectionOverlay.skipNativeGroupRendering(slot))ci.cancel();
    }
}
