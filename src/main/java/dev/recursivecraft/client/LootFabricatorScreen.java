package dev.recursivecraft.client;

import dev.recursivecraft.content.LootFabricatorBlockEntity;
import dev.recursivecraft.content.LootFabricatorMenu;
import dev.recursivecraft.network.EntityScanPayloads.LootTableView;
import dev.recursivecraft.network.LootFabricatorPayloads;
import dev.recursivecraft.schematic.Schematic;
import dev.recursivecraft.schematic.ProjectionStructureService;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** Native AE workbench: library, upright preview and independently scrollable statistics. */
public final class LootFabricatorScreen extends AbstractContainerScreen<LootFabricatorMenu>
        implements ContainerScreenGeometry {
    private static final int W=560,H=356,LX=8,LY=64,LW=170,LH=150,PX=186,PY=40,PW=366,PH=174;
    private static final String[] TABS={"结构方块","宝箱信息","材料清单"};
    private record Row(ItemStack icon,String label,String detail,long count) { }
    private List<LootTableView> scans=List.of();
    private String selected="";
    private CompoundTag inference=new CompoundTag(),previewTag=new CompoundTag();
    private Schematic preview;
    private List<Row> blockRows=List.of(),chestRows=List.of(),materialRows=List.of();
    private int scroll,infoScroll,tab;
    private CompactUpgradeEditBox search;
    private Button mode,run,output;
    private double scale=1,originX,originY;
    private boolean dragging, mapped;
    private final MachineScrollDrag rail = new MachineScrollDrag();
    private String hoveredLibrary;
    private boolean withLocal(java.util.function.BooleanSupplier action) {
        boolean previous = mapped;
        mapped = true;
        try { return action.getAsBoolean(); } finally { mapped = previous; }
    }
    @Override protected boolean isHovering(int left,int top,int width,int height,double mx,double my) {
        return super.isHovering(left,top,width,height,mapped?mx:x(mx),mapped?my:y(my));
    }
    private Row hoveredInfo;
    private final Set<String> requestedLoot = new HashSet<>();

    public LootFabricatorScreen(LootFabricatorMenu menu,Inventory inventory,Component title){
        super(menu,inventory,title);imageWidth=W;imageHeight=H;
    }
    @Override protected void init(){
        super.init();leftPos=topPos=0;rail.cancel();dragging=false;
        String query=search==null?"":search.getValue();
        scale=Math.max(.1,Math.min(1,Math.min((width-16.0)/W,(height-24.0)/H)));
        originX=(width-W*scale)/2;originY=(height-H*scale)/2;
        search=new CompactUpgradeEditBox(LW-8,10,Component.literal("搜索"));search.setPosition(LX+4,44);
        search.setValue(query);search.setHint(Component.literal("搜索"));search.setResponder(s->scroll=0);addRenderableWidget(search);
        mode=addRenderableWidget(ProjectionUi.create(124,12,72,18,Component.literal(modeLabel()),b->button(102)));
        addRenderableWidget(new Button(W-19,-5,18,20,Component.literal("返回"),b->onClose(),supplier->supplier.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float p){JoinedUpgradeSidecar.returnButton(g,getX(),getY(),isHoveredOrFocused());}
        });
        for(int i=0;i<TABS.length;i++){int chosen=i;addRenderableWidget(ProjectionUi.create(PX+i*58,220,54,18,Component.literal(TABS[i]),b->{tab=chosen;infoScroll=0;}));}
        run=addRenderableWidget(ProjectionUi.create(8,329,62,18,Component.literal(runLabel()),b->button(100)));
        output=addRenderableWidget(ProjectionUi.create(76,329,98,18,Component.literal(outputLabel()),b->button(101)));
        PacketDistributor.sendToServer(new LootFabricatorPayloads.Request(menu.blockPos().asLong()));
    }
    private void button(int id){if(minecraft!=null&&minecraft.gameMode!=null)minecraft.gameMode.handleInventoryButtonClick(menu.containerId,id);}
    private boolean structure(){return inference.getBoolean("structure_mode");}
    private String modeLabel(){return structure()?"结构模式":"箱子模式";}
    private String runLabel(){return menu.data(0)!=0?"暂停推演":"开始推演";}
    private String outputLabel(){return menu.data(17)!=0?"输出：相邻容器":"输出：AE 网络";}
    private List<String> names(){return inference.getList("structures",Tag.TAG_STRING).stream().map(Tag::getAsString)
            .filter(n->search==null||PinyinSearch.matches(ProjectionStructureService.displayName(n),n,search.getValue())).toList();}
    private List<LootTableView> tables(){return scans.stream().filter(s->search==null||PinyinSearch.matches(s.name(),s.lootTable(),search.getValue())).toList();}
    public void updateState(LootFabricatorPayloads.State state){
        if(state.position()!=menu.blockPos().asLong())return;
        boolean changed=structure()!=state.inference().getBoolean("structure_mode");
        scans=state.scans();selected=state.selected();inference=state.inference().copy();
        if(changed)scroll=infoScroll=0;
        var next=inference.getCompound("program").getCompound("preview");
        if(!previewTag.equals(next)){previewTag=next.copy();preview=decode(next);SchematicGuiPreview.release();infoScroll=0;}
        blockRows=rows(previewTag.getList("block_counts",Tag.TAG_COMPOUND),true);
        materialRows=rows(inference.getCompound("program").getList("materials",Tag.TAG_COMPOUND),false);
        var containers=new ArrayList<Row>();
        for(var value:previewTag.getList("containers",Tag.TAG_COMPOUND)){
            var entry=(CompoundTag)value;var id=ResourceLocation.tryParse(entry.getString("id"));
            var icon=id==null?ItemStack.EMPTY:new ItemStack(BuiltInRegistries.BLOCK.get(id));
            String table=entry.getString("table");var pos=BlockPos.of(entry.getLong("pos"));
            containers.add(new Row(icon,icon.isEmpty()?entry.getString("id"):icon.getHoverName().getString(),
                    pos.toShortString()+" · "+(table.isEmpty()?"无战利品表":table),table.isEmpty()?0:1));
        }
        chestRows=List.copyOf(containers);
        if(mode!=null)mode.setMessage(Component.literal(modeLabel()));
    }
    private List<Row> rows(ListTag data,boolean blocks){
        var result=new ArrayList<Row>();for(var value:data){var entry=(CompoundTag)value;var id=ResourceLocation.tryParse(entry.getString("id"));if(id==null)continue;
            var stack=new ItemStack(blocks?BuiltInRegistries.BLOCK.get(id).asItem():BuiltInRegistries.ITEM.get(id));
            String name=blocks?BuiltInRegistries.BLOCK.get(id).getName().getString():stack.getHoverName().getString();
            result.add(new Row(stack,name,id.toString(),entry.getLong("count")));}
        result.sort(Comparator.comparingLong(Row::count).reversed().thenComparing(Row::detail));return List.copyOf(result);
    }
    private static Schematic decode(CompoundTag tag){
        var mc=net.minecraft.client.Minecraft.getInstance();if(mc.level==null)return null;
        int w=tag.getInt("w"),h=tag.getInt("h"),d=tag.getInt("d");int[] blocks=tag.getIntArray("blocks");
        if(w<1||h<1||d<1||(long)w*h*d>32768||blocks.length!=w*h*d)return null;
        var palette=new ArrayList<net.minecraft.world.level.block.state.BlockState>();
        for(var state:tag.getList("palette",Tag.TAG_COMPOUND))palette.add(NbtUtils.readBlockState(mc.level.registryAccess().lookupOrThrow(Registries.BLOCK),(CompoundTag)state));
        if(palette.isEmpty()||Arrays.stream(blocks).anyMatch(i->i<0||i>=palette.size()))return null;
        return new Schematic(w,h,d,palette,blocks,Map.of(),List.of());
    }
    @Override protected void containerTick(){super.containerTick();run.setMessage(Component.literal(runLabel()));output.setMessage(Component.literal(outputLabel()));}
    @Override public void render(GuiGraphics g,int mx,int my,float partial){
        g.fill(0,0,width,height,0xA8000000);g.pose().pushPose();if(!MachineLayoutEditor.editing(this)){g.pose().translate(originX,originY,0);g.pose().scale((float)scale,(float)scale,1);}
        hoveredInfo=null;hoveredLibrary=null;
        try { withLocal(()->{super.render(g,(int)x(mx),(int)y(my),partial);return true;}); }
        finally {g.flush();g.pose().popPose();}
        GuiLayering.beginTooltip(g);renderTooltip(g,mx,my);
        if(hoveredLibrary!=null)g.renderTooltip(font,Component.literal(hoveredLibrary),mx,my);
        if(hoveredInfo!=null)g.renderComponentTooltip(font,infoTooltip(hoveredInfo),mx,my);
        GuiLayering.endTooltip(g);
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float p){renderBg(g,p,mx,my);}
    @Override protected void renderLabels(GuiGraphics g,int mx,int my){}
    @Override protected void renderSlotHighlight(GuiGraphics g,net.minecraft.world.inventory.Slot slot,int mx,int my,float partial) {
        MachineSlots.highlight(g,slot);
    }
    @Override protected void renderBg(GuiGraphics g,float p,int mx,int my){
        AeUi.panel(g,0,0,W,H);g.renderItem(dev.recursivecraft.content.ModContent.LOOT_FABRICATOR_ITEM.get().getDefaultInstance(),10,10);
        text(g,"推演仪",32,16,AeUi.TEXT);text(g,"升级",410,17,AeUi.MUTED);
        g.fill(8,34,W-8,35,AeUi.HILITE);g.fill(8,319,W-8,320,AeUi.HILITE);
        var upgrade=menu.getSlot(0);
        var first=menu.getSlot(LootFabricatorBlockEntity.UPGRADE_SLOTS);
        MachineSlots.upgrades(g,upgrade.x,upgrade.y,LootFabricatorBlockEntity.UPGRADE_SLOTS,1,false);
        MachineSlots.player(g,first.x,first.y,menu.getSlot(LootFabricatorBlockEntity.UPGRADE_SLOTS+27).y);
        for(int i=0;i<LootFabricatorBlockEntity.UPGRADE_SLOTS;i++)
            MachineSlots.upgradeMark(g,menu.getSlot(i),0,0);
        text(g,"物品栏",10,224,AeUi.TEXT);
        AeUpgradeStyle.inset(g,LX,40,LW,18,search.isFocused());AeUi.wellFrame(g,LX,LY,LW,LH);
        renderLibrary(g,mx,my);renderPreview(g);
        g.fill(PX+tab*58+2,239,PX+tab*58+52,241,AeUi.ACCENT);
        g.pose().pushPose();g.pose().translate(0,0,700);
        String summary=structure()?previewTag.getLong("total_blocks")+" 方块 · "+chestRows.size()+" 箱":"战利品预览";
        text(g,fit(summary,174),PX+178,225,AeUi.MUTED);renderStatistics(g,mx,my);
        String status=inference.getBoolean("loading")?"正在读取结构…":inference.getBoolean("queued_structure")?"已保存下一轮选择":Component.translatable("status.recursivecraft.loot_fabricator."+LootFabricatorBlockEntity.FabricatorStatus.values()[Math.clamp(menu.data(1),0,LootFabricatorBlockEntity.FabricatorStatus.values().length-1)].name().toLowerCase(Locale.ROOT)).getString();
        text(g,fit(status,222),322,323,AeUi.TEXT);
        text(g,compact(inference.getInt("cost"))+" AE/FE / 次",186,323,AeUi.MUTED);
        bar(g,186,338,124,menu.data(2)/(float)Math.max(1,menu.data(3)));bar(g,322,338,230,menu.data(4)/(float)Math.max(1,menu.data(5)));
        g.pose().popPose();
    }
    private List<Component> infoTooltip(Row row){
        var lines=new ArrayList<Component>();lines.add(Component.literal(row.label));lines.add(Component.literal(row.detail));
        if(tab!=1)return lines;
        if(!structure()){
            scans.stream().filter(s->s.key().equals(selected)).findFirst().ifPresent(scan->{
                lines.add(Component.literal("每次抽取出现概率（采样估计）"));
                for(var drop:scan.loot())lines.add(Component.literal(drop.stack().getHoverName().getString()+" · "+String.format(Locale.ROOT,"≈ %.2f%%",drop.probabilityPpm()/10000.0)));
            });return lines;
        }
        int split=row.detail.indexOf(" · ");if(split<0||row.count==0)return lines;
        String table=row.detail.substring(split+3);var data=inference.getCompound("loot_previews");
        if(!data.contains(table)){
            if(requestedLoot.add(table))PacketDistributor.sendToServer(new LootFabricatorPayloads.Select(menu.blockPos().asLong(),"loot_preview:"+table));
            lines.add(Component.literal("正在读取战利品…"));return lines;
        }
        lines.add(Component.literal("每次抽取出现概率（采样估计）"));
        for(var value:data.getList(table,Tag.TAG_COMPOUND)){
            var entry=(CompoundTag)value;var stack=ItemStack.parseOptional(minecraft.level.registryAccess(),entry.getCompound("stack"));
            lines.add(Component.literal(stack.getHoverName().getString()+" · "+String.format(Locale.ROOT,"≈ %.2f%%",entry.getInt("chance")/10000.0)));
        }
        return lines;
    }
    private void renderLibrary(GuiGraphics g,int mx,int my){
        var names=names();var tables=tables();int count=structure()?names.size():tables.size();scroll=Math.clamp(scroll,0,Math.max(0,count-7));
        for(int row=0;row<7&&row+scroll<count;row++){
            int index=row+scroll,top=LY+3+row*20;String key=structure()?names.get(index):tables.get(index).key();
            String label=structure()?ProjectionStructureService.displayName(key):tables.get(index).name();
            boolean chosen=key.equals(structure()?inference.getCompound("program").getString("name"):selected);
            if(hit(mx,my,LX+2,top,LW-6,20) && (scale<1 || font.width(label)>LW-30))hoveredLibrary=label;
            if(chosen||hit(mx,my,LX+2,top,LW-4,20))g.fill(LX+2,top,LX+LW-2,top+20,chosen?AeUi.ACCENT:AeUi.SUNK);
            var icon=structure()?Items.STRUCTURE_BLOCK.getDefaultInstance():tables.get(index).icon();g.renderItem(icon,LX+4,top+2);text(g,fit(label,LW-30),LX+24,top+6,AeUi.TEXT);
        }
        AeUi.wellScrollbar(g,LX,LY,LW,LH,7,scroll,count);
        if(count==0)text(g,structure()?"暂无结构记录":"暂无扫描的宝箱",LX+8,LY+10,AeUi.MUTED);
    }
    private void renderPreview(GuiGraphics g){
        AeUi.wellFrame(g,PX,PY,PW,PH);g.flush();
        var clip=IconClipBounds.transform(g.pose().last().pose(),PX+2,PY+2,PW-4,PH-4);g.enableScissor(clip.left(),clip.top(),clip.right(),clip.bottom());
        if(structure()&&preview!=null)SchematicGuiPreview.render(g,preview,PX+8,PY+18,PW-16,PH-40);
        else if(!structure()){
            var scan=scans.stream().filter(s->s.key().equals(selected)).findFirst().orElse(null);
            if(scan!=null){g.pose().pushPose();g.pose().translate(PX+PW/2-24,PY+PH/2-24,0);g.pose().scale(3,3,1);g.renderItem(scan.icon(),0,0);g.pose().popPose();}
        }
        g.flush();g.disableScissor();g.pose().pushPose();g.pose().translate(0,0,700);
        if(structure()&&preview!=null){text(g,fit(ProjectionStructureService.displayName(inference.getCompound("program").getString("name")),PW-16),PX+8,PY+6,AeUi.TEXT);
            text(g,previewTag.getInt("source_w")+" × "+previewTag.getInt("source_h")+" × "+previewTag.getInt("source_d"),PX+8,PY+PH-14,AeUi.MUTED);}
        else if(structure())text(g,"选择结构以预览",PX+8,PY+8,AeUi.MUTED);
        g.pose().popPose();
    }
    private List<Row> info(){
        if(structure())return tab==0?blockRows:tab==1?chestRows:materialRows;
        var scan=scans.stream().filter(s->s.key().equals(selected)).findFirst().orElse(null);
        if(scan==null)return List.of();
        if(tab==1)return List.of(new Row(scan.icon(),scan.name(),scan.lootTable(),1));
        return scan.loot().stream().map(d->new Row(d.stack(),d.stack().getHoverName().getString(),scan.lootTable(),d.stack().getCount())).toList();
    }
    private void renderStatistics(GuiGraphics g,int mx,int my){
        AeUi.wellFrame(g,PX,244,PW,70);var rows=info();infoScroll=Math.clamp(infoScroll,0,Math.max(0,rows.size()-3));
        for(int row=0;row<3&&row+infoScroll<rows.size();row++){
            var item=rows.get(row+infoScroll);int top=247+row*21;boolean over=hit(mx,my,PX+2,top,PW-4,21);
            if(over){g.fill(PX+2,top,PX+PW-2,top+21,AeUi.SUNK);hoveredInfo=item;}
            g.renderItem(item.icon,PX+4,top+2);text(g,fit(item.label,tab==1?100:260),PX+24,top+5,AeUi.TEXT);
            if(tab==1)text(g,fit(item.detail,154),PX+126,top+5,AeUi.MUTED);
            String number=tab==1?(item.count==0?"不抽取":"每轮 1 次"):"× "+item.count;
            text(g,number,PX+PW-12-font.width(number),top+5,AeUi.TEXT);
        }
        AeUi.wellScrollbar(g,PX,244,PW,70,3,infoScroll,rows.size());
        if(rows.isEmpty())text(g,tab==1?"没有已记录的宝箱信息":"暂无统计",PX+8,253,AeUi.MUTED);
    }
    @Override public boolean mouseClicked(double sx,double sy,int button){
        double mx=x(sx),my=y(sy);
        if(button==0 && (rail.press(mx,my,LX+LW-3,LY+1,LH-2,7,structure()?names().size():tables().size(),scroll,n->scroll=n)
                || rail.press(mx,my,PX+PW-3,245,68,3,info().size(),infoScroll,n->infoScroll=n))) return true;
        if(button==0&&hit(mx,my,LX+2,LY+3,LW-6,140)){
            search.setFocused(false);setFocused(null);
            int index=scroll+((int)my-LY-3)/20;String key=null;
            if(structure()){var rows=names();if(index<rows.size())key="structure:"+rows.get(index);}else{var rows=tables();if(index<rows.size())key=rows.get(index).key();}
            if(key!=null){UpgradeClickSound.play();PacketDistributor.sendToServer(new LootFabricatorPayloads.Select(menu.blockPos().asLong(),key));}return true;
        }
        if(button==0&&structure()&&hit(mx,my,PX,PY,PW,PH)){search.setFocused(false);setFocused(null);dragging=true;return true;}
        return withLocal(()->super.mouseClicked(mx,my,button));
    }
    @Override public boolean mouseDragged(double sx,double sy,int button,double dx,double dy){if(button==0&&rail.move(y(sy)))return true;if(dragging&&button==0){SchematicGuiPreview.rotate((float)(dx/scale*.6),0);return true;}return withLocal(()->super.mouseDragged(x(sx),y(sy),button,dx/scale,dy/scale));}
    @Override public boolean mouseReleased(double sx,double sy,int button){if(button==0&&rail.cancel())return true;dragging=false;return withLocal(()->super.mouseReleased(x(sx),y(sy),button));}
    @Override public void mouseMoved(double sx,double sy){super.mouseMoved(x(sx),y(sy));}
    @Override public boolean mouseScrolled(double sx,double sy,double dx,double dy){double mx=x(sx),my=y(sy);
        if(hit(mx,my,LX,LY,LW,LH)){scroll=Math.max(0,scroll-(int)Math.signum(dy));return true;}
        if(hit(mx,my,PX,244,PW,70)){infoScroll=Math.max(0,infoScroll-(int)Math.signum(dy));return true;}
        if(structure()&&hit(mx,my,PX,PY,PW,PH)){SchematicGuiPreview.zoomBy((float)dy);return true;}
        return withLocal(()->super.mouseScrolled(mx,my,dx,dy));
    }
    @Override public void removed(){SchematicGuiPreview.release();super.removed();}
    @Override public boolean keyPressed(int key,int scan,int modifiers){
        if(search!=null&&search.isFocused()){
            if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE){search.setFocused(false);setFocused(null);return true;}
            search.keyPressed(key,scan,modifiers);return true;
        }
        return super.keyPressed(key,scan,modifiers);
    }
    @Override public int getGuiLeft(){return (int)originX;}
    @Override public int getGuiTop(){return (int)originY;}
    @Override public int getXSize(){return (int)(W*scale);}
    @Override public int getYSize(){return (int)(H*scale);}
    @Override public InferencePanelLayout.Rect panelBounds(){return new InferencePanelLayout.Rect(getGuiLeft(),getGuiTop(),getXSize(),getYSize());}
    @Override public double contentScale(){return scale;}
    @Override public InferencePanelLayout.Rect slotBounds(Slot slot){return new InferencePanelLayout.Rect((int)(originX+slot.x*scale),(int)(originY+slot.y*scale),(int)Math.ceil(16*scale),(int)Math.ceil(16*scale));}
    private double x(double screen){return (screen-originX)/scale;}
    private double y(double screen){return (screen-originY)/scale;}
    private static boolean hit(double mx,double my,int x,int y,int w,int h){return mx>=x&&my>=y&&mx<x+w&&my<y+h;}
    private String fit(String text,int width){return font.plainSubstrByWidth(text,width);}
    private static void text(GuiGraphics g,String text,int x,int y,int color){JoinedUpgradeSidecar.drawText(g,text,x,y,color);}
    private static String compact(long value){return value>=1_000_000?String.format(Locale.ROOT,"%.1fM",value/1_000_000d):value>=1000?String.format(Locale.ROOT,"%.1fk",value/1000d):Long.toString(value);}
    private static void bar(GuiGraphics g,int x,int y,int w,float value){AeUpgradeStyle.inset(g,x,y,w,7,false);g.fill(x+1,y+1,x+1+(int)((w-2)*Math.clamp(value,0,1)),y+6,AeUi.ACCENT);}
}
