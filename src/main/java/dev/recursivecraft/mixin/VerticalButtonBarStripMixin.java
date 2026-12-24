package dev.recursivecraft.mixin;

import appeng.client.Point;
import appeng.client.gui.widgets.VerticalButtonBar;
import dev.recursivecraft.client.AeTerminalButtons;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.Rect2i;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 有换列时用一整块底图替换原生单列，避免旧底沿与新底沿叠在一起。
 * 在 AE2 更新按钮位置之后、绘制背景的同一层布局并绘制。
 */
@Mixin(value = VerticalButtonBar.class, remap = false)
public abstract class VerticalButtonBarStripMixin {
    @Inject(method = "drawBackgroundLayer", at = @At("HEAD"), cancellable = true)
    private void recursivecraft$drawOverflowStrips(GuiGraphics graphics, Rect2i rect, Point point,
                                                   CallbackInfo callback) {
        if (AeTerminalButtons.drawOverflowStrips((VerticalButtonBar) (Object) this, graphics, rect)) {
            callback.cancel();
        }
    }
}
