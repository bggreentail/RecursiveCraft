package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** Same plain AE text rendering as ChunkMinerScreen.FilterSearchBox, with native editing. */
class CompactUpgradeEditBox extends EditBox {
    private final Component placeholder;
    private int baselineOffset;
    /** Numeric-only fields beside CJK labels need the same one-pixel baseline correction. */
    void setBaselineOffset(int offset) { baselineOffset=offset; }
    CompactUpgradeEditBox(int width, int height, Component placeholder) {
        super(Minecraft.getInstance().font, 0, 0, width, height, placeholder);
        this.placeholder = placeholder;
        setBordered(false);
    }
    @Override public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partial) {
        if (!isVisible()) return;
        var font = Minecraft.getInstance().font;
        String value = getValue();
        boolean empty = value.isEmpty(), focused = isFocused();
        int cursor = Math.min(value.length(), getCursorPosition());
        int start = 0;
        while (start < cursor && font.width(value.substring(start, cursor)) > getWidth() - 1) start++;
        String shown = empty && !focused ? font.plainSubstrByWidth(placeholder.getString(), getWidth())
                : font.plainSubstrByWidth(value.substring(start), getWidth());
        int color = AeUi.HILITE;
        JoinedUpgradeSidecar.drawText(g, shown, getX(), getY()+baselineOffset, color);
        if (focused && (net.minecraft.Util.getMillis() / 300L) % 2L == 0L) {
            int x = getX() + font.width(value.substring(start, cursor));
            g.fill(x, getY() - 1+baselineOffset, x + 1, getY() + 8+baselineOffset, AeUi.HILITE);
        }
    }
}
