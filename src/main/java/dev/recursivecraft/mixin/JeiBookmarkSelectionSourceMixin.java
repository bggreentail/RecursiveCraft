package dev.recursivecraft.mixin;

import dev.recursivecraft.client.JeiSelectionOverlay;
import java.util.List;
import mezz.jei.gui.overlay.elements.IElement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only display order changes; JEI's persisted bookmark list and set remain intact. */
@Mixin(targets = "mezz.jei.gui.bookmarks.BookmarkList", remap = false)
public abstract class JeiBookmarkSelectionSourceMixin {
    @Inject(method="isEmpty",at=@At("RETURN"),cancellable=true,require=1)
    private void recursivecraft$folders(CallbackInfoReturnable<Boolean> cir){if(JeiSelectionOverlay.hasFolders())cir.setReturnValue(false);}
    @Inject(method = "getElements", at = @At("RETURN"), cancellable = true, require = 1)
    private void recursivecraft$compact(CallbackInfoReturnable<List<IElement<?>>> cir) {
        cir.setReturnValue(JeiSelectionOverlay.nativeBookmarkElements(cir.getReturnValue()));
    }
}
