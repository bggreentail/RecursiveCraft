package dev.recursivecraft.client;

import appeng.items.tools.GuideItem;
import dev.recursivecraft.content.*;
import dev.recursivecraft.integration.spawner.MythicSpawnerCompat.StatKey;
import dev.recursivecraft.network.EntityScanPayloads;
import dev.recursivecraft.network.EntityScanPayloads.ScanView;
import guideme.GuidesCommon;
import guideme.PageAnchor;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Compact current AE container. Every physical item uses native Menu/Slot gestures. */
public final class MythicSpawnerScreen extends FittedMachineScreen<MythicSpawnerMenu> {
    private static final List<StatKey> ATTRIBUTES=List.of(StatKey.MIN_DELAY,StatKey.MAX_DELAY,
            StatKey.SPAWN_COUNT,StatKey.MAX_NEARBY,StatKey.PLAYER_RANGE,StatKey.SPAWN_RANGE,
            StatKey.INITIAL_HEALTH,StatKey.ECHOING,StatKey.IGNORE_PLAYERS,StatKey.IGNORE_CONDITIONS,
            StatKey.REDSTONE_CONTROL,StatKey.IGNORE_LIGHT,StatKey.NO_AI,StatKey.SILENT,StatKey.YOUTHFUL,StatKey.BURNING);
    private SpawnerLayout layout;
    private int leftScroll,outputScroll;
    private String query="",fabricatorTargetKey="";
    private List<ScanView> scans=List.of();
    private List<String> selectedScans=List.of();
    private EditBox search;
    private final List<EditBox> values=new ArrayList<>();
    private final List<StatKey> boxKeys=new ArrayList<>();
    private Button confirm,discard,store,recoverLegacy,craftMissing,outputPrevious,outputNext;
    private StatKey draggingKey;
    private int draggingValue;

