package dev.recursivecraft.mixin;
import org.spongepowered.asm.mixin.Mixin;
import dev.recursivecraft.client.JeiSelectionOverlay;
import java.util.stream.Stream;
import mezz.jei.gui.input.IClickableIngredientInternal;
import mezz.jei.gui.input.IDraggableIngredientInternal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
/** The plain frames occupy native grid cells; no space is cropped from JEI's bookmark frame. */
@Mixin(targets = "mezz.jei.gui.overlay.bookmarks.BookmarkOverlay", remap = false)
public abstract class JeiBookmarkSelectionMixin {
    @Inject(method="updateBounds",at=@At("RETURN"),require=1)
    private void columns(CallbackInfo ci){JeiSelectionOverlay.nativeBoundsUpdated();}
    @Inject(method="drawScreen",at=@At("RETURN"),require=1)
    private void drawOld(Minecraft mc,GuiGraphics graphics,int x,int y,float partial,CallbackInfo ci){
        if(!JeiSelectionOverlay.nativeSplitDrawing())JeiSelectionOverlay.drawNativeGroups(graphics,x,y);
    }
    @Inject(method="drawForeground",at=@At("RETURN"),require=0)
    private void drawCurrent(Minecraft mc,GuiGraphics graphics,int x,int y,float partial,CallbackInfo ci){
        JeiSelectionOverlay.drawNativeGroups(graphics,x,y);
    }
    @Inject(method="getIngredientUnderMouse(DD)Ljava/util/stream/Stream;",at=@At("HEAD"),cancellable=true,require=1)
    private void blankFocus(double x,double y,CallbackInfoReturnable<Stream<IClickableIngredientInternal<?>>> cir){
        if(JeiSelectionOverlay.nativeGroupBlank(x,y))cir.setReturnValue(Stream.empty());
    }
    @Inject(method="getDraggableIngredientUnderMouse",at=@At("HEAD"),cancellable=true,require=1)
    private void blankDrag(double x,double y,CallbackInfoReturnable<Stream<IDraggableIngredientInternal<?>>> cir){
        if(JeiSelectionOverlay.nativeGroupBlank(x,y))cir.setReturnValue(Stream.empty());
    }
}
