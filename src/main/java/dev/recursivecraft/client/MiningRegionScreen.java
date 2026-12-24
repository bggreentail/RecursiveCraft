package dev.recursivecraft.client;

import dev.recursivecraft.content.MiningRegionMenu;
import dev.recursivecraft.ui.RegionSettingsLayout;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;

/** RegionSettingsScreen's header, controls and footer, with a real tool inventory. */
public final class MiningRegionScreen extends AbstractContainerScreen<MiningRegionMenu> implements ContainerScreenGeometry {
    private static final int W=RegionSettingsLayout.MINING_WIDTH,H=RegionSettingsLayout.MINING_HEIGHT,SIDE=RegionSettingsLayout.SIDE;
    private static final int SLIDER_X=SIDE,SLIDER_W=RegionSettingsLayout.trackWidth(W,true);
    private static final int FILTER_X=RegionSettingsLayout.FILTER_X,FILTER_Y=RegionSettingsLayout.FILTER_Y,
            FILTER_W=RegionSettingsLayout.FILTER_W,FILTER_H=RegionSettingsLayout.FILTER_H,COLS=11,ROWS=2;
    private CompoundTag region;
    private boolean dragging;
    private int pending=-1,scroll;
    private double scale=1,originX,originY;
    private boolean contentCoordinates;
    private <T> T inContent(java.util.function.Supplier<T> action){
        boolean previous=contentCoordinates;contentCoordinates=true;
        try{return action.get();}finally{contentCoordinates=previous;}
    }
    private Button filterMode;
    private EditBox speedBox;

