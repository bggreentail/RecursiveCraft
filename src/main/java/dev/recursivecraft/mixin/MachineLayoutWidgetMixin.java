package dev.recursivecraft.mixin;

import dev.recursivecraft.client.MachineLayoutCapture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractWidget.class)
public abstract class MachineLayoutWidgetMixin {
    @Unique private MachineLayoutCapture.Scope recursivecraft$layoutWidget;
    @Inject(method="render",at=@At("HEAD"),require=1)
    private void recursivecraft$begin(GuiGraphics g,int mx,int my,float partial,CallbackInfo ci){recursivecraft$layoutWidget=MachineLayoutCapture.widget(g,(AbstractWidget)(Object)this);}
    @Inject(method="render",at=@At("RETURN"),require=1)
    private void recursivecraft$end(GuiGraphics g,int mx,int my,float partial,CallbackInfo ci){recursivecraft$layoutWidget.close();}
}
