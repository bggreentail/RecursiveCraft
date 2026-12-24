package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Native AE2-style action button for the newer standalone machine panels. */
final class AeNativeButton extends Button {
    static AeNativeButton create(int x,int y,int width,int height,Component label,OnPress action){
        return new AeNativeButton(x,y,width,height,label,action);
    }
    private AeNativeButton(int x,int y,int width,int height,Component label,OnPress action){
        super(x,y,width,height,label,action,DEFAULT_NARRATION);
    }
    @Override protected void renderWidget(GuiGraphics graphics,int mouseX,int mouseY,float partialTick){
        boolean hover=active&&isHoveredOrFocused();
        AeUi.button(graphics,getX(),getY(),width,height,hover);
        var font=Minecraft.getInstance().font;
        var label=font.plainSubstrByWidth(getMessage().getString(),Math.max(1,width-12));
        graphics.drawString(font,label,getX()+(width-font.width(label))/2,
                getY()+(height-8)/2-1,AeUi.buttonText(hover,active),false);
    }
}
