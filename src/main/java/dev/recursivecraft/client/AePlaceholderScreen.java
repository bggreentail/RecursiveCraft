package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * 通用占位页：机器还没想好设置项时，先给一张 AE 风格空面板。
 *
 * <p>面板、按钮全走 {@link AeUi}，和主界面共用同一份 AE2 原生调色板与三段式按钮剖面，
 * 所以不会出现「设置页看起来像另一个模组」。ESC 与右下角那颗按钮都回上一页。
 */
final class AePlaceholderScreen extends Screen {
    private static final int PANEL_W = 208;
    private static final int PANEL_H = 116;
    private static final int PAD = 8;
    private static final int BUTTON_W = 48;
    private static final int BUTTON_H = 20;

    private final Screen parent;
    private final Component heading;

    private int left;
    private int top;

    AePlaceholderScreen(Screen parent, Component heading) {
        super(heading);
        this.parent = parent;
        this.heading = heading;
    }

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = (height - PANEL_H) / 2;
        addRenderableWidget(new AeButton(
                left + PANEL_W - PAD - BUTTON_W, top + PANEL_H - PAD - BUTTON_H - 4,
                BUTTON_W, BUTTON_H,
                Component.translatable("gui.recursivecraft.auto_farm.back"),
                button -> onClose()));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xA8000000);
        super.render(graphics, mouseX, mouseY, partialTick);

        AeUi.panel(graphics, left, top, PANEL_W, PANEL_H);
        Component title = Component.translatable("gui.recursivecraft.auto_farm.settings");
        graphics.drawString(font, title, left + PAD, top + PAD, AeUi.TEXT, false);
        int titleRight = left + PAD + font.width(title);
        if (titleRight + 6 < left + PANEL_W - PAD) {
            graphics.drawString(font, heading, titleRight + 6, top + PAD, AeUi.MUTED, false);
        }
        graphics.fill(left + PAD, top + PAD + 12, left + PANEL_W - PAD, top + PAD + 13,
                AeUi.SG_EDGE);
        graphics.drawString(font,
                Component.translatable("gui.recursivecraft.auto_farm.settings_empty"),
                left + PAD, top + PAD + 22, AeUi.MUTED, false);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    /** 占位页的按钮：和主界面一样按 AE2 三段式剖面画，只判悬停、不判焦点。 */
    private final class AeButton extends Button {
        private AeButton(int x, int y, int width, int height, Component label, OnPress onPress) {
            super(x, y, width, height, label, onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
            boolean hover = active && isHovered();
            AeUi.button(graphics, getX(), getY(), width, height, hover);
            Component label = getMessage();
            graphics.drawString(font, label,
                    getX() + (width - font.width(label)) / 2,
                    getY() + (height - 8) / 2 - 1, AeUi.buttonText(hover, active), false);
        }
    }
}
