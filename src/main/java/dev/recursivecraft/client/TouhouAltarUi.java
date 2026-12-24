package dev.recursivecraft.client;
import dev.recursivecraft.network.TouhouAltarPayloads.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Production drawing also used by the headless UI study. Recipe previews never transfer items. */
final class TouhouAltarUi {
    static void content(GuiGraphics g,TouhouAltarLayout layout,State state,int scroll) {
        var font=Minecraft.getInstance().font;
        ProjectionUi.frame(g,layout.x(),layout.y(),TouhouAltarLayout.WIDTH,TouhouAltarLayout.HEIGHT,"祭坛特殊操作");
        g.drawString(font,state==null?"":String.format(java.util.Locale.ROOT,"P %.2f",state.power()),layout.x()+194,layout.y()+12,AeUi.TEXT,false);
        if(state!=null)for(int i=0;i<3&&scroll+i<state.entries().size();i++){
            var entry=state.entries().get(scroll+i);int y=layout.rowY(i);
            g.drawString(font,Component.translatable(entry.name()),layout.x()+38,y+2,AeUi.TEXT,false);
            g.drawString(font,String.format(java.util.Locale.ROOT,"%.2f P",entry.power()),layout.x()+190,y+2,AeUi.MUTED,false);
            for(int n=0;n<entry.ingredients().size();n++)g.renderItem(entry.ingredients().get(n),layout.x()+38+n*18,y+11);
        }
    }
    static void icon(GuiGraphics g,int x,int y,ItemStack icon,boolean hover,boolean selected,boolean active) {
        AeUi.button(g,x,y,22,22,hover||selected,active);g.renderItem(icon,x+3,y+2);
    }
    static void status(GuiGraphics g,TouhouAltarLayout layout,String message) {
        var font=Minecraft.getInstance().font;
        if(!message.isEmpty())g.drawString(font,font.plainSubstrByWidth(Component.translatable(message).getString(),240),layout.x()+10,layout.y()+144,AeUi.RED,false);
    }
}
