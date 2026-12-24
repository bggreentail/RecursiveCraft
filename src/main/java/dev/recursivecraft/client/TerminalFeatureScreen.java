package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Legacy growth and region management panels. Time controls use the native terminal drawer. */
final class TerminalFeatureScreen extends Screen {
    final String feature;
    private CompoundTag data;
    private int left,top,panelWidth,panelHeight,scroll;
    private EditBox regionName;
    TerminalFeatureScreen(String feature,CompoundTag data) {
        super(Component.literal(switch(feature) {case "growth"->"合成 CPU";case "demagnet"->"消磁区域管理";default->"加速升级 · 机器加速";}));
        this.feature=feature;this.data=data;
    }
    void receive(CompoundTag next) {data=next;rebuildWidgets();}
    private void send(String action,String value,int amount) {TerminalFeaturesClient.send(feature,action,value,amount);}
    private void button(int x,int y,int w,String label,Runnable action) {
        addRenderableWidget(AeLightButton.create(x,y,w,20,Component.literal(label),ignored->action.run()));
    }
    @Override protected void init() {
        panelWidth=Math.min(620,width-16);panelHeight=Math.min(390,height-16);
        left=(width-panelWidth)/2;top=(height-panelHeight)/2;
        button(left+panelWidth-64,top+8,54,"返回",this::onClose);
        if(feature.equals("growth")) {
            ListTag list=data.getList("materials",Tag.TAG_COMPOUND);
            int rows=Math.max(1,(panelHeight-157)/28);scroll=Math.clamp(scroll,0,Math.max(0,list.size()-rows));
            for(int i=scroll;i<Math.min(list.size(),scroll+rows);i++) {
                var row=list.getCompound(i);String id=row.getString("item");int y=top+130+(i-scroll)*28;
                button(left+panelWidth-123,y,54,"投入 1",()->send("add",id,1));
                button(left+panelWidth-65,y,54,"投入 64",()->send("add",id,64));
            }
        } else if(feature.equals("demagnet")) {
            button(left+12,top+40,160,"进入世界选择两个角",()->send("begin","",0));
            regionName=new EditBox(font,left+180,top+40,panelWidth-192,20,Component.literal("区域名称"));
            regionName.setMaxLength(48);regionName.setHint(Component.literal("输入名称，点击对应区域的重命名"));addRenderableWidget(regionName);
            ListTag list=data.getList("regions",Tag.TAG_COMPOUND);
            int rows=Math.max(1,(panelHeight-99)/42);scroll=Math.clamp(scroll,0,Math.max(0,list.size()-rows));
            for(int i=scroll;i<Math.min(list.size(),scroll+rows);i++) {
                int index=i,y=top+78+(i-scroll)*42;var row=list.getCompound(i);
                button(left+panelWidth-170,y,48,row.getBoolean("enabled")?"禁用":"启用",()->send("toggle","",index));
                button(left+panelWidth-118,y,58,"重命名",()->send("rename",regionName.getValue(),index));
                button(left+panelWidth-56,y,44,"删除",()->send("remove","",index));
            }

        }
    }
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        g.fill(0,0,width,height,0x90000000);AeUpgradeStyle.panel(g,left,top,panelWidth,panelHeight);
        g.drawString(font,title,left+12,top+14,AeUpgradeStyle.TEXT,false);
        g.fill(left+4,top+33,left+panelWidth-4,top+35,AeUpgradeStyle.ACCENT);
        if(feature.equals("growth")) {
            text(g,"每颗 AE CPU 承载一个订单；共处理单元决定该订单并行",12,44);
            text(g,"订单名额 "+data.getInt("order_slots")+"    合成 "+data.getLong("effective_operations")+" 次 / 刻",12,62);
            text(g,"基础 1 单 / 1 机 / 4K；最大存储 "+data.getLong("max_storage"),12,80);
            text(g,data.getBoolean("debug")?"调试 ON：并行 "+data.getInt("debug_lanes")+" / 合成 "+data.getInt("debug_operations")+" 次 / 刻":"逻辑矩阵仅提升合成与回收速度",12,98);
            var list=data.getList("materials",Tag.TAG_COMPOUND);int rows=Math.max(1,(panelHeight-157)/28);
            for(int i=scroll;i<Math.min(list.size(),scroll+rows);i++) {
                var row=list.getCompound(i);int y=top+130+(i-scroll)*28;
                var id=ResourceLocation.tryParse(row.getString("item"));ItemStack item=id==null?ItemStack.EMPTY:new ItemStack(BuiltInRegistries.ITEM.get(id));
                AeUpgradeStyle.slot(g,left+12,y);g.renderItem(item,left+13,y+1);
                String value="速度 +8";
                g.drawString(font,font.plainSubstrByWidth(item.getHoverName().getString()+" · "+value+" · 库存 "+row.getLong("count"),panelWidth-175),left+36,y+6,AeUpgradeStyle.TEXT,false);
            }
        } else if(feature.equals("demagnet")) {
            var list=data.getList("regions",Tag.TAG_COMPOUND);int rows=Math.max(1,(panelHeight-99)/42);
            for(int i=scroll;i<Math.min(list.size(),scroll+rows);i++) {
                var row=list.getCompound(i);int y=78+(i-scroll)*42;
                text(g,font.plainSubstrByWidth(row.getString("name")+" · "+row.getString("dimension"),panelWidth-200),12,y+2);
                text(g,BlockPos.of(row.getLong("a")).toShortString()+" → "+BlockPos.of(row.getLong("b")).toShortString(),12,y+17);
            }
            if(list.isEmpty())text(g,"暂无区域。进入世界后右键选两角，左键取消。",12,85);

        }
        super.render(g,mx,my,partial);
    }
    private void text(GuiGraphics g,String value,int x,int y) {g.drawString(font,font.plainSubstrByWidth(value,panelWidth-x-10),left+x,top+y,AeUpgradeStyle.TEXT,false);}
    private static String formatTime(long ms){long seconds=ms/1000;return seconds/3600+" 小时 "+seconds/60%60+" 分 "+seconds%60+" 秒";}
    @Override public boolean mouseScrolled(double x,double y,double horizontal,double vertical) {
        scroll=Math.max(0,scroll-(int)Math.signum(vertical));rebuildWidgets();return true;
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void onClose(){minecraft.setScreen(null);net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.recursivecraft.network.CraftlinePayloads.OpenAeTerminal());}
    @Override public void renderBackground(GuiGraphics g,int x,int y,float partial){}
}
