package dev.recursivecraft.mixin;

import dev.recursivecraft.client.OperationFeedback;
import net.minecraft.client.gui.Gui;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Action-bar packets and local feedback do not all pass the system-chat event. */
@Mixin(Gui.class)
public abstract class GuiOperationFeedbackMixin {
    @Inject(method = "setOverlayMessage", at = @At("HEAD"))
    private void recursivecraft$rememberOperation(Component message, boolean animateColor, CallbackInfo ci) {
        OperationFeedback.capture(message);
    }
}
