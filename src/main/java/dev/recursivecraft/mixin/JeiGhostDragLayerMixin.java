package dev.recursivecraft.mixin;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import dev.recursivecraft.client.JeiSidecarDragLayer;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep JEI's actual dragged ingredient above terminal drawers and their modal content. */
@Mixin(targets="mezz.jei.gui.ghost.GhostIngredientDrag",remap=false)
public abstract class JeiGhostDragLayerMixin {
    @Shadow public abstract void drawItem(GuiGraphics graphics, int x, int y);
    @Shadow public static void drawTargets(GuiGraphics graphics, int x, int y, List<Rect2i> areas) {
        throw new AssertionError();
    }

    @Inject(method="drawTargets(Lnet/minecraft/client/gui/GuiGraphics;IILjava/util/List;)V", at=@At("HEAD"), cancellable=true)
    private static void recursivecraft$targets(GuiGraphics g, int x, int y, List<Rect2i> areas, CallbackInfo ci) {
        int sx=screenMouseX(x),sy=screenMouseY(y);
        if (JeiSidecarDragLayer.defer(graphics -> drawTargets(graphics, sx, sy, areas), false)) ci.cancel();
    }

    @Inject(method="drawItem",at=@At("HEAD"),cancellable=true)
    private void recursivecraft$raise(GuiGraphics g,int x,int y,CallbackInfo ci){
        int sx=screenMouseX(x),sy=screenMouseY(y);
        if (JeiSidecarDragLayer.defer(graphics -> drawItem(graphics, sx, sy), true)) { ci.cancel(); return; }
        g.pose().pushPose();g.pose().translate(0,0,2000);
    }
    @Inject(method="drawItem",at=@At("RETURN"))
    private void recursivecraft$restore(GuiGraphics g,int x,int y,CallbackInfo ci){g.pose().popPose();}

    private static int screenMouseX(int fallback){
        var mc=net.minecraft.client.Minecraft.getInstance();
        return mc.screen instanceof dev.recursivecraft.client.MiningRegionScreen
                ?(int)(mc.mouseHandler.xpos()*mc.getWindow().getGuiScaledWidth()/mc.getWindow().getScreenWidth()):fallback;
    }
    private static int screenMouseY(int fallback){
        var mc=net.minecraft.client.Minecraft.getInstance();
        return mc.screen instanceof dev.recursivecraft.client.MiningRegionScreen
                ?(int)(mc.mouseHandler.ypos()*mc.getWindow().getGuiScaledHeight()/mc.getWindow().getScreenHeight()):fallback;
    }
}
