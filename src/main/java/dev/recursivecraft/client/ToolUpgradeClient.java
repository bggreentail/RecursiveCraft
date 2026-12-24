package dev.recursivecraft.client;

import dev.recursivecraft.content.ToolManagementData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import java.util.*;

/** Tool semantics are unchanged; only layout and routing use the joined sidebar. */
public final class ToolUpgradeClient {
    static ToolManagementData state;
    static boolean wheelPending;
    private static int extraPage,silkPage;
    private static boolean insertedOnPress;
    private static final Set<Integer> gesture=new HashSet<>();
    private static final Set<UUID> extracted=new HashSet<>();
    private static int pointerX,pointerY,popup=-1,dragged=-1;
    private static int[] priorityOrder;
    private static final float[] rowY=new float[5];
    private static double dragY;
    private static long frameTime;
    static final int COLS=8, PAGE_SIZE=16, EXTRA_Y=82, PRIORITY_Y=72, PRIORITY_PITCH=25;
    private static final String[] COMBAT={"剑优先","高攻击力优先","标记工具优先"};
    private static final String[] MINING={"时运优先","精准采集优先","效率优先","标记工具优先","存放顺序优先"};
    private static final Item[] COMBAT_ICONS={Items.DIAMOND_SWORD,Items.NETHERITE_AXE,Items.NETHER_STAR};
    private static final Item[] MINING_ICONS={Items.DIAMOND,Items.SHEARS,Items.GOLDEN_PICKAXE,Items.NETHER_STAR,Items.STONE_PICKAXE};
    public static void receive(CompoundTag tag) {
        var mc=Minecraft.getInstance();if(mc.level==null)return;
        state=ToolManagementData.read(tag,mc.level.registryAccess());
        if(!tag.getBoolean("wheel"))NetworkLinkerUpgradeClient.onToolsState();
        if(tag.getBoolean("wheel")) {
            if(wheelPending&&mc.screen==null&&ToolBagKeyHandler.down())mc.setScreen(new ToolUpgradeWheelScreen(state));
            wheelPending=false;
        }
    }
    public static void clear(){state=null;wheelPending=false;closePanel();}
    static void closePanel(){gesture.clear();extracted.clear();popup=-1;dragged=-1;insertedOnPress=false;}
    static void beginGesture(){gesture.clear();extracted.clear();insertedOnPress=false;}
    static void send(String action,ToolManagementData.Entry e,int number) {
        if(state!=null)TerminalFeaturesClient.send("tools",action,state.id+(e==null?"":"|"+e.id),number);
    }
    // These are the original default/extra filters, including borrowed-entry identity.
    private static List<ToolManagementData.Entry> group(boolean defaults){return List.copyOf(state.entries);}
    private static int page(boolean defaults,int value){return Math.clamp(value,0,Math.max(0,(group(defaults).size()-1)/PAGE_SIZE));}
    public static void draw(GuiGraphics g,int mx,int my) {
        pointerX=mx;pointerY=my;
        if(state==null)return;
        if(popup==2){drawSilk(g,mx,my);return;}
        if(popup>=0){drawPopup(g,mx,my);return;}
        TerminalSidecarPanel.toggle(g,"自动切换",38,state.auto,mx,my);
        drawGroup(g,mx,my,false,EXTRA_Y,extraPage);
        button(g,"战斗优先级",132,8,false);
        button(g,"采集优先级",132,90,false);
        TerminalSidecarPanel.toggle(g,"低耐久保护",164,state.protect,mx,my);
        TerminalSidecarPanel.toggle(g,"战斗禁用挖掘",186,state.combatLock,mx,my);
        text(g,"保护界限 "+state.durabilityPercent+"%",8,222);
        simpleButton(g,120,216,22,"−");simpleButton(g,146,216,22,"+");
    }
    private static void drawGroup(GuiGraphics g,int mx,int my,boolean defaults,int top,int current) {
        var font=Minecraft.getInstance().font;var list=group(defaults);current=page(defaults,current);
        text(g,"圆环工具",8,top-11);
        if(list.size()>PAGE_SIZE)simpleButton(g,136,top-16,32,(current+1)+"/"+((list.size()+PAGE_SIZE-1)/PAGE_SIZE));
        AeUi.wellFrame(g,8,top,160,38);
        for(int i=current*PAGE_SIZE;i<Math.min(list.size(),(current+1)*PAGE_SIZE);i++) {
            var e=list.get(i);int x=9+(i%PAGE_SIZE%COLS)*18,y=top+1+(i%PAGE_SIZE/COLS)*18;
            AeUi.slotFrame(g,x,y,AeUi.PANEL);
            if(!e.borrowed()){g.renderItem(e.stack,x+1,y+1);g.renderItemDecorations(font,e.stack,x+1,y+1);}
            else appeng.client.gui.Icon.BACK.getBlitter().dest(x+1,y+1).blit(g);
            if(e.marked)g.drawString(font,"*",x+13,y-2,0xff3568a0,false);
            if(hit(mx,my,x,y,18,18))g.renderTooltip(font,List.of(e.preview.getHoverName(),Component.literal(e.borrowed()?"使用中 · 右键归还原工具":"中键加入/移出圆环"),Component.literal("左键拿取 · Shift 左键取到背包")),Optional.empty(),mx,my);
        }
    }
    public static void click(AbstractContainerScreen<?> screen,double x,double y,int button) {
        if(state==null)return;
        if(popup>=0){popupClick(x,y,button);return;}
        if(button==0) {
            if(hit(x,y,134,38,34,24)){send("auto",null,0);sound();return;}
            if(hit(x,y,8,132,textWidth("战斗优先级"),18)){openPopup(0);sound();return;}
            if(hit(x,y,90,132,textWidth("采集优先级"),18)){openPopup(1);sound();return;}
            if(hit(x,y,134,164,34,22)){send("protect",null,0);sound();return;}
            if(hit(x,y,134,186,34,22)){send("combat_lock",null,0);sound();return;}
            if(hit(x,y,120,216,22,18)){send("durability",null,state.durabilityPercent-(Screen.hasShiftDown()?5:1));sound();return;}
            if(hit(x,y,146,216,22,18)){send("durability",null,state.durabilityPercent+(Screen.hasShiftDown()?5:1));sound();return;}
        }
        for(boolean defaults:new boolean[]{false}) {
            int top=EXTRA_Y;var list=group(defaults);int current=page(defaults,extraPage);
            if(button==0&&list.size()>PAGE_SIZE&&hit(x,y,136,top-16,32,16)){int next=(current+1)%((list.size()+PAGE_SIZE-1)/PAGE_SIZE);extraPage=next;sound();return;}
            if(!hit(x,y,8,top,160,38))continue;
            if(button==0&&!screen.getMenu().getCarried().isEmpty()){insertedOnPress=true;send("insert_extra",null,-1);sound();return;}
            if(!hit(x,y,9,top+1,COLS*18,36))return;
            int col=(int)(x-9)/18,row=(int)(y-top-1)/18;
            int index=current*PAGE_SIZE+row*COLS+col;if(index>=list.size())return;
            var e=list.get(index);if(button==0)insertedOnPress=true;
            if(button==2)send("mark",e,0);
            else if(e.borrowed()&&button==1)send("return",e,state.revision);
            else if(button==0&&(!Screen.hasShiftDown()||extracted.add(e.id)))send(Screen.hasShiftDown()?"extract":"take_cursor",e,0);
            sound();return;
        }
    }
    static boolean inventoryMove(Screen candidate,double x,double y) {
        if(state==null||!(candidate instanceof AbstractContainerScreen<?> screen)||!(candidate instanceof NativeSmeltingTerminal terminal)||!terminal.recursivecraft$upgradePage().equals("tools"))return false;
        var mc=Minecraft.getInstance();if(mc.player==null)return false;
        for(var slot:screen.getMenu().slots)if(slot.container==mc.player.getInventory()&&slot.getContainerSlot()<36&&hit(x,y,screen.getGuiLeft()+slot.x,screen.getGuiTop()+slot.y,16,16)) {
            if(slot.hasItem()&&gesture.add(slot.index))send("insert_extra",null,slot.getContainerSlot());
            return true;
        }
        return false;
    }
    static boolean drag(AbstractContainerScreen<?> screen,double x,double y,double screenX,double screenY,int button) {
        if(popup>=0){if(popup!=2&&dragged>=0)dragPriority(y);return true;}
        if(button==0&&Screen.hasShiftDown()) {
            if(inventoryMove(screen,screenX,screenY))return true;
            if(inGroup(x,y)){click(screen,x,y,0);return true;}
        }
        return false;
    }
    static boolean release(AbstractContainerScreen<?> screen,double x,double y,int button) {
        if(popup>=0&&dragged>=0){dragged=-1;send(popup==0?"combat_order":"mining_order",null,dev.recursivecraft.runtime.ToolPriorities.encode(priorityOrder));beginGesture();return true;}
        boolean captured=insertedOnPress;
        if(!insertedOnPress&&button==0&&!screen.getMenu().getCarried().isEmpty()&&inGroup(x,y)){click(screen,x,y,0);captured=true;}
        beginGesture();return captured;
    }
    private static boolean inGroup(double x,double y){return hit(x,y,8,EXTRA_Y,160,38);}
    private static int textWidth(String label){return Math.max(24,Minecraft.getInstance().font.width(label)+12);}
    private static int modeWidth(){return textWidth("圆环");}
    private static void button(GuiGraphics g,String label,int y,int anchor,boolean right){int w=right?modeWidth():textWidth(label);simpleButton(g,right?anchor-w:anchor,y,w,label);}
    private static void simpleButton(GuiGraphics g,int x,int y,int w,String label){AeUi.button(g,x,y,w,18,hit(pointerX,pointerY,x,y,w,18));var font=Minecraft.getInstance().font;g.drawString(font,label,x+(w-font.width(label))/2,y+4,0xffffffff,true);}
    private static void text(GuiGraphics g,String text,int x,int y){TerminalSidecarPanel.text(g,text,x,y);}
    private static void sound(){UpgradeClickSound.play();}
    private static void openPopup(int kind) {
        popup=kind;dragged=-1;priorityOrder=(kind==0?state.combatOrder:state.miningOrder).clone();
        for(int i=0;i<priorityOrder.length;i++)rowY[priorityOrder[i]]=PRIORITY_Y+i*PRIORITY_PITCH;
        frameTime=System.nanoTime();
    }
    private static void popupClick(double x,double y,int button) {
        if(popup==2){silkClick(x,y,button);return;}
        if(button!=0)return;
        if(hit(x,y,144,40,24,18)){popup=-1;dragged=-1;sound();return;}
        int index=(int)((y-PRIORITY_Y)/PRIORITY_PITCH);
        if(hit(x,y,8,PRIORITY_Y,160,priorityOrder.length*PRIORITY_PITCH)&&index>=0&&index<priorityOrder.length){
            if(popup==1&&priorityOrder[index]==1&&x>=144){popup=2;dragged=-1;silkPage=0;sound();return;}
            dragged=priorityOrder[index];dragY=y-10;sound();
        }
    }
    private static void dragPriority(double y) {
        dragY=Math.clamp(y-10,PRIORITY_Y,PRIORITY_Y+(priorityOrder.length-1)*PRIORITY_PITCH);
        int target=Math.clamp((int)Math.round((dragY-PRIORITY_Y)/PRIORITY_PITCH),0,priorityOrder.length-1),from=0;
        while(priorityOrder[from]!=dragged)from++;
        if(from!=target){int moved=priorityOrder[from];if(from<target)System.arraycopy(priorityOrder,from+1,priorityOrder,from,target-from);else System.arraycopy(priorityOrder,target,priorityOrder,target+1,from-target);priorityOrder[target]=moved;}
    }

