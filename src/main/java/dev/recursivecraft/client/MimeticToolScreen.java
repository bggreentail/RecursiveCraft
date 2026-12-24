package dev.recursivecraft.client;

import appeng.items.tools.GuideItem;
import guideme.GuidesCommon;
import guideme.PageAnchor;
import dev.recursivecraft.content.MimeticToolData;
import dev.recursivecraft.content.MimeticToolLayout;
import dev.recursivecraft.network.MimeticToolPayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import dev.recursivecraft.content.MimeticToolMenu;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.renderer.Rect2i;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Standalone tool configuration using the current AE control profile. */
public final class MimeticToolScreen extends AbstractContainerScreen<MimeticToolMenu> {
    private static final int W = MimeticToolLayout.WIDTH, GRID_X = MimeticToolLayout.TOOL_SLOT_X-2,
            GRID_Y = MimeticToolLayout.TOOL_SLOT_Y-2, COLS = 9;
    private static final int SILK_W = 210, SILK_H = 222, SILK_PAGE_SIZE = 24;
    private static final int SILK_FRAME_X = 32, SILK_FRAME_Y = 58, SILK_FRAME_W = 146, SILK_FRAME_H = 56;
    private static final int SILK_INVENTORY_X = 24, SILK_INVENTORY_Y = 143;
    private static final int ATTRIBUTE_W = 200, ATTRIBUTE_PAGE_SIZE = 6;
    private static final int ATTRIBUTE_Y = 30, ATTRIBUTE_PITCH = 20, ATTRIBUTE_LABEL_W = 150;
    private MimeticToolData data;
    private Button mining, combat;
    private static final int PRIORITY_Y = 62, PRIORITY_PITCH = 27, ROW_W = 158;
    private static final String[] MINING_NAMES = {"效率优先", "时运优先", "精准采集优先", "标记工具优先", "存放顺序优先"};
    private static final String[] COMBAT_NAMES = {"剑优先", "高攻击力优先", "标记工具优先"};
    private static final Item[] MINING_ICONS = {Items.GOLDEN_PICKAXE, Items.DIAMOND, Items.SHEARS,Items.NETHER_STAR,Items.STONE_PICKAXE};
    private static final Item[] COMBAT_ICONS = {Items.DIAMOND_SWORD, Items.NETHERITE_AXE,Items.NETHER_STAR};
    private static final String[] USE_NAMES = {"锄地优先", "草径优先", "斧类优先", "点火优先", "其他右键优先"};
    private static final Item[] USE_ICONS = {Items.IRON_HOE, Items.IRON_SHOVEL, Items.IRON_AXE,
            Items.FLINT_AND_STEEL, Items.SHEARS};
    private Button use;
    private appeng.client.gui.widgets.IconButton synthesisSettings;
    private int silkPage;
    private int attributePage;
    private List<Holder<Attribute>> attributeOptions = List.of();
    private int priorityPopup = -1, dragged = -1;
    private int[] priorityOrder, priorityInitial;
    private final float[] rowY = new float[USE_NAMES.length];
    private double dragY;
    private long frameTime;
    public MimeticToolScreen(MimeticToolMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title); data = menu.configuration(); refreshAttributeOptions();
    }
    @Override protected void renderBg(GuiGraphics g, float partial, int mx, int my) { }
    @Override protected void renderLabels(GuiGraphics g, int mx, int my) { }
    private void syncLayout() {
        imageWidth = panelW(); imageHeight = panelH(); leftPos = panelX(); topPos = panelY();
        menu.layout(priorityPopup, inventoryY());
        if (mining != null) {
            mining.setPosition(leftPos+51,topPos+priorityY());
            combat.setPosition(leftPos+93,topPos+priorityY());
            use.setPosition(leftPos+135,topPos+priorityY());
            mining.visible = combat.visible = use.visible = priorityPopup < 0;
        }
        if (synthesisSettings != null) {
            int row = 0;
            for (var upgrade : MimeticToolData.Upgrade.values()) {
                if (!data.has(upgrade) || upgrade.chainStage > 1) continue;
                if (upgrade == MimeticToolData.Upgrade.SYNTHESIS)
                    synthesisSettings.setPosition(leftPos+MimeticToolLayout.UPGRADE_SETTINGS_X,
                            topPos+MimeticToolLayout.UPGRADE_Y+row*MimeticToolLayout.UPGRADE_PITCH-2);
                row++;
            }
            synthesisSettings.setVisibility(priorityPopup < 0 && data.has(MimeticToolData.Upgrade.SYNTHESIS));
        }
    }
    @Override protected void renderSlot(GuiGraphics g, Slot slot) {
        AeUi.slotFrame(g, slot.x-1, slot.y-1, AeUi.PANEL);
        super.renderSlot(g, slot);
        if (slot.index < MimeticToolMenu.TOOL_SLOTS) {
            if (slot.index == data.selected) g.renderOutline(slot.x-1,slot.y-1,18,18,0xFF778B56);
            if (data.marked(slot.index)) g.drawString(font,"*",slot.x+11,slot.y-3,0xFF3568A0,false);
        }
    }
    private net.minecraft.world.item.component.CustomData lastConfiguration;
    @Override protected void containerTick() {
        var custom = menu.host().getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.EMPTY);
        if (!custom.equals(lastConfiguration)) { data = menu.configuration(); lastConfiguration = custom; }
        for (int i=0;i<MimeticToolMenu.TOOL_SLOTS;i++) data.tools.set(i,menu.slots.get(i).getItem());
        refreshAttributeOptions();
    }
    private int unlockedCount(){return data==null?0:data.displayedUpgrades().size();}
    private int autoY(){return MimeticToolLayout.controlsY(data.capacity());}
    private int priorityY(){return MimeticToolLayout.priorityY(data.capacity());}
    private int inventoryY(){return MimeticToolLayout.inventoryY(unlockedCount(),data.capacity());}
    private int mainH(){return MimeticToolLayout.height(unlockedCount(),data.capacity());}
    private int panelW(){return priorityPopup==3?SILK_W:priorityPopup==4?ATTRIBUTE_W:priorityPopup>=0?190:W;}
    private int panelH(){return priorityPopup==3?SILK_H:priorityPopup==4?attributePanelH():priorityPopup>=0?PRIORITY_Y+priorityOrder.length*PRIORITY_PITCH+18:mainH();}
    private List<Holder<Attribute>> availableAttributes(){return attributeOptions;}
    private void refreshAttributeOptions(){
        attributeOptions=dev.recursivecraft.runtime.MimeticToolRuntime.availableAttributes(data);
        attributePage=Math.clamp(attributePage,0,Math.max(0,(attributeOptions.size()-1)/ATTRIBUTE_PAGE_SIZE));
    }
    private int visibleAttributes(){return Math.min(ATTRIBUTE_PAGE_SIZE,Math.max(0,availableAttributes().size()-attributePage*ATTRIBUTE_PAGE_SIZE));}
    private int attributePanelH(){return ATTRIBUTE_Y+visibleAttributes()*ATTRIBUTE_PITCH+6+(availableAttributes().size()>ATTRIBUTE_PAGE_SIZE?22:0);}
    private int panelX(){return (width-panelW()+28)/2;}
    private int panelY(){return (height-panelH())/2;}
    private static final int BACK_W=18,BACK_H=20;
    private int backX(int x){return x+panelW()-BACK_W-4;}
    private int backY(int y){return y+2;}
    public boolean matches(MimeticToolPayloads.State state) {
        return minecraft != null && minecraft.level != null
                && data.id.equals(MimeticToolData.load(state.host(), minecraft.level.registryAccess()).id);
    }
    public void update(MimeticToolPayloads.State state) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        menu.updateSnapshot(state.host());
        data = MimeticToolData.load(state.host(), mc.level.registryAccess());
        refreshAttributeOptions();
        silkPage=Math.clamp(silkPage,0,Math.max(0,(data.silkOnly.size()-1)/SILK_PAGE_SIZE));
        attributePage=Math.clamp(attributePage,0,Math.max(0,(availableAttributes().size()-1)/ATTRIBUTE_PAGE_SIZE));
        if (mining != null) { mining.setMessage(miningText()); combat.setMessage(combatText()); }
    }
    @Override protected void init() {
        super.init();
        int x = panelX(), y = panelY();
        mining = addRenderableWidget(ProjectionUi.create(x+51,y+priorityY(),36,18,miningText(),b -> openPriority(1)));
        combat = addRenderableWidget(ProjectionUi.create(x+93,y+priorityY(),36,18,combatText(),b -> openPriority(0)));
        use = addRenderableWidget(ProjectionUi.create(x+135,y+priorityY(),36,18,Component.literal("右键"),b -> openPriority(2)));
        mining.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("采集优先级")));
        combat.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("战斗优先级")));
        use.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("右键优先级")));
        synthesisSettings = addRenderableWidget(new appeng.client.gui.widgets.IconButton(b -> {
            priorityPopup=4;attributePage=0;
        }) {
            @Override protected appeng.client.gui.Icon getIcon() { return appeng.client.gui.Icon.COG; }
        });
        synthesisSettings.setDisableBackground(true);
        synthesisSettings.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal("取长补短设置")));
        syncLayout();
    }
    private Component miningText() { return Component.literal("采集"); }
    private Component combatText() { return Component.literal("战斗"); }
    private void openPriority(int kind) {
        priorityPopup = kind; dragged = -1;
        priorityOrder = (kind == 0 ? data.combatOrder : kind == 1 ? data.miningOrder : data.useOrder).clone();
        priorityInitial=priorityOrder.clone();
        int top = panelY() + PRIORITY_Y;
        for (int i=0;i<priorityOrder.length;i++) rowY[priorityOrder[i]]=top+i*PRIORITY_PITCH;
        frameTime=System.nanoTime();
    }
    private void send(String action,int index) {
        PacketDistributor.sendToServer(new MimeticToolPayloads.Action(data.id,action,index));
        UpgradeClickSound.play();
    }
    private void openGuide(){
        if(minecraft==null||minecraft.player==null)return;
        GuidesCommon.openGuide(minecraft.player,GuideItem.GUIDE_ID,
                PageAnchor.page(ResourceLocation.fromNamespaceAndPath("recursivecraft","mimetic_tool.md")));
    }
    public mezz.jei.api.gui.handlers.IGuiProperties jeiGuiProperties(){
        int sw=Math.max(2,width),sh=Math.max(2,height);
        int pw=Math.min(panelW(),sw),ph=Math.min(panelH(),sh);
        int px=Math.clamp((sw-pw+28)/2,0,sw-pw),py=Math.max(0,(sh-ph)/2);
        int reservedLeft=Math.max(0,px-28);
        return new mezz.jei.api.gui.handlers.IGuiProperties(){
            @Override public Class<? extends Screen> screenClass(){return MimeticToolScreen.class;}
            @Override public int guiLeft(){return reservedLeft;}
            @Override public int guiTop(){return py;}
            @Override public int guiXSize(){return px+pw-reservedLeft;}
            @Override public int guiYSize(){return ph;}
            @Override public int screenWidth(){return sw;}
            @Override public int screenHeight(){return sh;}
        };
    }
    @Override public void renderBackground(GuiGraphics g,int mx,int my,float partial) { }
    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        syncLayout();
        g.fill(0,0,width,height,0xA0000000);
        int x=panelX(),y=panelY();
        AeUi.panel(g,x,y,panelW(),panelH());
        AeUi.sideTab(g,x-28,y,30,34,true);
        g.drawString(font,priorityPopup==4?Component.literal("取长补短设置"):title,x+14,y+8,AeUi.TEXT,false);
        g.fill(x+14,y+23,x+panelW()-14,y+25,0xFF718456);
        AeUi.button(g,x-25,y+4,24,24,hit(mx,my,x-25,y+4,24,24));
        AeUi.icon(g,x-21,y+6,176,0);
        if (priorityPopup >= 0) {
            mining.visible = combat.visible = use.visible = false;
            if (priorityPopup == 3) renderSilk(g,mx,my,x,y);
            else if (priorityPopup == 4) renderAttributes(g,mx,my,x,y);
            else renderPriorityPopup(g,mx,my,x,y);
            super.render(g,mx,my,partial); renderTooltip(g,mx,my); return;
        }
        mining.visible = combat.visible = use.visible = true;
        AeUi.card(g,x+10,y+26,180,data.capacity()==18?60:42);
        g.drawString(font,"内部工具",x+18,y+30,AeUi.TEXT,false);
        String count=data.toolCount()+" / "+data.capacity();
        g.drawString(font,count,x+182-font.width(count),y+30,AeUi.MUTED,false);
        AeUi.wellFrame(g,x+GRID_X,y+GRID_Y,164,data.capacity()==18?38:20);
        int ux=x+MimeticToolLayout.UPGRADE_X,slot=0;
        if(unlockedCount()>0){
            AeUi.card(g,x+196,y+26,164,18+MimeticToolLayout.upgradeRows(unlockedCount())*MimeticToolLayout.UPGRADE_PITCH);
            g.drawString(font,"菌械升级",ux,y+30,AeUi.TEXT,false);
        }
        for(var upgrade:data.displayedUpgrades()) {
            int uy=y+MimeticToolLayout.UPGRADE_Y+slot++*MimeticToolLayout.UPGRADE_PITCH,
                    tx=x+MimeticToolLayout.UPGRADE_TOGGLE_X;
            g.drawString(font,data.upgradeTitle(upgrade),ux,uy+2,AeUi.TEXT,false);
            AeUi.toggle(g,tx,uy,data.active(upgrade),hit(mx,my,tx,uy,24,15));
        }
        AeUi.card(g,x+10,y+autoY()-16,180,60);
        g.drawString(font,"操作设置",x+18,y+autoY()-12,AeUi.MUTED,false);
        g.drawString(font,"低耐久保护",x+18,y+autoY()+2,AeUi.TEXT,false);
        AeUi.toggle(g,x+18+font.width("低耐久保护")+6,y+autoY(),data.protect,
                hit(mx,my,x+18,y+autoY(),font.width("低耐久保护")+30,16));
        int lockY=y+autoY(),lockX=x+101;
        g.drawString(font,"战斗防误挖",lockX,lockY+2,AeUi.TEXT,false);
        AeUi.toggle(g,lockX+font.width("战斗防误挖")+6,lockY,data.combatLock,
                hit(mx,my,lockX,lockY,font.width("战斗防误挖")+30,16));
        g.drawString(font,"优先级",x+18,y+priorityY()+4,AeUi.MUTED,false);
        AeUi.card(g,x+98,y+inventoryY()-17,174,91);
        g.drawString(font,"玩家背包",x+106,y+inventoryY()-13,AeUi.MUTED,false);
        // Native slot faces keep the shared PANEL-colored two-pixel gutters inside the section.
        g.fill(x+104,y+inventoryY(),x+266,y+inventoryY()+72,AeUi.PANEL);
        super.render(g,mx,my,partial);
        renderTooltip(g,mx,my);
    }
    private ItemStack carried(){return menu.getCarried();}
    @Override public boolean mouseClicked(double mx,double my,int button) {
        syncLayout();
        int x=panelX(),y=panelY();
        if(synthesisSettings != null && synthesisSettings.mouseClicked(mx,my,button))return true;
        if(button==0&&hit(mx,my,x-25,y+4,24,24)){openGuide();return true;}
        if (priorityPopup >= 0) {
            if (button == 0 && hit(mx,my,backX(x),backY(y),BACK_W,BACK_H)) {
                if(priorityPopup==3)openPriority(1);else priorityPopup=-1;
                dragged=-1; UpgradeClickSound.play(); return true;
            }
            if(priorityPopup==3){silkClick(mx,my,button,x,y);return true;}
            if(priorityPopup==4){attributeClick(mx,my,button,x,y);return true;}
            if (button == 0 && hit(mx,my,x+16,y+PRIORITY_Y,ROW_W,priorityOrder.length*PRIORITY_PITCH)) {
                int index=(int)((my-y-PRIORITY_Y)/PRIORITY_PITCH);
                if (index>=0 && index<priorityOrder.length) {
                    if(priorityPopup==1&&priorityOrder[index]==2&&hit(mx,my,x+16+ROW_W-26,y+PRIORITY_Y+index*PRIORITY_PITCH,24,23)){
                        priorityPopup=3;silkPage=0;return true;
                    }
                    dragged=priorityOrder[index]; dragY=my-11;
                }
            }
            return true;
        }
        int unlockRow=0;
        if(button==0)for(int i=0;i<MimeticToolData.Upgrade.values().length;i++){
            var upgrade=MimeticToolData.Upgrade.values()[i];
            if(!data.has(upgrade)||upgrade.chainStage>1)continue;
            int uy=y+MimeticToolLayout.UPGRADE_Y+unlockRow++*MimeticToolLayout.UPGRADE_PITCH,
                    tx=x+MimeticToolLayout.UPGRADE_TOGGLE_X;
            if(hit(mx,my,x+MimeticToolLayout.UPGRADE_X,uy,tx+24-(x+MimeticToolLayout.UPGRADE_X),15)){
                send("upgrade_toggle",i);return true;
            }
        }
        if (button==0 && hit(mx,my,x+18,y+autoY(),font.width("低耐久保护")+30,16)) { send("protect",0); return true; }
        int lockY=y+autoY();
        if(button==0&&hit(mx,my,x+101,lockY,font.width("战斗防误挖")+30,16)) {send("combat_lock",0);return true;}
        int tool=toolAt(mx,my,x,y);
        if(button==2&&tool>=0&&tool<data.capacity()&&!menu.slots.get(tool).getItem().isEmpty()) {
            send("mark",tool); return true;
        }
        return super.mouseClicked(mx,my,button);
    }
    private void clickInventory(int inv,int button){
        Slot slot=menu.slots.get(MimeticToolMenu.TOOL_SLOTS+inv);
        slotClicked(slot,slot.index,button,ClickType.PICKUP);
    }
    @Override public boolean mouseDragged(double mx,double my,int button,double dx,double dy) {
        syncLayout();
        if(priorityPopup<0 || priorityPopup==3) return super.mouseDragged(mx,my,button,dx,dy);
        if (dragged < 0 || button != 0) return true;
        int top=panelY()+PRIORITY_Y;
        dragY=Math.clamp(my-11,top,top+(priorityOrder.length-1)*PRIORITY_PITCH);
        int target=Math.clamp((int)Math.round((dragY-top)/PRIORITY_PITCH),0,priorityOrder.length-1);
        int from=0;
        while (priorityOrder[from]!=dragged) from++;
        if (from!=target) {
            int moved=priorityOrder[from];
            if (from<target) System.arraycopy(priorityOrder,from+1,priorityOrder,from,target-from);
            else System.arraycopy(priorityOrder,target,priorityOrder,target+1,from-target);
            priorityOrder[target]=moved; UpgradeClickSound.play();
        }
        return true;
    }
    @Override public boolean mouseReleased(double mx,double my,int button) {
        if (priorityPopup >= 0 && dragged >= 0 && button == 0) {
            dragged=-1;
            if(!java.util.Arrays.equals(priorityInitial,priorityOrder))
                PacketDistributor.sendToServer(new MimeticToolPayloads.Action(data.id,
                        priorityPopup==0?"combat_order":priorityPopup==1?"mining_order":"use_order",
                        dev.recursivecraft.runtime.ToolPriorities.encode(priorityOrder)));
            return true;
        }
        return priorityPopup >= 0 && priorityPopup != 3 || super.mouseReleased(mx,my,button);
    }
    @Override public boolean keyPressed(int key,int scan,int mods) {
        if (priorityPopup >= 0 && key == GLFW.GLFW_KEY_ESCAPE) {
            if(priorityPopup==3)openPriority(1);else priorityPopup=-1;
            dragged=-1; return true;
        }
        return super.keyPressed(key,scan,mods);
    }
    @Override public boolean mouseScrolled(double mx,double my,double horizontal,double vertical){
        syncLayout();
        if(priorityPopup>=0 && priorityPopup!=3)return true;
        // Mouse Tweaks owns real-slot wheel gestures when installed; do not dispatch twice.
        if(!net.neoforged.fml.ModList.get().isLoaded("mousetweaks") && priorityPopup<0 && minecraft!=null) {
            int tool=toolAt(mx,my,panelX(),panelY());
            int inv=inventoryAt(mx,my,panelX(),panelY()+inventoryY());
            int index=vertical>0?tool:inv<0?-1:MimeticToolMenu.TOOL_SLOTS+inv;
            if(index>=0&&vertical!=0) {
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId,100+index); return true;
            }
        }
        return super.mouseScrolled(mx,my,horizontal,vertical);
    }
    private boolean optimalSupported(Holder<Attribute> attribute) {
        return minecraft != null && minecraft.player != null
                && dev.recursivecraft.runtime.MimeticToolRuntime.supportsOptimal(minecraft.player, attribute);
    }
    private void renderAttributes(GuiGraphics g,int mx,int my,int x,int y){
        appeng.client.gui.Icon back = hit(mx,my,backX(x),backY(y),BACK_W,BACK_H)
                ? appeng.client.gui.Icon.TOOLBAR_BUTTON_BACKGROUND_HOVER : appeng.client.gui.Icon.TOOLBAR_BUTTON_BACKGROUND;
        back.getBlitter().dest(backX(x),backY(y)).blit(g);
        appeng.client.gui.Icon.BACK.getBlitter().dest(backX(x)+1,backY(y)+1).blit(g);
        List<Holder<Attribute>> options=availableAttributes();
        for(int row=0;row<visibleAttributes();row++){
            Holder<Attribute> attribute=options.get(attributePage*ATTRIBUTE_PAGE_SIZE+row);
            String id=attribute.unwrapKey().orElseThrow().location().toString();
            String fullName=Component.translatable(attribute.value().getDescriptionId()).getString();
            String name=font.plainSubstrByWidth(fullName,ATTRIBUTE_LABEL_W-12);
            int ry=y+ATTRIBUTE_Y+row*ATTRIBUTE_PITCH,tx=x+166;
            boolean supported=optimalSupported(attribute), enabled=supported && data.inheritedAttributes.contains(id);
            boolean hover=hit(mx,my,x+10,ry,180,18);
            ProjectionUi.drawButton(g,x+10,ry,ATTRIBUTE_LABEL_W,18,name,
                    supported && hit(mx,my,x+10,ry,ATTRIBUTE_LABEL_W,18),supported);
            AeUi.toggle(g,tx,ry+2,enabled,supported && hover);
            if(hover){
                var direction=dev.recursivecraft.runtime.MimeticAttributeSynthesis.direction(attribute);
                String rule= !supported ? "无法自动判断最优或玩家不支持此属性"
                        : direction==dev.recursivecraft.runtime.MimeticAttributeSynthesis.Direction.MIN?"启用后取最小值":"启用后取最大值";
                g.renderTooltip(font,List.of(Component.literal(fullName),Component.literal(rule),
                        Component.literal(id)),java.util.Optional.empty(),mx,my);
            }
        }
        if(options.size()>ATTRIBUTE_PAGE_SIZE){
            int py=y+ATTRIBUTE_Y+visibleAttributes()*ATTRIBUTE_PITCH;
            ProjectionUi.drawButton(g,x+10,py,22,18,"‹",hit(mx,my,x+10,py,22,18),attributePage>0);
            ProjectionUi.drawButton(g,x+ATTRIBUTE_W-32,py,22,18,"›",
                    hit(mx,my,x+ATTRIBUTE_W-32,py,22,18),(attributePage+1)*ATTRIBUTE_PAGE_SIZE<options.size());
            String count=(attributePage+1)+" / "+((options.size()+ATTRIBUTE_PAGE_SIZE-1)/ATTRIBUTE_PAGE_SIZE);
            g.drawString(font,count,x+(ATTRIBUTE_W-font.width(count))/2,py+5,AeUi.TEXT,false);
        }
    }
    private void attributeClick(double mx,double my,int button,int x,int y){
        if(button!=0)return;
        List<Holder<Attribute>> options=availableAttributes();
        for(int row=0;row<visibleAttributes();row++){
            Holder<Attribute> attribute=options.get(attributePage*ATTRIBUTE_PAGE_SIZE+row);
            int ry=y+ATTRIBUTE_Y+row*ATTRIBUTE_PITCH;
            if(optimalSupported(attribute)&&hit(mx,my,x+10,ry,180,18)){
                String id=attribute.unwrapKey().orElseThrow().location().toString();
                boolean enabled=!data.inheritedAttributes.contains(id);
                if(enabled)data.inheritedAttributes.add(id);else data.inheritedAttributes.remove(id);
                PacketDistributor.sendToServer(new MimeticToolPayloads.SetAttribute(data.id,id,enabled));
                UpgradeClickSound.play();return;
            }
        }
        if(options.size()>ATTRIBUTE_PAGE_SIZE){
            int py=y+ATTRIBUTE_Y+visibleAttributes()*ATTRIBUTE_PITCH;
            int before=attributePage;
            if(hit(mx,my,x+10,py,22,18))attributePage=Math.max(0,attributePage-1);
            else if(hit(mx,my,x+ATTRIBUTE_W-32,py,22,18))
                attributePage=Math.min((options.size()-1)/ATTRIBUTE_PAGE_SIZE,attributePage+1);
            if(before!=attributePage)UpgradeClickSound.play();
        }
    }
    private void renderPriorityPopup(GuiGraphics g,int mx,int my,int x,int y) {
        g.drawString(font,priorityPopup==0?"战斗优先级":priorityPopup==1?"采集优先级":"右键优先级",x+16,y+39,AeUi.TEXT,false);
        ProjectionUi.drawButton(g,backX(x),backY(y),BACK_W,BACK_H,"←",
                hit(mx,my,backX(x),backY(y),BACK_W,BACK_H),true);
        long now=System.nanoTime();
        float easing=(float)(1-Math.exp(-Math.min(.1,(now-frameTime)/1e9)*18));
        frameTime=now;
        for (int i=0;i<priorityOrder.length;i++) {
            int id=priorityOrder[i];
            rowY[id]+=(y+PRIORITY_Y+i*PRIORITY_PITCH-rowY[id])*easing;
            if (id!=dragged) drawPriorityRow(g,id,(int)rowY[id],i+1,false,mx,my,x);
        }
        if (dragged>=0) drawPriorityRow(g,dragged,(int)dragY,0,true,mx,my,x);
    }
    private void drawPriorityRow(GuiGraphics g,int id,int top,int rank,boolean held,int mx,int my,int x) {
        boolean hover=held||hit(mx,my,x+16,top,ROW_W,23);
        g.pose().pushPose();
        if (held) g.pose().translate(0,0,20);
        AeUi.button(g,x+16,top,ROW_W,23,hover);
        int color=AeUi.buttonText(hover,true);
        g.drawString(font,held?"≡":rank+".",x+22,top+7,color,false);
        g.renderItem((priorityPopup==0?COMBAT_ICONS:priorityPopup==1?MINING_ICONS:USE_ICONS)[id].getDefaultInstance(),x+36,top+3);
        g.drawString(font,(priorityPopup==0?COMBAT_NAMES:priorityPopup==1?MINING_NAMES:USE_NAMES)[id],x+58,top+7,color,false);
        if(priorityPopup==1&&id==2)ProjectionUi.drawButton(g,x+16+ROW_W-26,top+2,24,18,"⋯",
                hit(mx,my,x+16+ROW_W-26,top+2,24,18),true);
        g.pose().popPose();
    }
    private void renderSilk(GuiGraphics g,int mx,int my,int x,int y){
        g.drawString(font,"仅精准采集的方块",x+24,y+38,AeUi.TEXT,false);
        ProjectionUi.drawButton(g,backX(x),backY(y),BACK_W,BACK_H,"←",
                hit(mx,my,backX(x),backY(y),BACK_W,BACK_H),true);
        AeUi.wellFrame(g,x+SILK_FRAME_X,y+SILK_FRAME_Y,SILK_FRAME_W,SILK_FRAME_H);
        for(int cell=0;cell<SILK_PAGE_SIZE;cell++){
            int index=silkPage*SILK_PAGE_SIZE+cell;if(index>=data.silkOnly.size())break;
            int sx=x+SILK_FRAME_X+1+cell%8*18,sy=y+SILK_FRAME_Y+1+cell/8*18;
            AeUi.slotFrame(g,sx,sy,AeUi.PANEL);
            ResourceLocation id=ResourceLocation.tryParse(data.silkOnly.get(index));
            if(id!=null){
                ItemStack stack=BuiltInRegistries.ITEM.get(id).getDefaultInstance();
                g.renderItem(stack,sx+1,sy+1);
                if(hit(mx,my,sx,sy,18,18))g.renderTooltip(font,stack,mx,my);
            }
        }
        ProjectionUi.drawButton(g,x+SILK_FRAME_X,y+119,24,18,"‹",hit(mx,my,x+SILK_FRAME_X,y+119,24,18),true);
        ProjectionUi.drawButton(g,x+SILK_FRAME_X+122,y+119,24,18,"›",hit(mx,my,x+SILK_FRAME_X+122,y+119,24,18),true);
        String page=(silkPage+1)+" / "+Math.max(1,(data.silkOnly.size()+SILK_PAGE_SIZE-1)/SILK_PAGE_SIZE);
        g.drawString(font,page,x+(SILK_W-font.width(page))/2,y+125,AeUi.TEXT,false);
    }
    private void silkClick(double mx,double my,int button,int x,int y){
        int inv=inventoryAt(mx,my,x,y+SILK_INVENTORY_Y,SILK_INVENTORY_X);
        if(inv>=0) {super.mouseClicked(mx,my,button);return;}
        if(button==0&&hit(mx,my,x+SILK_FRAME_X,y+119,24,18)){silkPage=Math.max(0,silkPage-1);return;}
        if(button==0&&hit(mx,my,x+SILK_FRAME_X+122,y+119,24,18)){
            silkPage=Math.min(Math.max(0,(data.silkOnly.size()-1)/SILK_PAGE_SIZE),silkPage+1);return;
        }
        if(!hit(mx,my,x+SILK_FRAME_X,y+SILK_FRAME_Y,SILK_FRAME_W,SILK_FRAME_H))return;
        if(button==0&&!carried().isEmpty()){send("silk_add",0);return;}
        int dx=(int)mx-x-SILK_FRAME_X-1,dy=(int)my-y-SILK_FRAME_Y-1;
        if(button==1&&carried().isEmpty()&&dx>=0&&dx<144&&dy>=0&&dy<54){
            int index=silkPage*SILK_PAGE_SIZE+dy/18*8+dx/18;
            if(index<data.silkOnly.size())send("silk_remove",index);
        }
    }
    public Rect2i silkDropArea(){
        return priorityPopup==3?new Rect2i(panelX()+SILK_FRAME_X,panelY()+SILK_FRAME_Y,SILK_FRAME_W,SILK_FRAME_H):null;
    }
    public void markSilk(ItemStack stack){
        if(priorityPopup!=3||!(stack.getItem() instanceof net.minecraft.world.item.BlockItem))return;
        ResourceLocation id=BuiltInRegistries.ITEM.getKey(stack.getItem());
        PacketDistributor.sendToServer(new MimeticToolPayloads.MarkSilk(data.id,id.toString()));
    }
    private static boolean hit(double mx,double my,int x,int y,int w,int h) {
        return mx>=x&&mx<x+w&&my>=y&&my<y+h;
    }
    private int toolAt(double mx,double my,int x,int y) {
        int dx=(int)mx-x-GRID_X-1,dy=(int)my-y-GRID_Y-1;
        return dx>=0&&dx<COLS*18&&dy>=0&&dy<data.capacity()/COLS*18?dy/18*COLS+dx/18:-1;
    }
    private static int inventoryAt(double mx,double my,int x,int top) {
        return inventoryAt(mx,my,x,top,104);
    }
    private static int inventoryAt(double mx,double my,int x,int top,int left) {
        int dx=(int)mx-x-left,dy=(int)my-top;
        if(dx<0||dx>=162||dy<0||dy>=72)return -1;
        int row=dy/18,col=dx/18;
        return row==3?col:9+row*9+col;
    }
}
