package dev.recursivecraft.mixin;

import dev.recursivecraft.client.MimeticToolInput;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Reserve Shift-middle before other raw mouse listeners can stash or pick an item. */
@Mixin(value=MouseHandler.class, priority=2000)
public abstract class MimeticConfigurationMouseMixin {
    @Inject(method="onPress",at=@At("HEAD"),cancellable=true,require=1)
    private void configuration(long window,int button,int action,int modifiers,CallbackInfo ci) {
        if(window==Minecraft.getInstance().getWindow().getWindow()
                && MimeticToolInput.configurationMouse(button,action))ci.cancel();
    }
}
