package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Native-profile AE button used by planning and execution screens. */
final class AeStyleButton extends Button {
    private boolean selected;
    private boolean pressed;
    enum Tone { NORMAL,QUIET,PRIMARY,TAB }
    private Tone tone=Tone.NORMAL;
    void setTone(Tone tone){this.tone=tone;}

    static AeStyleButton create(
            int x, int y, int width, int height, Component message, OnPress onPress) {
        return new AeStyleButton(x, y, width, height, message, onPress);
    }

    static AeStyleButton createTerminal(int x, int y, int width, int height, Component message, OnPress onPress) {
        return create(x, y, width, height, message, onPress);
    }

    private AeStyleButton(
            int x, int y, int width, int height, Component message, OnPress onPress) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
    }

    void setSelected(boolean selected) {
        this.selected = selected;
    }

    @Override public boolean mouseClicked(double x,double y,int button) {
        boolean handled=super.mouseClicked(x,y,button);pressed=handled;return handled;
    }
    @Override public boolean mouseReleased(double x,double y,int button) {
        pressed=false;return super.mouseReleased(x,y,button);
    }
    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        boolean hovered = active && (tone==Tone.TAB ? isHoveredOrFocused() : isHovered());
        if(tone==Tone.TAB && active)TerminalUiPaint.tab(graphics,getX(),getY(),width,height,selected,hovered);
        else AeUi.button(graphics, getX(), getY(), width, height, hovered, active);
        if(tone==Tone.PRIMARY && active)graphics.fill(getX()+2,getY()+(hovered?3:2),getX()+width-2,getY()+height-5,
                hovered?0xFF428F99:TerminalUiPaint.PRIMARY);
        var font = net.minecraft.client.Minecraft.getInstance().font;
        String message=getMessage().getString();
        int padding=message.matches("[+-][0-9]+")?4:12;
        String label=font.plainSubstrByWidth(message,Math.max(1,width-padding));
        int textX = getX() + (width - font.width(label)) / 2;
        int textY = getY() + (height - font.lineHeight) / 2 - (hovered ? 0 : 1);
        // Primary actions keep white raised-face text; supporting controls use quiet dark text.
        boolean quiet=false;
        graphics.drawString(font, label, textX, textY,
                active ? quiet?AeUi.TEXT:0xFFFFFFFF : AeUi.DISABLED_TEXT, active&&!quiet);
    }

}
