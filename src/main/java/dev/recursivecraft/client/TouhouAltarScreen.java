package dev.recursivecraft.client;

import dev.recursivecraft.network.TouhouAltarPayloads.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.*;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.core.registries.BuiltInRegistries;

/** Read-only recipe icons plus explicit execution. Altar has no native container to replace. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class TouhouAltarScreen extends Screen {
    private final long position;
    private State state;
    private String selected="";
    private int scroll,ticks;
    private TouhouAltarLayout layout;
    private Button execute,cancel;
    private EditBox count;
    public TouhouAltarScreen(long position){super(Component.literal("祭坛特殊操作"));this.position=position;}
    @SubscribeEvent public static void key(ClientTickEvent.Post event){
        var mc=Minecraft.getInstance();
        if(mc.screen==null&&mc.level!=null&&mc.player!=null&&mc.hitResult instanceof BlockHitResult hit
                &&BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(hit.getBlockPos()).getBlock()).toString().equals("touhou_little_maid:altar")
                &&RecursiveCraftClient.INFERENCE_KEY.consumeClick()){mc.setScreen(new TouhouAltarScreen(hit.getBlockPos().asLong()));}
    }
    public static void receive(State state){if(Minecraft.getInstance().screen instanceof TouhouAltarScreen screen&&screen.position==state.position()){boolean rebuild=screen.state==null||!screen.state.entries().stream().map(Entry::recipe).toList().equals(state.entries().stream().map(Entry::recipe).toList());screen.state=state;if(screen.selected.isEmpty()&&!state.entries().isEmpty())screen.selected=state.entries().getFirst().recipe();if(rebuild)screen.init();else screen.refreshButtons();}}
    protected void init(){
        clearWidgets();layout=TouhouAltarLayout.centered(width,height);
        String previous=count==null?"1":count.getValue();count=ProjectionUi.edit(layout.x()+10,layout.actionY()+5,32,12,Component.literal("次数"));count.setTooltip(Tooltip.create(Component.literal("执行次数")));count.setMaxLength(4);count.setFilter(s->s.matches("[0-9]*"));count.setValue(previous);addRenderableWidget(count);
        for(int i=0;i<3;i++){int row=i,index=scroll+i;
            if(state==null||index>=state.entries().size())continue;var entry=state.entries().get(index);
            var button=new Button(layout.iconX(),layout.rowY(row),22,22,Component.literal(entry.name()),ignored->{selected=entry.recipe();refreshButtons();},supplier->supplier.get()){
                protected void renderWidget(GuiGraphics g,int mx,int my,float partial){TouhouAltarUi.icon(g,getX(),getY(),entry.icon(),isHoveredOrFocused(),selected.equals(entry.recipe()),active);}
            };button.setTooltip(Tooltip.create(Component.literal(entry.name()+" · "+entry.recipe())));addRenderableWidget(button);
        }
        execute=addRenderableWidget(ProjectionUi.create(layout.x()+64,layout.actionY(),54,20,Component.literal("执行"),b->send("start")));
        cancel=addRenderableWidget(ProjectionUi.create(layout.x()+124,layout.actionY(),54,20,Component.literal("取消作业"),b->send("cancel")));
        addRenderableWidget(ProjectionUi.create(layout.x()+184,layout.actionY(),64,20,Component.literal("返回"),b->onClose()));refreshButtons();
        if(state==null)send("status");
    }
    private int countValue(){try{return Integer.parseInt(count.getValue());}catch(NumberFormatException ignored){return 0;}}
    private Entry selected(){return state==null?null:state.entries().stream().filter(e->e.recipe().equals(selected)).findFirst().orElse(null);}
    private void refreshButtons(){var entry=selected();execute.active=entry!=null&&!state.busy()&&countValue()>0&&countValue()<=1024&&state.power()>=entry.power()*countValue();cancel.active=state!=null&&state.busy();}
    private void send(String action){PacketDistributor.sendToServer(new Action(position,action,selected,countValue()));}
    public void tick(){super.tick();refreshButtons();if(++ticks%20==0)send("status");}
    public boolean isPauseScreen(){return false;}
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial){} // Screen.render calls this again after content.
    public boolean mouseScrolled(double x,double y,double dx,double dy){if(state!=null&&x>=layout.x()&&x<layout.x()+TouhouAltarLayout.WIDTH&&y>=layout.y()+36&&y<layout.actionY()){int next=Math.max(0,Math.min(Math.max(0,state.entries().size()-3),scroll-(int)Math.signum(dy)));if(next!=scroll){scroll=next;init();}return true;}return super.mouseScrolled(x,y,dx,dy);}
    public void render(GuiGraphics g,int mx,int my,float partial){
        g.fill(0,0,width,height,0x88000000);TouhouAltarUi.content(g,layout,state,scroll);
        super.render(g,mx,my,partial);
        String message=state==null?"读取祭坛…":state.status();var entry=selected();
        if(message.isEmpty()&&entry!=null&&state.power()<entry.power()*Math.max(1,countValue()))message="order.recursivecraft.touhou_insufficient_power";
        TouhouAltarUi.status(g,layout,message);
        if(state!=null)for(int i=0;i<3&&scroll+i<state.entries().size();i++){
            var row=state.entries().get(scroll+i);for(int n=0;n<row.ingredients().size();n++){
                int x=layout.x()+38+n*18,y=layout.rowY(i)+11;
                if(mx>=x&&mx<x+16&&my>=y&&my<y+16)g.renderTooltip(font,row.ingredients().get(n),mx,my);
            }
        }
    }
}
