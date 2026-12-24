package dev.recursivecraft.mixin;

import dev.recursivecraft.client.MachineLayoutCapture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerScreen.class)
public abstract class MachineLayoutSlotMixin {
    @Unique private MachineLayoutCapture.Scope recursivecraft$layoutSlot;
    @Inject(method="renderSlot",at=@At("HEAD"),require=1)
    private void recursivecraft$begin(GuiGraphics g,Slot slot,CallbackInfo ci){recursivecraft$layoutSlot=MachineLayoutCapture.slot(g,slot);}
    @Inject(method="renderSlot",at=@At("RETURN"),require=1)
    private void recursivecraft$end(GuiGraphics g,Slot slot,CallbackInfo ci){recursivecraft$layoutSlot.close();}
}
