package dev.recursivecraft.mixin;

import dev.recursivecraft.client.JeiSelectionOverlay;
import mezz.jei.gui.input.handlers.DragRouter;
import mezz.jei.gui.input.handlers.UserInputRouter;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Cancel native pending clicks/ghosts only when a drag is claimed by the favorites region. */
@Mixin(targets="mezz.jei.gui.input.ClientInputHandler",remap=false)
public abstract class JeiBookmarkSelectionInputMixin {
    @Shadow @Final private DragRouter dragRouter;
    @Shadow @Final private UserInputRouter inputRouter;
    @Inject(method="<init>",at=@At("RETURN"),require=1)
    private void install(CallbackInfo ci){JeiSelectionOverlay.nativeDragReset(()->{dragRouter.cancelDrag();inputRouter.handleGuiChange();});}
}