    public MiningRegionScreen(MiningRegionMenu menu,Inventory inv,Component title){
        super(menu,inv,title);imageWidth=W;imageHeight=H;region=menu.initial.copy();
    }
    @Override protected void init(){
        super.init();leftPos=topPos=0;
        scale=Math.min(1,Math.min((width-16.0)/W,(height-20.0)/H));
        originX=(width-W*scale)/2;originY=(height-H*scale)/2;
        int modeWidth=Math.max(ProjectionUi.buttonWidth("白名单"),ProjectionUi.buttonWidth("黑名单"));
        filterMode=addRenderableWidget(ProjectionUi.create(FILTER_X+FILTER_W-modeWidth,RegionSettingsLayout.FILTER_MODE_Y,modeWidth,18,
                Component.literal(modeLabel()),b->act("whitelist","")));
        var field=RegionSettingsLayout.field(W,true);
        speedBox = new RegionValueBox(field.width()-2,field.height()-2);speedBox.setPosition(field.x()+1,field.y()+1);
        speedBox.setMaxLength(3);
        speedBox.setFilter(value -> value.matches("[0-9]*"));
        speedBox.setValue(Integer.toString(speed()));
        addRenderableWidget(speedBox);
        Component rename=Component.translatable("gui.recursivecraft.region.settings.rename");
        Component close=Component.translatable("gui.recursivecraft.region.settings.close");
        addRenderableWidget(ProjectionUi.create(SIDE,RegionSettingsLayout.MINING_FOOTER_Y,
                ProjectionUi.buttonWidth(rename.getString()),RegionSettingsLayout.BUTTON_H,rename,b->rename()));
        int closeWidth=ProjectionUi.buttonWidth(close.getString());
        addRenderableWidget(ProjectionUi.create(RegionSettingsLayout.right(W)-closeWidth,RegionSettingsLayout.MINING_FOOTER_Y,
                closeWidth,RegionSettingsLayout.BUTTON_H,close,b->onClose()));
    }
    private String modeLabel(){return region.getBoolean("whitelist")?"白名单":"黑名单";}
    private void rename(){
        String name=region.getString("name");
        // Close the real menu first so cursor items follow vanilla's return path.
        onClose();
        if(minecraft!=null)minecraft.setScreen(new RegionRenameScreen(menu.source,name,"mining_region"));
    }
    void receive(CompoundTag tag){
        var list=tag.getList("regions",Tag.TAG_COMPOUND);
        if(menu.source>=0&&menu.source<list.size()){
            region=list.getCompound(menu.source).copy();
            if(pending==region.getInt("speed"))pending=-1;
            if(speedBox!=null&&!speedBox.isFocused())speedBox.setValue(Integer.toString(speed()));
            if(filterMode!=null)filterMode.setMessage(Component.literal(modeLabel()));
        }
    }
    private void act(String action,String value){TerminalFeaturesClient.send("mining_region",action,value,menu.source);}
    private List<String> filters(){return region.getList("filter",Tag.TAG_STRING).stream().map(Tag::getAsString).toList();}
    private int speed(){return pending>0?pending:Math.clamp(region.getInt("speed"),1,256);}
    @Override protected void renderLabels(GuiGraphics g,int x,int y){}
    @Override public void render(GuiGraphics g,int mx,int my,float p){
        g.fill(0,0,width,height,0xA8000000);
        g.pose().pushPose();g.pose().translate(originX,originY,0);g.pose().scale((float)scale,(float)scale,1);
        try{inContent(()->{super.render(g,(int)x(mx),(int)y(my),p);return null;});}
        finally{g.flush();g.pose().popPose();}
        if(!RegionSettingsUi.informationTooltip(g,font,W,region.getString("name"),meta(),x(mx),y(my),mx,my))renderTooltip(g,mx,my);
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float p){renderBg(g,p,mx,my);}
    @Override protected void renderSlotHighlight(GuiGraphics g,net.minecraft.world.inventory.Slot slot,int mx,int my,float partial) {
        MachineSlots.highlight(g,slot);
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my){
        AeUi.panel(g,0,0,W,H);
        String title=Component.translatable("gui.recursivecraft.region.settings.title").getString();
        RegionSettingsUi.header(g,font,0,0,W,title,"挖掘选区",region.getString("name"),meta());
        toggle(g,"挖掘开关",region.getBoolean("enabled"),mx,my);
        text(g,"挖掘速度",SIDE,RegionSettingsLayout.VALUE_LABEL_Y,AeUi.TEXT);
        text(g,"行/t",RegionSettingsLayout.inputX(W,true),RegionSettingsLayout.VALUE_LABEL_Y,AeUi.MUTED);
        var slider=RegionSettingsLayout.sliderHit(W,true);
        RegionSettingsUi.value(g,0,0,W,true,(speed()-1)/255d,0,dragging||slider.contains(mx,my),speedBox!=null&&speedBox.isFocused());
        text(g,"工具",RegionSettingsLayout.TOOL_X-1,RegionSettingsLayout.VALUE_LABEL_Y,AeUi.TEXT);
        MachineSlots.single(g,RegionSettingsLayout.TOOL_X,RegionSettingsLayout.TOOL_Y);
        text(g,"过滤名单",FILTER_X,RegionSettingsLayout.FILTER_MODE_Y+6,AeUi.TEXT);renderFilter(g,mx,my);
        text(g,"物品栏",RegionSettingsLayout.INVENTORY_X-1,RegionSettingsLayout.INVENTORY_LABEL_Y,AeUi.TEXT);
        MachineSlots.player(g,RegionSettingsLayout.INVENTORY_X,RegionSettingsLayout.INVENTORY_Y,RegionSettingsLayout.HOTBAR_Y);
    }
    private String meta(){
        BlockPos a=BlockPos.of(region.getLong("a")),b=BlockPos.of(region.getLong("b"));
        String dimension=switch(region.getString("dimension")){
            case "minecraft:overworld"->"主世界";case "minecraft:the_nether"->"下界";case "minecraft:the_end"->"末地";default->region.getString("dimension");};
        return dimension+" · "+(Math.abs(a.getX()-b.getX())+1)+"×"+(Math.abs(a.getY()-b.getY())+1)+"×"+(Math.abs(a.getZ()-b.getZ())+1)
                +" · "+a.getX()+" / "+a.getY()+" / "+a.getZ();
    }
    private void renderFilter(GuiGraphics g,int mx,int my){
        AeUi.wellFrame(g,FILTER_X,FILTER_Y,FILTER_W,FILTER_H);
        var filters=filters();scroll=Math.clamp(scroll,0,Math.max(0,(filters.size()+COLS-1)/COLS-ROWS));
        int visible=Math.min(COLS*ROWS,filters.size()-scroll*COLS);
        if(visible>0){
            int rows=(visible+COLS-1)/COLS,cols=Math.min(COLS,visible);
            g.fill(FILTER_X+1,FILTER_Y+1,FILTER_X+1+18*cols,FILTER_Y+1+18*rows,AeUi.HILITE);
            g.fill(FILTER_X+2,FILTER_Y+2,FILTER_X+18*cols,FILTER_Y+18*rows,AeUi.PANEL);
            for(int i=0;i<visible;i++){
                int px=FILTER_X+2+(i%COLS)*18,py=FILTER_Y+2+(i/COLS)*18;
                var id=ResourceLocation.tryParse(filters.get(scroll*COLS+i));
                if(id!=null){AeUi.slotFace(g,px,py);g.renderItem(new ItemStack(BuiltInRegistries.BLOCK.get(id)),px,py);
                    if(hit(mx,my,px-1,py-1,18,18))g.renderOutline(px-1,py-1,18,18,0xFFFF6060);}
            }
        }
        AeUi.wellScrollbar(g,FILTER_X,FILTER_Y,FILTER_W,FILTER_H,ROWS,scroll,(filters.size()+COLS-1)/COLS);
    }
    private static void text(GuiGraphics g,String s,int x,int y,int color){JoinedUpgradeSidecar.drawText(g,s,x,y,color);}
    private void toggle(GuiGraphics g,String label,boolean on,int mx,int my){
        var toggle=RegionSettingsLayout.toggle(W);
        text(g,label,SIDE,toggle.y()+2,AeUi.TEXT);
        AeUi.toggle(g,toggle.x(),toggle.y(),on,toggle.contains(mx,my));
    }
    private boolean hit(double mx,double my,int x,int y,int w,int h){return mx>=x&&mx<x+w&&my>=y&&my<y+h;}
    private void speed(double mx,boolean force){
        int value=1+(int)Math.round(AeScaleSlider.ratio(mx,SLIDER_X,SLIDER_W)*255);
        boolean changed=value!=speed();if(!force&&!changed)return;
        pending=value;act("speed",Integer.toString(value));if(changed)UpgradeClickSound.play();
        if(speedBox!=null&&!speedBox.isFocused())speedBox.setValue(Integer.toString(value));
    }
    private void commitSpeedBox(){
        if(speedBox==null||!speedBox.isFocused())return;
        try{
            int value=Math.clamp(Integer.parseInt(speedBox.getValue()),1,256);
            if(value!=speed()){pending=value;act("speed",Integer.toString(value));UpgradeClickSound.play();}
            speedBox.setValue(Integer.toString(value));
        }catch(NumberFormatException ignored){speedBox.setValue(Integer.toString(speed()));}
        speedBox.setFocused(false);
    }
    @Override public void onClose(){commitSpeedBox();super.onClose();}
    @Override public boolean mouseClicked(double mx,double my,int button){
        return inContent(()->clickContent(x(mx),y(my),button));
    }
    private boolean clickContent(double mx,double my,int button){
        if(speedBox!=null&&speedBox.isFocused()&&!RegionSettingsLayout.field(W,true).contains(mx,my))commitSpeedBox();
        if(button==0&&RegionSettingsLayout.toggle(W).contains(mx,my)){act("toggle","");UpgradeClickSound.play();return true;}
        if(button==0&&RegionSettingsLayout.sliderHit(W,true).contains(mx,my)){dragging=true;speed(mx,true);return true;}
        if(hit(mx,my,FILTER_X,FILTER_Y,FILTER_W,FILTER_H)){
            if(!menu.getCarried().isEmpty()){
                if(menu.getCarried().getItem() instanceof BlockItem block){act("filter_carried",BuiltInRegistries.BLOCK.getKey(block.getBlock()).toString());UpgradeClickSound.play();}
                return true;
            }
            int col=(int)Math.floor((mx-FILTER_X-1)/18),row=(int)Math.floor((my-FILTER_Y-1)/18),index=(scroll+row)*COLS+col;
            var list=filters();if(col>=0&&col<COLS&&row>=0&&row<ROWS&&index>=0&&index<list.size()){act("filter_remove",list.get(index));UpgradeClickSound.play();}return true;
        }
        return super.mouseClicked(mx,my,button);
    }
    @Override public boolean mouseDragged(double x,double y,int b,double dx,double dy){if(dragging&&b==0){speed(x(x),false);return true;}return inContent(()->super.mouseDragged(x(x),y(y),b,dx/scale,dy/scale));}
    @Override public boolean mouseReleased(double x,double y,int b){if(dragging&&b==0){speed(x(x),true);dragging=false;return true;}return inContent(()->super.mouseReleased(x(x),y(y),b));}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){if(hit(x(x),y(y),FILTER_X,FILTER_Y,FILTER_W,FILTER_H)){scroll=Math.max(0,scroll-(int)Math.signum(dy));return true;}return inContent(()->super.mouseScrolled(x(x),y(y),dx,dy));}
    @Override public boolean keyPressed(int key,int scan,int modifiers){
        if(speedBox!=null&&speedBox.isFocused()&&(key==257||key==335)){commitSpeedBox();return true;}
        return super.keyPressed(key,scan,modifiers);
    }
    @Override public void mouseMoved(double mx,double my){inContent(()->{super.mouseMoved(x(mx),y(my));return null;});}
    @Override protected boolean isHovering(int sx,int sy,int sw,int sh,double mx,double my){
        // Native paths are already mapped; Mouse Tweaks queries findSlot with screen coordinates.
        return super.isHovering(sx,sy,sw,sh,contentCoordinates?mx:x(mx),contentCoordinates?my:y(my));
    }
    public Rect2i filterDropArea(){
        int left=(int)Math.floor(originX+FILTER_X*scale),top=(int)Math.floor(originY+FILTER_Y*scale);
        int right=(int)Math.ceil(originX+(FILTER_X+FILTER_W)*scale),bottom=(int)Math.ceil(originY+(FILTER_Y+FILTER_H)*scale);
        return new Rect2i(left,top,right-left,bottom-top);
    }
    public void dropFilterIngredient(ItemStack stack){if(stack.getItem() instanceof BlockItem block){act("filter_add",BuiltInRegistries.BLOCK.getKey(block.getBlock()).toString());UpgradeClickSound.play();}}
    private double x(double p){return(p-originX)/scale;}private double y(double p){return(p-originY)/scale;}
    @Override public int getGuiLeft(){return(int)originX;}@Override public int getGuiTop(){return(int)originY;}
    @Override public int getXSize(){return(int)(W*scale);}@Override public int getYSize(){return(int)(H*scale);}
    @Override public InferencePanelLayout.Rect panelBounds(){return new InferencePanelLayout.Rect(getGuiLeft(),getGuiTop(),getXSize(),getYSize());}
    @Override public double contentScale(){return scale;}
    @Override public InferencePanelLayout.Rect slotBounds(net.minecraft.world.inventory.Slot slot){return new InferencePanelLayout.Rect((int)(originX+slot.x*scale),(int)(originY+slot.y*scale),(int)Math.ceil(16*scale),(int)Math.ceil(16*scale));}
}
