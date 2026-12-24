package dev.recursivecraft.client;

import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** A server-confirmed planning option, using the current shared AE toggle primitive. */
final class PlanningSeedToggle extends Button {
    private final BooleanSupplier selected;
    PlanningSeedToggle(int x,int y,BooleanSupplier selected,OnPress action) {
        super(x,y,controlWidth(Minecraft.getInstance().font.width("预留种子")),20,
                Component.literal("预留种子"),action,supplier->supplier.get());
        this.selected=selected;
        setTooltip(Tooltip.create(Component.literal("开启：为增殖环保留启动批量，订单完成后仍留下种子。关闭：允许消耗种子。")));
    }
    static int controlWidth(int textWidth) { return textWidth+8+23; }
    @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial) {
        var font=Minecraft.getInstance().font;
        g.drawString(font,getMessage(),getX(),getY()+6,active?AeUi.TEXT:AeUi.MUTED,false);
        AeUi.toggle(g,getX()+font.width(getMessage())+8,getY()+4,selected.getAsBoolean(),active&&isHoveredOrFocused());
    }
}
