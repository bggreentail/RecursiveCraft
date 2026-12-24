package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Legacy screens only. New controls use ProjectionUi.create / AeUi.button / AeUi.buttonText. */
@Deprecated
final class AeLightButton extends Button {
    static AeLightButton create(
            int x, int y, int width, int height, Component message, OnPress onPress) {
        return new AeLightButton(x, y, width, height, message, onPress);
    }

    private AeLightButton(
            int x, int y, int width, int height, Component message, OnPress onPress) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        AeUpgradeStyle.button(graphics,getX(),getY(),width,height,active && isHoveredOrFocused());
        int text=active ? AeUpgradeStyle.TEXT : AeUpgradeStyle.MUTED;
        var font = Minecraft.getInstance().font;
        String label = font.plainSubstrByWidth(getMessage().getString(), Math.max(1, width - 6));
        graphics.drawString(font, label,
                getX() + (width - font.width(label)) / 2,
                getY() + (height - 8) / 2, text, false);
    }
}
