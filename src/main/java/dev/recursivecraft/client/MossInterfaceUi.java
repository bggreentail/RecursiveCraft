package dev.recursivecraft.client;

import dev.recursivecraft.content.MossInterfaceLayout;
import net.minecraft.client.gui.*;

/** Same native AE storage-bus groups and current controls as the moss bus. */
public final class MossInterfaceUi {
    private MossInterfaceUi(){}
    public static int toggleX(Font font){return 140+font.width("输出")+8;}
    public static int ruleToggleX(Font font){return 15+font.width("模糊")+8;}
    public static void ruleConsent(GuiGraphics g,Font font,int x,int y,boolean accepted,int mx,int my){
        g.drawString(font,"模糊",x+15,y+37,AeUi.TEXT,false);int toggle=x+ruleToggleX(font);
        AeUi.toggle(g,toggle,y+35,accepted,mx>=toggle-1&&mx<toggle+24&&my>=y+32&&my<y+48);
    }
    public static void frame(GuiGraphics g,Font font,int x,int y,boolean preview,boolean enabled,int mx,int my){
        AeUi.panel(g,x,y,MossInterfaceLayout.WIDTH,MossInterfaceLayout.HEIGHT);
        var help=MossInterfaceLayout.helpTab();AeUi.sideTab(g,x+help.x(),y+help.y(),help.width(),help.height(),true);
        g.drawString(font,"苔晶接口",x+12,y+11,AeUi.TEXT,false);
        g.drawString(font,"输出",x+140,y+11,AeUi.TEXT,false);
        int toggle=x+toggleX(font);AeUi.toggle(g,toggle,y+9,enabled,mx>=toggle-1&&mx<toggle+24&&my>=y+6&&my<y+22);
        MossIOBusUi.slotGroup(g,x+15,y+(preview?42:82),9,preview?MossInterfaceLayout.PREVIEW_ROWS:MossInterfaceLayout.RULE_ROWS);
        MossIOBusUi.slotGroup(g,x+15,y+MossInterfaceLayout.INVENTORY_Y,9,3);
        MossIOBusUi.slotGroup(g,x+15,y+MossInterfaceLayout.HOTBAR_Y,9,1);
        g.drawString(font,"保留",x+15,y+135,AeUi.TEXT,false);
        g.drawString(font,"输出维持数量",x+110,y+135,AeUi.TEXT,false);
        g.drawString(font,"物品栏",x+15,y+200,AeUi.TEXT,false);
    }
}
