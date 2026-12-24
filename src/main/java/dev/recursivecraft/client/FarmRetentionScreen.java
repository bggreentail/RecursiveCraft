package dev.recursivecraft.client;

import dev.recursivecraft.content.FarmRetentionLayout;
import dev.recursivecraft.content.FarmRetentionMenu;
import dev.recursivecraft.network.FarmRetentionPayload;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Compact native container; texture pixels never participate in slot geometry. */
public final class FarmRetentionScreen extends FittedMachineScreen<FarmRetentionMenu> {
    private EditBox minimum;
    private Button save,mark,clear;
    private int displayed=-1,lastMinimum=-1;
    public FarmRetentionScreen(FarmRetentionMenu menu,Inventory inventory,Component title) {
        super(menu,inventory,title);imageWidth=FarmRetentionLayout.WIDTH;imageHeight=FarmRetentionLayout.HEIGHT;
    }
    @Override protected void init() {
        super.init();displayed=-1;lastMinimum=-1;
        for(int i=0;i<16;i++) {
            final int index=i;
            addRenderableWidget(new Button(leftPos+FarmRetentionLayout.x(i)-1,topPos+FarmRetentionLayout.keyY(i)-1,
                    18,18,Component.empty(),button->sendButton(200+index),supplier->supplier.get()) {
                @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial) {
                    AeUi.slotFrame(g,getX(),getY(),AeUi.PANEL);
                    ItemStack key=menu.key(index);
                    if(!key.isEmpty())g.renderItem(key,getX()+1,getY()+1);
                    if(menu.selected()==index)g.renderOutline(getX()-1,getY()-1,20,20,AeUi.ACCENT);
                }
            });
        }
        addRenderableWidget(ProjectionUi.create(leftPos+imageWidth-34,topPos+5,28,18,Component.literal("返回"),b->sendButton(302)));
        minimum=ProjectionUi.edit(leftPos+36,topPos+112,28,10,Component.literal("最低保留量"));
        minimum.setFilter(s->s.isEmpty()||s.matches("[0-9]{1,2}"));addRenderableWidget(minimum);
        save=addRenderableWidget(ProjectionUi.create(leftPos+73,topPos+108,30,18,Component.literal("保存"),b->save()));
        mark=addRenderableWidget(ProjectionUi.create(leftPos+107,topPos+108,30,18,Component.literal("标记"),b->sendButton(300)));
        clear=addRenderableWidget(ProjectionUi.create(leftPos+141,topPos+108,30,18,Component.literal("清除"),b->sendButton(301)));
        mark.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("将游标物品复制为保留规则；真实物品仍留在游标")));
        clear.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("清除没有模板与储备的规则")));
    }
    private void sendButton(int id) {
        if(minecraft!=null&&minecraft.gameMode!=null)minecraft.gameMode.handleInventoryButtonClick(menu.containerId,id);
    }
    private void save() {
        try { PacketDistributor.sendToServer(new FarmRetentionPayload(menu.containerId,menu.selected(),Integer.parseInt(minimum.getValue()))); }
        catch(NumberFormatException ignored) { }
    }
    @Override protected void containerTick() {
        super.containerTick();int selected=menu.selected(),value=menu.minimum(selected);
        if(displayed!=selected||!minimum.isFocused()&&lastMinimum!=value) {
            minimum.setValue(Integer.toString(value));displayed=selected;lastMinimum=value;
        }
        boolean installed=menu.installed();minimum.setEditable(installed&&!menu.key(selected).isEmpty());
        int requested=-1;try{requested=Integer.parseInt(minimum.getValue());}catch(NumberFormatException ignored){}
        save.active=installed&&!menu.key(selected).isEmpty()&&requested>=0&&requested<=menu.key(selected).getMaxStackSize();
        mark.active=installed&&!menu.getCarried().isEmpty()&&menu.held(selected)==0;
        clear.active=installed&&!menu.key(selected).isEmpty()&&menu.held(selected)==0;
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        paintPanel(g,leftPos,topPos);
        for(int i=0;i<16;i++)MachineSlots.single(g,leftPos+FarmRetentionLayout.x(i),topPos+FarmRetentionLayout.reserveY(i));
        MachineSlots.player(g,leftPos+9,topPos+FarmRetentionLayout.INVENTORY_Y,topPos+FarmRetentionLayout.HOTBAR_Y);
    }
    static void paintPanel(GuiGraphics g,int x,int y) {
        AeUi.panel(g,x,y,FarmRetentionLayout.WIDTH,FarmRetentionLayout.HEIGHT);
        g.fill(x+8,y+25,x+172,y+26,AeUi.HILITE);
        g.fill(x+8,y+156,x+172,y+157,AeUi.HILITE);
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {
        g.drawString(font,title,9,10,AeUi.TEXT,false);
        g.drawString(font,"最低",9,113,AeUi.TEXT,false);
        int index=menu.selected();
        g.drawString(font,"可用 "+menu.available(index)+"   保种 "+menu.held(index),9,132,AeUi.TEXT,false);
        ItemStack key=menu.key(index);
        String status=!menu.installed()?"未安装保种卡":key.isEmpty()?"":menu.held(index)<menu.minimum(index)?
                "缺种 "+(menu.minimum(index)-menu.held(index)):"";
        if(!status.isEmpty())g.drawString(font,status,9,144,AeUi.RED,false);
    }
    @Override protected void renderOverlay(GuiGraphics g,int sx,int sy,float partial) {
        int mx=(int)local(sx), my=(int)local(sy);
        renderTooltip(g,sx,sy);
        for(int i=0;i<16;i++) {
            int x=leftPos+FarmRetentionLayout.x(i),y=topPos+FarmRetentionLayout.keyY(i);
            if(mx>=x-1&&mx<x+17&&my>=y-1&&my<y+17&&!menu.key(i).isEmpty()) {
                List<Component> lines=new ArrayList<>();lines.add(menu.key(i).getHoverName());
                lines.add(Component.literal("可用 "+menu.available(i)+" · 保种 "+menu.held(i)+" / "+menu.minimum(i)));
                lines.add(Component.literal("可用为机内待回传余量；上格为规则，下格为真实储备"));
                if(!menu.installed())lines.add(Component.literal("未安装保种卡，独立种子产出与自动保留尚未解锁"));
                else if(menu.held(i)<menu.minimum(i))lines.add(Component.literal(menu.held(i)==0?
                        "缺少启动种子或原料；卡片不会凭空补种，可在下格补入":
                        "现有模板与储备未达到最低量；等待产出补足或在下格补入"));
                g.renderComponentTooltip(font,lines,sx,sy);
            }
        }
    }
}