    private static void drawPopup(GuiGraphics g,int mx,int my) {
        long now=System.nanoTime();float t=(float)(1-Math.exp(-Math.min(.1,(now-frameTime)/1e9)*18));frameTime=now;
        text(g,popup==0?"战斗优先级":"采集优先级",8,46);simpleButton(g,144,40,24,"←");
        for(int i=0;i<priorityOrder.length;i++){int id=priorityOrder[i];rowY[id]+=(PRIORITY_Y+i*PRIORITY_PITCH-rowY[id])*t;if(id==dragged)continue;drawPriorityRow(g,id,(int)rowY[id],i+1,false);}
        if(dragged>=0)drawPriorityRow(g,dragged,(int)dragY,0,true);
    }
    private static void drawPriorityRow(GuiGraphics g,int id,int y,int rank,boolean held) {
        boolean config=popup==1&&id==1;
        g.pose().pushPose();if(held)g.pose().translate(0,0,20);
        AeUi.button(g,8,y,config?132:160,23,held||hit(pointerX,pointerY,8,y,160,23));
        var font=Minecraft.getInstance().font;
        g.drawString(font,held?"≡":rank+".",13,y+7,0xffffffff,false);
        g.renderItem((popup==0?COMBAT_ICONS:MINING_ICONS)[id].getDefaultInstance(),29,y+3);
        g.drawString(font,(popup==0?COMBAT:MINING)[id],49,y+7,0xffffffff,false);
        if(config){simpleButton(g,144,y+2,24,"⋯");if(hit(pointerX,pointerY,144,y,24,23))g.renderTooltip(font,Component.literal("仅精准采集的特殊方块"),pointerX,pointerY);}
        g.pose().popPose();
    }
    static boolean key(int key){if(popup<0||key!=256)return false;if(popup==2)openPopup(1);else popup=-1;dragged=-1;return true;}
    private static void drawSilk(GuiGraphics g,int mx,int my){
        var font=Minecraft.getInstance().font;
        text(g,"仅精准采集",8,46);simpleButton(g,144,40,24,"←");
        silkPage=Math.clamp(silkPage,0,Math.max(0,(state.silkOnly.size()-1)/48));
        AeUi.wellFrame(g,8,72,160,110);
        for(int cell=0;cell<48;cell++){
            int x=9+cell%8*18,y=73+cell/8*18,index=silkPage*48+cell;
            if(index>=state.silkOnly.size())break;
            AeUi.slotFrame(g,x,y,AeUi.PANEL);
            var id=net.minecraft.resources.ResourceLocation.tryParse(state.silkOnly.get(index));
            var stack=net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id).getDefaultInstance();g.renderItem(stack,x+1,y+1);
            if(hit(mx,my,x,y,18,18))g.renderTooltip(font,stack,mx,my);
        }
        simpleButton(g,8,192,24,"‹");simpleButton(g,144,192,24,"›");
        text(g,(silkPage+1)+" / "+Math.max(1,(state.silkOnly.size()+47)/48),70,198);
    }
    private static void silkClick(double x,double y,int button){
        if(button==0&&hit(x,y,144,40,24,18)){openPopup(1);sound();return;}
        if(button==0&&hit(x,y,8,192,24,18)){silkPage=Math.max(0,silkPage-1);sound();return;}
        if(button==0&&hit(x,y,144,192,24,18)){silkPage=Math.min(Math.max(0,(state.silkOnly.size()-1)/48),silkPage+1);sound();return;}
        if(!hit(x,y,8,72,160,110))return;
        var player=Minecraft.getInstance().player;if(player==null)return;
        if(button==0&&!player.containerMenu.getCarried().isEmpty()){send("silk_add",null,-1);sound();return;}
        if(!hit(x,y,9,73,144,108))return;
        int index=silkPage*48+(int)((y-73)/18)*8+(int)((x-9)/18);
        if(index<state.silkOnly.size()&&(button==0||button==1)){TerminalFeaturesClient.send("tools","silk_remove",state.id+"|"+state.silkOnly.get(index),0);sound();}
    }
    public static net.minecraft.client.renderer.Rect2i silkDropArea(Screen screen){
        var panel=ToolUpgradePanel.current();
        return state!=null&&popup==2&&panel!=null&&panel.screen==screen?panel.shell.rect(8,72,160,110):null;
    }
    public static void markSilk(net.minecraft.world.item.ItemStack stack){
        if(state==null||stack.isEmpty())return;
        TerminalFeaturesClient.send("tools","silk_add",state.id+"|"+net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()),0);
    }
    static boolean hit(double x,double y,int l,int t,int w,int h){return TerminalSidecarPanel.hit(x,y,l,t,w,h);}
}