    public MythicSpawnerScreen(MythicSpawnerMenu menu,Inventory inventory,Component title) { super(menu,inventory,title); }
    private boolean dirty() { return menu.data(MythicSpawnerBlockEntity.DIRTY_DATA_INDEX)!=0; }
    private int previewItems() { int count=0;for(int i=0;i<MythicSpawnerBlockEntity.MATERIAL_PREVIEW_SLOTS;i++)if(menu.materialAmount(i)>0)count=Math.max(count,i%6+1);return count; }
    private int rows() { return ATTRIBUTES.size(); }
    private int maxLeft() { return Math.max(0,layout.leftContentHeight(menu.cardStart(),menu.fabricationUnlocked())-layout.leftBody().height()); }
    @Override protected void init() {
        layout=SpawnerLayout.fit(width,height,menu.fabricationUnlocked()).withEntityRows(filtered().size()).withDraft(dirty(),previewItems());imageWidth=layout.width();imageHeight=layout.height();
        super.init();inventoryLabelY=titleLabelY=-1000;
        var b=layout.search();values.clear();boxKeys.clear();
        search=ProjectionUi.edit(leftPos+b.x()+4,topPos+b.y()+4,b.width()-8,9,Component.literal("搜索实体"));
        search.setHint(Component.literal("搜索实体"));search.setValue(query);
        search.setResponder(value->{query=value;leftScroll=0;updateControls();});addRenderableWidget(search);
        for(int row=0;row<rows();row++) {
            var rect=layout.value(row);EditBox box=ProjectionUi.edit(leftPos+rect.x()+4,topPos+rect.y()+4,rect.width()-8,rect.height()-8,Component.literal("属性数值"));
            box.setMaxLength(10);box.setFilter(text->text.matches("-?[0-9]*"));values.add(addRenderableWidget(box));boxKeys.add(ATTRIBUTES.get(row));
        }
        var footer=layout.footer();
        confirm=addRenderableWidget(ProjectionUi.create(leftPos+footer.x(),topPos+footer.y(),layout.confirmWidth(),18,Component.literal("确认"),b1->{commitFields();commitSlider();send(MythicSpawnerMenu.CONFIRM_DRAFT);}));
        discard=addRenderableWidget(ProjectionUi.create(leftPos+footer.x()+layout.confirmWidth()+4,topPos+footer.y(),layout.confirmWidth(),18,Component.literal("撤销"),b1->send(MythicSpawnerMenu.RESET_DRAFT)));
        var storeRect=layout.factoryStore(menu.cardStart());
        var recovery=layout.legacyRecovery();
        recoverLegacy=addRenderableWidget(ProjectionUi.create(leftPos+recovery.x(),topPos+recovery.y(),recovery.width(),18,Component.literal("旧蛋"),b1->send(MythicSpawnerMenu.RECOVER_LEGACY_EGGS)));
        store=addRenderableWidget(ProjectionUi.create(leftPos+storeRect.x(),topPos+storeRect.y(),44,18,Component.literal("回传"),b1->send(MythicSpawnerMenu.FABRICATOR_STORE_OUTPUT)));
        var help=layout.help();Button guide=new Button(leftPos+help.x(),topPos+help.y(),24,24,Component.literal("刷怪笼指南"),b1->{
            commitFields();commitSlider();if(minecraft!=null&&minecraft.player!=null)GuidesCommon.openGuide(minecraft.player,GuideItem.GUIDE_ID,PageAnchor.page(ResourceLocation.parse("recursivecraft:me_spawner.md")));
        },supplier->supplier.get()) {
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial) {AeUi.button(g,getX(),getY(),24,24,isHovered());AeUi.icon(g,getX()+4,getY()+2,176,0);}
        };guide.setTooltip(Tooltip.create(Component.literal("刷怪笼指南")));addRenderableWidget(guide);
        var craft=layout.missingCraft();
        craftMissing=addRenderableWidget(ProjectionUi.create(leftPos+craft.x(),topPos+craft.y(),craft.width(),craft.height(),Component.literal(craft.width()<68?"合成":"创建统一合成"),button->{
            commitFields();commitSlider();RecursiveCraftClient.expectModTerminalOpen();
            send(MythicSpawnerMenu.CRAFT_MISSING_MATERIALS);
        }));
        craftMissing.setTooltip(Tooltip.create(Component.literal("创建统一合成：补齐当前缺料")));
        var previous=layout.outputPrevious();var next=layout.outputNext();
        outputPrevious=addRenderableWidget(ProjectionUi.create(leftPos+previous.x(),topPos+previous.y(),16,18,Component.literal("<"),button->{outputScroll=Math.max(0,outputScroll-1);updateControls();}));
        outputNext=addRenderableWidget(ProjectionUi.create(leftPos+next.x(),topPos+next.y(),16,18,Component.literal(">"),button->{outputScroll++;updateControls();}));
        updateControls();PacketDistributor.sendToServer(new EntityScanPayloads.RequestState(menu.blockPosition().asLong(),false));
    }
    @Override protected void containerTick() {
        super.containerTick();updateControls();
    }
    private void updateControls() {
        if(layout==null||search==null)return;
        layout=SpawnerLayout.fit(width,height,menu.fabricationUnlocked()).withEntityRows(filtered().size()).withDraft(dirty(),previewItems());
        if (imageHeight != layout.height()) {
            int oldLeft=leftPos, oldTop=topPos;
            imageHeight=layout.height();
            refit();
            for (var child:children()) if (child instanceof net.minecraft.client.gui.components.AbstractWidget widget)
                widget.setPosition(widget.getX()+leftPos-oldLeft,widget.getY()+topPos-oldTop);
        }
        leftScroll=Math.clamp(leftScroll,0,maxLeft());
        var b=layout.leftBody();var searchRect=layout.search();
        search.setPosition(leftPos+searchRect.x()+4,topPos+searchRect.y()+4);search.setWidth(searchRect.width()-8);search.visible=true;
        if(!search.visible)search.setFocused(false);
        for(int row=0;row<values.size();row++) {
            EditBox box=values.get(row);StatKey key=boxKeys.get(row);var rect=rightRect(layout.value(row));
            boolean visible=!key.booleanValue()&&SpawnerLayout.contains(layout.rightBody(dirty()),rightRect(layout.attributeRow(row)));
            if(!visible&&box.isFocused())commitBox(row);
            box.setPosition(leftPos+rect.x()+4,topPos+rect.y()+4);box.visible=visible;
            if(!box.isFocused())box.setValue(Integer.toString(rendered(key)));
        }
        confirm.visible=discard.visible=dirty();confirm.active=!missingMaterials();
        var footer=layout.footer();confirm.setPosition(leftPos+footer.x(),topPos+footer.y());
        discard.setPosition(leftPos+footer.x()+layout.confirmWidth()+4,topPos+footer.y());
        var craft=rightRect(layout.missingCraft());
        craftMissing.setPosition(leftPos+craft.x(),topPos+craft.y());
        craftMissing.visible=dirty();
        craftMissing.active=missingMaterials()&&menu.data(18)!=0;
        var r=layout.factoryStore(menu.cardStart());store.setPosition(leftPos+r.x(),topPos+r.y());
        store.visible=menu.fabricationUnlocked();store.active=menu.data(18)!=0&&menu.data(MythicSpawnerBlockEntity.FABRICATOR_OUTPUT_DATA_INDEX)>0;
        r=layout.legacyRecovery();recoverLegacy.setPosition(leftPos+r.x(),topPos+r.y());
        recoverLegacy.visible=menu.legacyEggCount()>0;
        recoverLegacy.setTooltip(Tooltip.create(Component.literal("回收遗留刷怪蛋（"+menu.legacyEggCount()+"）")));
        int pages=(menu.dropOutputStacks()+layout.outputPageSize()-1)/layout.outputPageSize();
        outputScroll=Math.clamp(outputScroll,0,Math.max(0,pages-1));
        var prev=layout.outputPrevious();var next=layout.outputNext();
        outputPrevious.setPosition(leftPos+prev.x(),topPos+prev.y());
        outputNext.setPosition(leftPos+next.x(),topPos+next.y());
        outputPrevious.active=outputScroll>0;outputNext.active=outputScroll+1<pages;
        menu.layoutSlots(layout,dirty(),leftScroll,0,outputScroll);
    }
    private SpawnerLayout.Rect leftRect(SpawnerLayout.Rect rect) { return SpawnerLayout.shift(rect,-leftScroll); }
    private SpawnerLayout.Rect rightRect(SpawnerLayout.Rect rect) { return rect; }
    public void updateEntityState(EntityScanPayloads.State state) {
        scans=state.scans();selectedScans=state.selected();fabricatorTargetKey=state.fabricatorTarget();
        updateControls();
    }
    private void send(int id) { if(minecraft!=null&&minecraft.gameMode!=null)minecraft.gameMode.handleInventoryButtonClick(menu.containerId,id); }
    private void setStat(StatKey key,int value) { PacketDistributor.sendToServer(new EntityScanPayloads.SetSpawnerStat(menu.blockPosition().asLong(),key.ordinal(),value)); }
    private void commitBox(int row) {
        EditBox box=values.get(row);StatKey key=boxKeys.get(row);if(!box.isFocused()||key==null)return;
        try {setStat(key,Math.clamp(Integer.parseInt(box.getValue()),menu.sliderMinimum(key),menu.sliderMaximum(key)));}
        catch(NumberFormatException ignored) {box.setValue(Integer.toString(menu.stat(key)));}
        box.setFocused(false);
    }
    private void commitFields() { for(int row=0;row<values.size();row++)commitBox(row); }
    private void commitSlider() { if(draggingKey!=null){setStat(draggingKey,draggingValue);draggingKey=null;} }
    @Override public void removed() { commitFields();commitSlider();super.removed(); }
    @Override public void resize(net.minecraft.client.Minecraft mc,int w,int h) { commitFields();commitSlider();super.resize(mc,w,h); }
    @Override public boolean keyPressed(int key,int scan,int modifiers) {
        for(int i=0;i<values.size();i++)if(values.get(i).isFocused()) {
            if(key==GLFW.GLFW_KEY_ENTER||key==GLFW.GLFW_KEY_KP_ENTER||key==GLFW.GLFW_KEY_ESCAPE){commitBox(i);return true;}
            return values.get(i).keyPressed(key,scan,modifiers);
        }
        if(search.isFocused()&&search.visible) {
            if(key==GLFW.GLFW_KEY_ESCAPE){search.setFocused(false);setFocused(null);return true;}
            return search.keyPressed(key,scan,modifiers);
        }
        return super.keyPressed(key,scan,modifiers);
    }
    @Override public boolean charTyped(char character,int modifiers) {
        for(EditBox box:values)if(box.isFocused())return box.charTyped(character,modifiers);
        if(search.isFocused()&&search.visible)return search.charTyped(character,modifiers);
        return super.charTyped(character,modifiers);
    }
    @Override protected void renderContent(GuiGraphics g,int mx,int my,float partial) {
        super.renderContent(g,mx,my,partial);
        if(dirty())drawMaterialAmounts(g);
    }
    @Override protected void renderOverlay(GuiGraphics g,int sx,int sy,float partial) {
        GuiLayering.beginTooltip(g);
        renderTooltip(g,sx,sy);
        extraTooltip(g,(int)local(sx),(int)local(sy),sx,sy);
        GuiLayering.endTooltip(g);
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) { renderBg(g,partial,mx,my); }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my) { }
    @Override protected boolean ordinarySlot(net.minecraft.world.inventory.Slot slot) {
        return slot.index < menu.previewStart() || (slot.index >= menu.playerStart() && slot.index < menu.dropOutputStart());
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        MythicSpawnerUi.frame(g,font,layout,leftPos,topPos,menu.data(0)!=0,menu.data(18)!=0,runHit(mx,my));
        if(!layout.inlineRails())g.renderItem(Items.SPAWNER.getDefaultInstance(),leftPos+layout.mainX()+8,topPos+8);
        var first=layout.player(0);
        MachineSlots.player(g,leftPos+first.x(),topPos+first.y(),topPos+layout.player(27).y());
        var card=layout.card(0);
        MachineSlots.upgrades(g,leftPos+card.x(),topPos+card.y(),layout.inlineRails()?5:1,layout.inlineRails()?1:5,!layout.inlineRails());
        for(int i=0;i<5;i++)MachineSlots.upgradeMark(g,menu.getSlot(menu.cardStart()+i),leftPos,topPos);
        for(int i=menu.previewStart();i<menu.playerStart();i++){
            var slot=menu.getSlot(i);
            if(slot.isActive())AeUi.slotFrame(g,leftPos+slot.x-1,topPos+slot.y-1,AeUi.PANEL);
        }
        if(menu.fabricationUnlocked()){
            var egg=layout.factoryEgg(menu.cardStart());
            var output=layout.factoryOutput(menu.cardStart(),0);
            MachineSlots.single(g,leftPos+egg.x(),topPos+egg.y());
            MachineSlots.grid(g,leftPos+output.x(),topPos+output.y(),menu.dropOutputStart()-menu.factoryOutputStart(),1);
        }
        var left=layout.leftBody();clipBody(g,left);
        g.pose().pushPose();g.pose().translate(0,-leftScroll,0);drawEntities(g,mx,my+leftScroll);
        g.pose().popPose();g.disableScissor();
        if(menu.fabricationUnlocked())drawFactory(g,mx,my);
        var right=layout.rightBody(dirty());clipBody(g,right);
        g.pose().pushPose();drawAttributes(g,mx,my);
        MythicSpawnerUi.output(g,font,layout,leftPos,topPos,menu.data(MythicSpawnerBlockEntity.AUTO_RETURN_DATA_INDEX)!=0,
                hit(mx,my,rightRect(layout.outputToggleHit())),menu.dropOutputStacks(),outputScroll,menu.data(MythicSpawnerBlockEntity.BUFFERED_XP_DATA_INDEX));
        if(dirty())drawMaterials(g);g.pose().popPose();g.disableScissor();
        for(int i=menu.dropOutputStart();i<menu.slots.size();i++) {
            var slot=menu.getSlot(i);if(slot.isActive())AeUi.slotFrame(g,leftPos+slot.x-1,topPos+slot.y-1,AeUi.PANEL);
        }
        var ls=layout.leftScroll();scrollbar(g,ls.x(),ls.y(),ls.height(),layout.leftContentHeight(menu.cardStart(),menu.fabricationUnlocked()),ls.height(),leftScroll);
        MythicSpawnerUi.energy(g,font,layout,leftPos,topPos,menu.data(MythicSpawnerBlockEntity.FE_STORED_DATA_INDEX),menu.data(MythicSpawnerBlockEntity.FE_CAPACITY_DATA_INDEX),menu.data(MythicSpawnerBlockEntity.AE_STORED_DATA_INDEX),menu.data(MythicSpawnerBlockEntity.AE_CAPACITY_DATA_INDEX),compact(menu.data(MythicSpawnerBlockEntity.FE_STORED_DATA_INDEX)),compact(menu.data(MythicSpawnerBlockEntity.AE_STORED_DATA_INDEX)));
        var status=spawnerStatus();
        int color=menu.data(0)==0?AeUi.MUTED:status==MythicSpawnerBlockEntity.SpawnerStatus.RUNNING?AeUi.GREEN:0xFFD18B24;
        float progress=menu.data(17)>0?1:1-Math.clamp(menu.data(2)/(float)Math.max(1,menu.data(MythicSpawnerBlockEntity.CYCLE_DELAY_DATA_INDEX)),0,1);
        String cycle=menu.data(17)>0?" · 待 "+menu.data(17):" · "+String.format(Locale.ROOT,"%.1f秒",menu.data(2)/20f);
        MythicSpawnerUi.cycle(g,font,layout,leftPos,topPos,statusLabel()+cycle,progress,color);
    }
    private void drawEntities(GuiGraphics g,int mx,int my) {
        var list=layout.entities();List<ScanView> filtered=filtered();
        for(int row=0;row<filtered.size();row++) {
            ScanView scan=filtered.get(row);int ry=list.y()+row*22;
            MythicSpawnerUi.entity(g,font,layout,leftPos,topPos,row,scan.name(),scan.variant(),selectedScans.contains(scan.key()),
                    menu.fabricationUnlocked()&&scan.key().equals(fabricatorTargetKey),hit(mx,my,list.x(),ry,list.width(),22));
            g.renderItem(scan.icon(),leftPos+list.x()+18,topPos+ry+3);
        }
    }
    private void drawAttributes(GuiGraphics g,int mx,int my) {
        for(int row=0;row<rows();row++) {
            StatKey key=ATTRIBUTES.get(row);var rect=layout.attributeRow(row);String label=label(key);
            if(!SpawnerLayout.contains(layout.rightBody(dirty()),rightRect(rect)))continue;
            MythicSpawnerUi.attribute(g,font,layout,leftPos,topPos,row,label,key.booleanValue(),rendered(key)!=0,
                    ratio(key,rendered(key)),ratio(key,menu.actualStat(key)),rendered(key)!=menu.actualStat(key),
                    key.booleanValue()?hit(mx,my,layout.attributeToggleHit(row)):hit(mx,my,layout.slider(row))||draggingKey==key);
        }
    }
    private void drawFactory(GuiGraphics g,int mx,int my) {
        var b=layout.factory(menu.cardStart());ScanView target=target();
        String status=Component.translatable("status.recursivecraft.me_spawner.fabricator."+MythicSpawnerBlockEntity.FabricatorStatus.values()[Math.clamp(menu.data(MythicSpawnerBlockEntity.FABRICATOR_STATUS_DATA_INDEX),0,5)].name().toLowerCase(Locale.ROOT)).getString();
        MythicSpawnerUi.factory(g,font,layout,menu.cardStart(),leftPos,topPos,target==null?"":target.name(),status,
                menu.data(MythicSpawnerBlockEntity.FABRICATOR_PROGRESS_DATA_INDEX)/(float)Math.max(1,MythicSpawnerBlockEntity.fabricatorTicksPerEgg()),
                menu.data(MythicSpawnerBlockEntity.FABRICATOR_ENABLED_DATA_INDEX)!=0,menu.data(MythicSpawnerBlockEntity.FABRICATOR_REFILL_DATA_INDEX)!=0,
                layout.factoryToggleHit(menu.cardStart(),false,font.width("制造")).contains(mx-leftPos,my-topPos),layout.factoryToggleHit(menu.cardStart(),true,font.width("补蛋")).contains(mx-leftPos,my-topPos));
    }
    private void drawMaterials(GuiGraphics g) {
        var b=layout.body();String[] labels={"扣料","退回","缺少"};int[] colors={0xFFD18B24,AeUi.GREEN,AeUi.RED};
        for(int row=0;row<3;row++){var group=layout.materialGroup(row);text(g,layout.inlineRails()?labels[row].substring(0,1):labels[row],group.x(),group.y()+(layout.inlineRails()?4:0),colors[row]);}
    }
    private void drawMaterialAmounts(GuiGraphics g) {
        for(int i=0;i<MythicSpawnerBlockEntity.MATERIAL_PREVIEW_SLOTS;i++)if(menu.materialAmount(i)>0&&menu.getSlot(menu.previewStart()+i).isActive()) {
            var rect=rightRect(layout.material(i));g.pose().pushPose();g.pose().translate(0,0,300);
            g.drawString(font,compact(menu.materialAmount(i)),leftPos+rect.x()+17-font.width(compact(menu.materialAmount(i))),topPos+rect.y()+9,AeUi.TEXT,true);g.pose().popPose();
        }
    }
    private void clipBody(GuiGraphics g, SpawnerLayout.Rect r) {
        int x = leftPos + r.x(), y = topPos + r.y();
        // Editor capture owns its root transform; normal GuiGraphics does not scale scissors.
        if (MachineLayoutEditor.editing(this)) {
            g.enableScissor(x, y, x+r.width()-4, y+r.height());
        } else {
            var clip = IconClipBounds.transform(g.pose().last().pose(),x,y,r.width()-4,r.height());
            g.enableScissor(clip.left(),clip.top(),clip.right(),clip.bottom());
        }
    }
    private void scrollbar(GuiGraphics g,int x,int y,int h,int count,int visible,int offset) {
        if(count<=visible)return;
        AeUi.wellScrollbar(g,leftPos+x,topPos+y,4,h,visible,offset,count);
    }
    private boolean runHit(double mx,double my) {
        var p=layout.rightPanel();int x=p.x()+p.width()-72;return toggleHit("启用",x,12,mx,my);
    }
    private boolean toggleHit(String label,int x,int y,double mx,double my) {return hit(mx,my,MythicSpawnerUi.toggleHit(font,label,x,y));}
    private boolean hit(double mx,double my,SpawnerLayout.Rect rect) {return rect.contains(mx-leftPos,my-topPos);}
    private boolean hit(double mx,double my,int x,int y,int w,int h) {return hit(mx,my,new SpawnerLayout.Rect(x,y,w,h));}
    @Override protected boolean clickContent(double mx,double my,int button) {
        if(button==0 && SpawnerLayout.contains(layout.rightBody(dirty()),rightRect(layout.outputToggleHit())) && hit(mx,my,rightRect(layout.outputToggleHit()))) {
            send(MythicSpawnerMenu.TOGGLE_AUTO_RETURN);UpgradeClickSound.play();return true;
        }
        for(int i=0;i<values.size();i++)if(values.get(i).isFocused()&&!values.get(i).isMouseOver(mx,my))commitBox(i);
        if(button==0&&runHit(mx,my)){send(MythicSpawnerMenu.TOGGLE_RUNNING);UpgradeClickSound.play();return true;}
        var rail = layout.leftScroll();
        if (button == 0 && grabTrack(mx,my,leftPos+rail.x()+1,topPos+rail.y()+1,rail.height()-2,
                rail.height(),maxLeft()+rail.height(),leftScroll,n -> {
                    leftScroll = Math.min(n,maxLeft());
                    updateControls();
                })) return true;
        if(hit(mx,my,layout.leftBody())&&hit(mx,my,leftRect(layout.entities()))) {
            int index=(int)((my-topPos+leftScroll-layout.entities().y())/22);List<ScanView> filtered=filtered();
            if(index>=0&&index<filtered.size()) {
                var scan=filtered.get(index);
                if(button==0){PacketDistributor.sendToServer(new EntityScanPayloads.ToggleSelection(menu.blockPosition().asLong(),scan.key()));UpgradeClickSound.play();return true;}
                if(button==2&&menu.fabricationUnlocked()){fabricatorTargetKey=scan.key().equals(fabricatorTargetKey)?"":scan.key();PacketDistributor.sendToServer(new EntityScanPayloads.SetFabricatorTarget(menu.blockPosition().asLong(),fabricatorTargetKey));return true;}
            }
        }
        if(hit(mx,my,layout.rightBody(dirty()))&&button==0)for(int row=0;row<rows();row++) {
            var key=ATTRIBUTES.get(row);var rect=rightRect(layout.attributeRow(row));
            if(!SpawnerLayout.contains(layout.rightBody(dirty()),rect))continue;
            if(key.booleanValue()&&SpawnerLayout.contains(layout.rightBody(dirty()),rightRect(layout.attributeToggleHit(row)))&&hit(mx,my,rightRect(layout.attributeToggleHit(row)))){send(MythicSpawnerMenu.TOGGLE_BASE+key.ordinal());UpgradeClickSound.play();return true;}
            if(!key.booleanValue()&&hit(mx,my,rightRect(layout.slider(row)))){draggingKey=key;draggingValue=valueAt(key,row,mx);return true;}
        }
        if(menu.fabricationUnlocked()&&button==0) {
            if(layout.factoryToggleHit(menu.cardStart(),false,font.width("制造")).contains(mx-leftPos,my-topPos)){send(MythicSpawnerMenu.FABRICATOR_TOGGLE);UpgradeClickSound.play();return true;}
            if(layout.factoryToggleHit(menu.cardStart(),true,font.width("补蛋")).contains(mx-leftPos,my-topPos)){send(MythicSpawnerMenu.FABRICATOR_REFILL);UpgradeClickSound.play();return true;}
        }
        return super.clickContent(mx,my,button);
    }
    @Override protected boolean dragContent(double mx,double my,int button,double dx,double dy) {
        if(button==0&&draggingKey!=null){draggingValue=valueAt(draggingKey,ATTRIBUTES.indexOf(draggingKey),mx);return true;}
        return super.dragContent(mx,my,button,dx,dy);
    }
    @Override protected boolean releaseContent(double mx,double my,int button) {
        if(button==0&&draggingKey!=null){commitSlider();return true;}
        return super.releaseContent(mx,my,button);
    }
    @Override protected boolean scrollContent(double mx,double my,double sx,double sy) {
        for(var slot:menu.slots)if(slot.isActive()&&hit(mx,my,slot.x,slot.y,16,16))return super.scrollContent(mx,my,sx,sy);
        if(hit(mx,my,layout.leftBody())){if(search.isFocused())search.setFocused(false);leftScroll=Math.clamp(leftScroll-(int)Math.signum(sy)*22,0,maxLeft());updateControls();return true;}
        return super.scrollContent(mx,my,sx,sy);
    }
    private int rendered(StatKey key) {return draggingKey==key?draggingValue:menu.stat(key);}
    private float ratio(StatKey key,int value) {
        int min=menu.sliderMinimum(key),max=Math.max(min+1,menu.sliderMaximum(key));
        if(key==StatKey.MIN_DELAY||key==StatKey.MAX_DELAY) {
            double lo=Math.max(1,min),hi=Math.max(lo+1,max);return (float)Math.clamp(Math.log(Math.max(lo,value)/lo)/Math.log(hi/lo),0,1);
        }
        return Math.clamp((value-min)/(float)(max-min),0,1);
    }
    private int valueAt(StatKey key,int row,double mx) {
        var slider=layout.slider(row);double fraction=AeScaleSlider.ratio(mx-leftPos,slider.x(),slider.width());
        int min=menu.sliderMinimum(key),max=Math.max(min,menu.sliderMaximum(key));
        if(fraction==0)return min;if(fraction==1)return max;
        if(key==StatKey.MIN_DELAY||key==StatKey.MAX_DELAY) {double lo=Math.max(1,min);return Math.clamp((int)Math.round(lo*Math.pow(Math.max(lo+1,max)/lo,fraction)),min,max);}
        return Math.clamp(min+(int)Math.round((max-min)*fraction),min,max);
    }
    private List<ScanView> filtered() {return query.isBlank()?scans:scans.stream().filter(scan->PinyinSearch.matches(scan.name()+" "+scan.variant(),scan.type()+" "+scan.lootTable(),query.trim())).toList();}
    private ScanView target() {
        String key=fabricatorTargetKey;if(key.isEmpty()&&!selectedScans.isEmpty())key=selectedScans.get(Math.floorMod(menu.data(MythicSpawnerBlockEntity.FABRICATOR_TARGET_DATA_INDEX),selectedScans.size()));
        for(var scan:scans)if(scan.key().equals(key))return scan;return null;
    }
    private String label(StatKey key) {return Component.translatable("gui.recursivecraft.me_spawner.stat."+key.path()).getString();}
    private void text(GuiGraphics g,String label,int x,int y,int color) {g.drawString(font,label,leftPos+x,topPos+y,color,false);}
    private static String compact(int amount) {return amount>=1000000?String.format(Locale.ROOT,"%.1fM",amount/1000000f):amount>=1000?String.format(Locale.ROOT,"%.1fK",amount/1000f):Integer.toString(amount);}
    private boolean missingMaterials() {for(int i=12;i<18;i++)if(menu.materialAmount(i)>0)return true;return false;}
    private MythicSpawnerBlockEntity.SpawnerStatus spawnerStatus() { return MythicSpawnerBlockEntity.SpawnerStatus.values()[Math.clamp(menu.data(1),0,MythicSpawnerBlockEntity.SpawnerStatus.values().length-1)]; }
    private String statusLabel() {
        if(menu.data(0)==0)return "已停止";
        return switch(spawnerStatus()) {
            case RUNNING -> menu.simulationMode()?"模拟中":"刷怪中";
            case WAITING_PLAYER -> "等待玩家";case WAITING_REDSTONE -> "等待红石";
            case PAUSED_POWER -> "电力不足";case NETWORK_FULL -> "回传阻塞";
            case OUTPUT_FULL -> "输出已满";case EXPERIENCE_FULL -> "经验待回传";
            case NO_EGGS -> "未选实体";case NEARBY_CAP -> "附近达上限";
            case NETWORK_OFFLINE,UNBOUND -> "网络离线";case MATERIAL_MISSING -> "缺少材料";
            case DRAFT_PENDING -> "属性待确认";case WAITING_CONDITIONS -> "等待生成条件";
            case PERMISSION_DENIED -> "无网络权限";case TRAVERSAL_UNSUPPORTED -> "遍历不支持";
            default -> "准备中";
        };
    }
    @Override protected void renderTooltip(GuiGraphics g,int mx,int my) {
        for(var kind:SpawnerCardPolicy.Kind.values())if(hit(local(mx),local(my),layout.card(kind.ordinal())))return;
        super.renderTooltip(g,mx,my);
    }
    private void extraTooltip(GuiGraphics g,int mx,int my,int sx,int sy) {
        if(menu.fabricationUnlocked()&&hit(mx,my,layout.factory(menu.cardStart()))) {
            var selected=target();
            g.renderComponentTooltip(font,List.of(Component.literal("制造目标："+(selected==null?"未指定":selected.name())),
                    Component.translatable("status.recursivecraft.me_spawner.fabricator."+MythicSpawnerBlockEntity.FabricatorStatus.values()[Math.clamp(menu.data(MythicSpawnerBlockEntity.FABRICATOR_STATUS_DATA_INDEX),0,5)].name().toLowerCase(Locale.ROOT)),
                    Component.literal("制造进度 "+menu.data(MythicSpawnerBlockEntity.FABRICATOR_PROGRESS_DATA_INDEX)+" / "+MythicSpawnerBlockEntity.fabricatorTicksPerEgg()+" 刻")),sx,sy);return;
        }
        if(hit(mx,my,layout.outputHeader())) {
            g.renderComponentTooltip(font,List.of(Component.literal("自动回传："+(menu.data(MythicSpawnerBlockEntity.AUTO_RETURN_DATA_INDEX)!=0?"开启":"关闭")),
                    Component.literal("产物 "+menu.dropOutputStacks()+" 组 · 经验 "+menu.data(MythicSpawnerBlockEntity.BUFFERED_XP_DATA_INDEX)),
                    Component.literal("第 "+(outputScroll+1)+" / "+Math.max(1,(menu.dropOutputStacks()+layout.outputPageSize()-1)/layout.outputPageSize())+" 页")),sx,sy);return;
        }
        if(dirty())for(int group=0;group<3;group++)if(hit(mx,my,layout.materialGroup(group))) {
            var lines=new ArrayList<Component>();lines.add(Component.literal(new String[]{"扣料","退回","缺少"}[group]));
            for(int cell=0;cell<6;cell++) {
                int index=group*6+cell;long amount=menu.materialAmount(index);
                var stack=menu.getSlot(menu.previewStart()+index).getItem();
                if(amount>0&&!stack.isEmpty())lines.add(stack.getHoverName().copy().append(" × "+amount));
            }
            g.renderComponentTooltip(font,lines,sx,sy);return;
        }
        if(hit(mx,my,layout.cycleStatus())||hit(mx,my,layout.cycleProgress())) {
            g.renderComponentTooltip(font,List.of(
                    Component.translatable("status.recursivecraft.me_spawner."+spawnerStatus().name().toLowerCase(Locale.ROOT),menu.data(9)),
                    Component.literal("周期剩余 "+menu.data(2)+" 刻 · 待结算 "+menu.data(17)),
                    Component.literal("累计生成 "+menu.data(10)+" · 失败 "+menu.data(MythicSpawnerBlockEntity.FAILED_DATA_INDEX)),
                    Component.literal("产物 "+menu.data(MythicSpawnerBlockEntity.BUFFERED_ITEMS_DATA_INDEX)+" · 经验 "+menu.data(MythicSpawnerBlockEntity.BUFFERED_XP_DATA_INDEX))),sx,sy);return;
        }
        if(hit(mx,my,layout.rightBody(dirty())))for(int row=0;row<rows();row++) {
            String full=label(ATTRIBUTES.get(row));var r=layout.attributeRow(row);
            int labelWidth=row>=8?r.width()-27:layout.compactAttributes()?r.width()-layout.value(row).width()-4:54;
            if(font.width(full)>labelWidth&&hit(mx,my,rightRect(r))) {
                g.renderComponentTooltip(font,List.of(Component.literal(full),Component.literal("当前 "+menu.stat(ATTRIBUTES.get(row)))),sx,sy);return;
            }
        }
        for(var kind:SpawnerCardPolicy.Kind.values())if(hit(mx,my,layout.card(kind.ordinal()))) {
            var lines=new ArrayList<Component>();var slot=menu.getSlot(menu.cardStart()+kind.ordinal());
            if(slot.hasItem())lines.addAll(getTooltipFromContainerItem(slot.getItem()));
            lines.add(Component.literal(kind.label+"升级 · 上限 "+kind.limit));
            if(kind==SpawnerCardPolicy.Kind.FORTUNE||kind==SpawnerCardPolicy.Kind.SPEED) {
                int factor=SpawnerCardPolicy.multiplier(menu.simulationMode(),menu.installedCards(kind));
                lines.add(Component.literal(menu.simulationMode()?"等级 "+menu.installedCards(kind)+" · 当前 ×"+factor:"需插入实体模拟卡后生效"));
            } else if(kind==SpawnerCardPolicy.Kind.TRAVERSAL)lines.add(Component.literal("模拟模式遍历战利品，保留实际掉落条件"));
            else if(kind==SpawnerCardPolicy.Kind.FABRICATION)lines.add(Component.literal("解锁制造面板；取出后缓存保留"));
            g.renderComponentTooltip(font,lines,sx,sy);return;
        }
        for(int i=0;i<2;i++)if(hit(mx,my,layout.energy(i))) {
            boolean fe=i==0;int stored=menu.data(fe?MythicSpawnerBlockEntity.FE_STORED_DATA_INDEX:MythicSpawnerBlockEntity.AE_STORED_DATA_INDEX);
            int capacity=menu.data(fe?MythicSpawnerBlockEntity.FE_CAPACITY_DATA_INDEX:MythicSpawnerBlockEntity.AE_CAPACITY_DATA_INDEX);
            int used=menu.data(fe?MythicSpawnerBlockEntity.LAST_FE_USED_DATA_INDEX:MythicSpawnerBlockEntity.LAST_AE_USED_DATA_INDEX);
            g.renderComponentTooltip(font,List.of(Component.literal((fe?"FE":"AE")+" "+stored+" / "+capacity),Component.literal("上次消耗 "+used),Component.literal("产物缓冲 "+menu.data(MythicSpawnerBlockEntity.BUFFERED_ITEMS_DATA_INDEX))),sx,sy);return;
        }
        if(runHit(mx,my)) {
            var status=MythicSpawnerBlockEntity.SpawnerStatus.values()[Math.clamp(menu.data(1),0,MythicSpawnerBlockEntity.SpawnerStatus.values().length-1)];
            g.renderComponentTooltip(font,List.of(Component.translatable("status.recursivecraft.me_spawner."+status.name().toLowerCase(Locale.ROOT),MythicSpawnerBlockEntity.eggSlots()),Component.literal(menu.simulationMode()?"模拟结算 · FE "+compact(menu.data(MythicSpawnerBlockEntity.FE_STORED_DATA_INDEX))+" · AE "+compact(menu.data(MythicSpawnerBlockEntity.AE_STORED_DATA_INDEX)):"实体刷怪")),sx,sy);
        }
        if(hit(mx,my,layout.leftBody())&&hit(mx,my,leftRect(layout.entities()))) {
            int index=(my-topPos+leftScroll-layout.entities().y())/22;var list=filtered();if(index<0||index>=list.size())return;
            var scan=list.get(index);
            var elements=new ArrayList<com.mojang.datafixers.util.Either<net.minecraft.network.chat.FormattedText,net.minecraft.world.inventory.tooltip.TooltipComponent>>();
            elements.add(com.mojang.datafixers.util.Either.left(Component.literal(scan.name())));
            elements.add(com.mojang.datafixers.util.Either.left(Component.literal(scan.lootTable())));
            elements.add(com.mojang.datafixers.util.Either.right(new SpawnerLootTooltip(scan.loot())));
            if(menu.fabricationUnlocked())elements.add(com.mojang.datafixers.util.Either.left(Component.literal("中键指定／取消制造目标")));
            g.renderComponentTooltipFromElements(font,elements,sx,sy,ItemStack.EMPTY);
        }
    }
}
