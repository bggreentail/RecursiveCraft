package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import appeng.client.gui.me.common.MEStorageScreen;

/** Five compact actions, sharing the standalone projection screens. */
public final class ProjectionUpgradePanel extends TerminalSidecarPanel {
    public static final int HEIGHT = 174;
    static final int BUTTON_X = 24, BUTTON_Y = 42, BUTTON_W = 128, BUTTON_H = 22, BUTTON_PITCH = 25;
    static final String[] LABELS = {"创建选区", "建造蓝图", "撤销", "结构生成", "结构扫描"};
    private ProjectionUpgradePanel(MEStorageScreen<?> screen) { super(screen, "projection", HEIGHT); shell.headerActionsWidth=24; }
    static void attach(Screen screen) {
        if (screen instanceof MEStorageScreen<?> terminal) new ProjectionUpgradePanel(terminal).show();
    }
    @Override void draw(GuiGraphics g, int mx, int my, float partialTick) {
        JoinedUpgradeSidecar.helpButton(g,JoinedUpgradeSidecar.helpX(shell.width),JoinedUpgradeSidecar.RETURN_Y,helpHit(mx,my));
        for (int i = 0; i < LABELS.length; i++) {
            ProjectionUi.drawButton(g, BUTTON_X, BUTTON_Y + i * BUTTON_PITCH, BUTTON_W, BUTTON_H,
                    LABELS[i], hit(mx, my, BUTTON_X, BUTTON_Y + i * BUTTON_PITCH, BUTTON_W, BUTTON_H), true);
        }
    }
    private boolean helpHit(double x,double y){return hit(x,y,JoinedUpgradeSidecar.helpX(shell.width),JoinedUpgradeSidecar.RETURN_Y,JoinedUpgradeSidecar.RETURN_W,JoinedUpgradeSidecar.RETURN_H);}
    @Override void click(double x, double y, int button) {
        if (button != 0) return;
        if(helpHit(x,y)){UpgradeClickSound.play();ProjectionActions.terminalOrigin=true;net.minecraft.client.Minecraft.getInstance().setScreen(new ProjectionGuideScreen());return;}
        for (int i = 0; i < LABELS.length; i++) {
            if (hit(x, y, BUTTON_X, BUTTON_Y + i * BUTTON_PITCH, BUTTON_W, BUTTON_H)) {
                UpgradeClickSound.play();
                ProjectionActions.open(i, true);
                return;
            }
        }
    }
}
