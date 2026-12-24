package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.runtime.CraftingStorageNotice;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.*;

/** Read-only observed error context; no retries or order mutations. */
final class OrderFailureScreen extends Screen {
    private final Screen previous;
    private final CraftlinePayloads.OrderDetail detail;
    private final String context;
    private List<String> rows=List.of();
    private int scroll;
    OrderFailureScreen(Screen previous,CraftlinePayloads.OrderDetail detail,String context) {
        super(Component.translatable("gui.recursivecraft.failure.title"));this.previous=previous;this.detail=detail;this.context=context;
    }
    private int panelWidth(){return Math.min(480,width-20);}
    private int panelHeight(){return Math.min(300,height-20);}
    private int left(){return (width-panelWidth())/2;}
    private int top(){return (height-panelHeight())/2;}
    private int visibleRows(){return Math.max(1,(panelHeight()-82)/11);}
    @Override protected void init() {
        var content=new ArrayList<String>();
        for(String text:new String[]{CraftlineTerminalScreen.resourceName(detail.target()).getString()+" ×"+detail.requested(),
                detail.message().isEmpty()?Component.translatable("gui.recursivecraft.failure.unknown").getString():CraftingStorageNotice.component(detail.message()).getString(),
                context,Component.translatable(TerminalFailureAdvice.key(detail.message())).getString(),
                "订单："+detail.id(),"诊断代码："+detail.message()}) {
            for(String line:text.split("\n"))content.addAll(TerminalOutcomePanel.lines(font,line,panelWidth()-40,64));
            content.add("");
        }
        rows=List.copyOf(content);scroll=Math.min(scroll,Math.max(0,rows.size()-visibleRows()));
        addRenderableWidget(AeStyleButton.createTerminal(left()+panelWidth()-68,top()+panelHeight()-28,54,18,
                Component.literal("返回"),button->onClose()));
    }
    @Override public void onClose(){minecraft.setScreen(previous);}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        if(dy!=0)scroll=Math.clamp(scroll+(dy>0?-3:3),0,Math.max(0,rows.size()-visibleRows()));
        return true;
    }
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        g.fill(0,0,width,height,0x88000000);
        int x=left(),y=top(),w=panelWidth(),h=panelHeight();
        AeUi.panel(g,x,y,w,h);g.drawString(font,title,x+14,y+12,AeUi.TEXT,false);
        AeUi.wellFrame(g,x+10,y+30,w-20,h-66);
        g.enableScissor(x+14,y+34,x+w-14,y+h-40);
        for(int i=0;i<visibleRows() && i+scroll<rows.size();i++)
            g.drawString(font,rows.get(i+scroll),x+17,y+36+i*11,AeUi.TEXT,false);
        g.disableScissor();
        if(rows.size()>visibleRows()) {
            int track=h-78,thumb=Math.max(8,track*visibleRows()/rows.size());
            int offset=(track-thumb)*scroll/Math.max(1,rows.size()-visibleRows());
            g.fill(x+w-15,y+36+offset,x+w-13,y+36+offset+thumb,AeUi.MUTED);
        }
        super.render(g,mx,my,partial);
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) {}
}
