package dev.recursivecraft.mixin;

import dev.recursivecraft.client.JeiSelectionOverlay;
import java.util.Optional;
import mezz.jei.common.input.IInternalKeyMappings;
import mezz.jei.gui.input.IUserInputHandler;
import mezz.jei.gui.input.UserInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Run inside JEI's bookmark route, after its focus and configured key checks. */
@Mixin(targets="mezz.jei.gui.input.handlers.BookmarkInputHandler",remap=false)
public abstract class JeiBookmarkSelectionKeyMixin {
    @Inject(method="handleUserInput",at=@At("HEAD"),cancellable=true,require=1)
    private void removeFolderBookmark(net.minecraft.client.gui.screens.Screen screen, UserInput input, IInternalKeyMappings keys,
            CallbackInfoReturnable<Optional<IUserInputHandler>> cir) {
        if (input.is(keys.getBookmark()) && JeiSelectionOverlay.removeHoveredBookmark(input.getMouseX(), input.getMouseY(), input.isSimulate()))
            cir.setReturnValue(Optional.of((IUserInputHandler)(Object)this));
    }
}
