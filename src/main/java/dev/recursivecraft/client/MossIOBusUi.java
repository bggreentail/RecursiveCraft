package dev.recursivecraft.client;

import dev.recursivecraft.content.MossIOBusLayout;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** Native storage-bus slot groups, with the current project panel and button primitives. */
public final class MossIOBusUi {
    private MossIOBusUi() { }
    public static void frame(GuiGraphics g,Font font,int x,int y,boolean inputEnabled,boolean outputEnabled,int mx,int my) {
        AeUi.panel(g,x,y,MossIOBusLayout.WIDTH,MossIOBusLayout.HEIGHT);
        var help=MossIOBusLayout.helpTab();AeUi.sideTab(g,x+help.x(),y+help.y(),help.width(),help.height(),true);
        g.drawString(font,"苔晶接口",x+12,y+11,AeUi.TEXT,false);
        for(boolean input:new boolean[]{true,false}){
            String label=input?"输入":"输出";int toggleX=x+15+font.width(label)+8,top=y+MossIOBusLayout.sectionY(input);
            g.drawString(font,label,x+15,top+6,AeUi.TEXT,false);
            AeUi.toggle(g,toggleX,top+4,input?inputEnabled:outputEnabled,mx>=toggleX-1&&mx<toggleX+24&&my>=top+1&&my<top+17);
            slotGroup(g,x+MossIOBusLayout.FILTER_X,y+MossIOBusLayout.filterY(input),9,MossIOBusLayout.ROWS);
        }
        MachineSlots.upgrades(g,x+MossIOBusLayout.UPGRADE_X,y+MossIOBusLayout.UPGRADE_Y,1,5,true);
        slotGroup(g,x+MossIOBusLayout.INVENTORY_X,y+MossIOBusLayout.INVENTORY_Y,9,3);
        slotGroup(g,x+MossIOBusLayout.INVENTORY_X,y+MossIOBusLayout.HOTBAR_Y,9,1);
        g.drawString(font,"物品栏",x+MossIOBusLayout.INVENTORY_X,y+200,AeUi.TEXT,false);
    }
    /** Exact storagebus.png slot face: one FACE top line and fifteen SUNK rows; 18 px pitch. */
    public static void slotGroup(GuiGraphics g,int itemX,int itemY,int cols,int rows) {
        int width=cols*18,height=rows*18;
        g.fill(itemX-1,itemY-1,itemX-1+width,itemY-1+height,AeUi.HILITE);
        g.fill(itemX,itemY,itemX-2+width,itemY-2+height,AeUi.PANEL);
        for(int row=0;row<rows;row++)for(int col=0;col<cols;col++){
            int x=itemX+col*18,y=itemY+row*18;
            g.fill(x,y,x+16,y+16,AeUi.SUNK);g.fill(x,y,x+16,y+1,AeUi.FACE);
        }
    }
}
