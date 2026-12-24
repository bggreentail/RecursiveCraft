package dev.recursivecraft.mixin;

import dev.recursivecraft.client.MagnetUpgradePanel;
import dev.recursivecraft.client.LightingUpgradePanel;
import dev.recursivecraft.client.ExperienceUpgradePanel;
import dev.recursivecraft.client.AccelerationUpgradePanel;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 磁铁面板的**拖动/松手**要注入到 {@link Screen} 上，不能注入 AE 的 {@code MEStorageScreen}。
 *
 * <p>理由：{@code mouseReleased} / {@code mouseDragged} 在 {@code MEStorageScreen} 和 {@code Screen}
 * 里都**没有声明**（是继承来的），mixin 注入不进「没在该类里声明」的方法 —— 而 mixin 配置是
 * {@code required:false}，失败只会在日志里跳过（实测：`magnetPanelRelease`/`magnetPanelDrag`
 * 两次都没应用）。表现就是**滑条怎么拖都不发值**（松手那一步收不到）。
 *
 * <p>真正声明这两个方法的是 {@link AbstractContainerScreen}；面板自己会判屏幕身份，
 * 不是它的屏幕一律返回 false、原样放行。
 */
@Mixin(AbstractContainerScreen.class)
public abstract class ScreenMagnetPanelInputMixin {
    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void recursivecraft$magnetPanelRelease(double x, double y, int button,
                                                   CallbackInfoReturnable<Boolean> callback) {
        if (dev.recursivecraft.client.TerminalSidecarPanel.handleRelease((Screen) (Object) this, x, y, button)) { callback.setReturnValue(true); return; }
        if (dev.recursivecraft.client.FeedingUpgradePanel.handleRelease((Screen) (Object) this, x, y, button)) { callback.setReturnValue(true); return; }

        if (MagnetUpgradePanel.handleRelease((Screen) (Object) this, x, y, button)) {
            callback.setReturnValue(true);
            return;
        }
        if (LightingUpgradePanel.handleRelease((Screen) (Object) this, x, y, button)) {
            callback.setReturnValue(true);
            return;
        }
        if (ExperienceUpgradePanel.handleRelease((Screen) (Object) this, x, y, button)) {
            callback.setReturnValue(true);
            return;
        }
        if (AccelerationUpgradePanel.handleRelease((Screen) (Object) this, x, y, button)) {
            callback.setReturnValue(true);
        }
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void recursivecraft$magnetPanelDrag(double x, double y, int button, double dragX,
                                                double dragY, CallbackInfoReturnable<Boolean> callback) {
        if (dev.recursivecraft.client.TerminalSidecarPanel.handleDrag((Screen) (Object) this, x, y, button)) { callback.setReturnValue(true); return; }
        if (dev.recursivecraft.client.FeedingUpgradePanel.handleDrag((Screen) (Object) this, x, y, button)) { callback.setReturnValue(true); return; }

        if (MagnetUpgradePanel.handleDrag((Screen) (Object) this, x, y)) {
            callback.setReturnValue(true);
            return;
        }
        if (LightingUpgradePanel.handleDrag((Screen) (Object) this, x, y)) {
            callback.setReturnValue(true);
            return;
        }
        if (ExperienceUpgradePanel.handleDrag((Screen) (Object) this, x, y)) {
            callback.setReturnValue(true);
            return;
        }
        if (AccelerationUpgradePanel.handleDrag((Screen) (Object) this, x, y)) {
            callback.setReturnValue(true);
        }
    }
}
