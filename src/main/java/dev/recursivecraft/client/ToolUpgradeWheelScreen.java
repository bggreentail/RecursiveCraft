package dev.recursivecraft.client;

import dev.recursivecraft.content.ToolManagementData;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import java.util.List;

/** Direction-based hold/release wheel. Borrowed entries retain their original position. */
public final class ToolUpgradeWheelScreen extends Screen {
    private final ToolManagementData state;
    private final List<ToolManagementData.Entry> entries;
    private int page,selected=-1;
    private boolean finished;
    private int backgroundRadius = -1, backgroundCount = -1;
    private List<WheelBackground.Span> background = List.of();
    ToolUpgradeWheelScreen(ToolManagementData state){super(Component.literal("工具圆环"));this.state=state;entries=state.wheel();}
    @Override protected void init(){
        selected=-1;
        if(minecraft!=null)org.lwjgl.glfw.GLFW.glfwSetCursorPos(minecraft.getWindow().getWindow(),minecraft.getWindow().getScreenWidth()/2.0,minecraft.getWindow().getScreenHeight()/2.0);
    }
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        g.fill(0,0,width,height,0x70323b48);
        int cx=width/2,cy=height/2;int count=Math.min(8,entries.size()-page*8);
        double radius=Math.max(24,Math.min(88,Math.min(width*.30,(height-110)*.5)));
        double dx=mx-cx,dy=my-cy;
        selected=WheelSelection.index(dx,dy,radius*.46,count);
        if (backgroundRadius != (int) radius || backgroundCount != count) {
            backgroundRadius = (int) radius; backgroundCount = count;
            background = WheelBackground.create(backgroundRadius, count);
        }
        // Finish all background geometry before item renderers alter the GUI render state.
        for (var span : background) {
            int i = span.sector();
            int color=i==selected?0xff9bd7ff:entries.get(page*8+i).borrowed()?0xff7a8399:0xffb4b7cb;
            g.fill(cx+span.x(),cy+span.y(),cx+span.x()+span.width(),cy+span.y()+1,color);
        }
        for(int i=0;i<count;i++) {
            double angle=-Math.PI/2+Math.PI*2*i/count;
            var e=entries.get(page*8+i);int x=cx+(int)(Math.cos(angle)*radius)-9,y=cy+(int)(Math.sin(angle)*radius)-9;
            if(e.borrowed()){AeUpgradeStyle.slot(g,x,y);AeUi.icon(g,x+1,y+1,96,16);}
            else{g.renderItem(e.stack,x+1,y+1);g.renderItemDecorations(font,e.stack,x+1,y+1);}
        }
        String name="取消",action="中心松开取消";
        if(selected>=0){var e=entries.get(page*8+selected);name=e.preview.getHoverName().getString();action=e.borrowed()?"松开 · 放回原位":"松开 · 取到主手";}
        if(entries.isEmpty()){name="尚未标记工具";action="在其他工具区中键标记";}
        g.drawCenteredString(font,font.plainSubstrByWidth(name,(int)radius+12),cx,cy-10,0xffe9edf5);
        g.drawCenteredString(font,action,cx,cy+4,0xff9bd7ff);
        g.drawCenteredString(font,"按住 "+RecursiveCraftClient.TOOL_BAG_KEY.getTranslatedKeyMessage().getString()+" 选择 · 松开取放 · Esc 取消",cx,cy+(int)radius+37,0xffe9edf5);
        if(entries.size()>8)g.drawCenteredString(font,"滚轮翻页 "+(page+1)+"/"+((entries.size()+7)/8),cx,cy+(int)radius+51,0xffe9edf5);
    }
    @Override public void tick(){if(!ToolBagKeyHandler.down())releaseSelection();}
    @Override public boolean keyReleased(int key,int scan,int modifiers){if(RecursiveCraftClient.TOOL_BAG_KEY.matches(key,scan)){releaseSelection();return true;}return super.keyReleased(key,scan,modifiers);}
    private void releaseSelection(){if(finished)return;finished=true;
        if(selected>=0){var e=entries.get(page*8+selected);TerminalFeaturesClient.send("tools",e.borrowed()?"wheel_return":"wheel_take",state.id+"|"+e.id,state.revision);}
        onClose();
    }
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical){int pages=Math.max(1,(entries.size()+7)/8);page=Math.floorMod(page-(int)Math.signum(vertical),pages);selected=-1;return true;}
    @Override public void onClose(){finished=true;super.onClose();}
    @Override public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){}
}
