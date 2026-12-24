package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

public final class RegionExitScreen extends Screen {
    private static final int PANEL_W = 208;
    private static final int PANEL_H = 82;
    private static final int PAD = 7;
    private static final int SIDE = 8;
    private static final int BUTTON_W = 48;
    private static final int BUTTON_H = 20;

    /** 正在退的是「选区模式」（{@code true}）还是「世界管理」（{@code false}）——只影响文案。 */
    private final boolean selecting;
    private Component customBody,customStay;
    private Runnable customExit;
    private int left;
    private int top;

    RegionExitScreen(boolean selecting) {
        super(Component.translatable("gui.recursivecraft.region.exit.title"));
        this.selecting = selecting;
    }

    RegionExitScreen(Component title,Component body,Component stay,Runnable exit) {
        super(title);selecting=false;customBody=body;customStay=stay;customExit=exit;
    }

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = (height - PANEL_H) / 2;
        addRenderableWidget(new AeButton(
                left + PANEL_W - SIDE - BUTTON_W * 2 - 4, top + PANEL_H - PAD - BUTTON_H,
                BUTTON_W, BUTTON_H,
                customStay==null?Component.translatable("gui.recursivecraft.region.exit.stay"):customStay,
                button -> stay()));
        addRenderableWidget(new AeButton(
                left + PANEL_W - SIDE - BUTTON_W, top + PANEL_H - PAD - BUTTON_H,
                BUTTON_W, BUTTON_H,
                Component.translatable("gui.recursivecraft.region.exit.leave"),
                button -> leave()));
    }

    /** 「继续选择」：什么都不动，回世界里接着框（轻响一记，等于"回到选区模式"）。 */
    private void stay() {
        RegionSounds.pick();
        onClose();
    }

    /** 「退出」：走那条唯一的退出链路（它自己会响收尾音）。 */
    private void leave() {
        if(customExit!=null)customExit.run();else TerminalFeaturesClient.exitRegionMode();
        onClose();
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(null);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            leave();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xA8000000);
        AeUi.panel(graphics, left, top, PANEL_W, PANEL_H);
        int x = left + SIDE;
        int right = left + PANEL_W - SIDE;

        graphics.drawString(font,
                customExit!=null?getTitle():Component.translatable(selecting
                        ? "gui.recursivecraft.region.exit.title"
                        : "gui.recursivecraft.region.exit.title_manage"),
                x, top + PAD, AeUi.TEXT, false);
        int lineY = top + PAD + 12;
        graphics.fill(x, lineY + 5, right, lineY + 7, AeUi.DIM);
        graphics.fill(x, lineY + 7, right, lineY + 8, AeUi.HILITE);
        graphics.drawString(font,
                customBody!=null?customBody:Component.translatable(selecting
                        ? "gui.recursivecraft.region.exit.body"
                        : "gui.recursivecraft.region.exit.body_manage"),
                x, lineY + 12, AeUi.MUTED, false);
        graphics.drawString(font,
                Component.translatable("gui.recursivecraft.region.exit.hint"),
                x, lineY + 24, AeUi.FAINT, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 与其余选区面板同一套三段式按钮（文字对着灰面居中）。 */
    private final class AeButton extends Button {
        private AeButton(int x, int y, int width, int height, Component label, OnPress onPress) {
            super(x, y, width, height, label, onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
            ProjectionUi.drawButton(graphics, getX(), getY(), width, height,
                    getMessage().getString(), active && isHovered(), active);
        }
    }
}
