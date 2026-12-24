package dev.recursivecraft.client;

import dev.recursivecraft.content.EnchantmentExchangerBlockEntity;
import dev.recursivecraft.content.EnchantmentExchangerMenu;
import dev.recursivecraft.content.EnchantmentPointModel;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.EnchantmentExchangerLayout;
import appeng.items.tools.GuideItem;
import guideme.GuidesCommon;
import guideme.PageAnchor;
import guideme.internal.screen.GuideScreen;
import net.minecraft.client.gui.components.Tooltip;
import dev.recursivecraft.network.EnchantmentExchangerPayloads;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Compact AE container: source/library selection, equipment draft and separate native inventory. */
public final class EnchantmentExchangerScreen
        extends FittedMachineScreen<EnchantmentExchangerMenu> {
    private static final int TEXT = AeUi.TEXT;
    private static final int MUTED = AeUi.MUTED;
    private static final int BORDER = AeUi.EDGE;
    private static final int GREEN = AeUi.GREEN;
    private static final int RED = AeUi.RED;
    private EnchantmentExchangerPayloads.State state = new EnchantmentExchangerPayloads.State(
            0, false, 0, 0, List.of(), List.of());
    private EnchantmentExchangerLayout layout;
    private boolean sourcePage = true;
    private Button sourceTab, pointsTab;
    private int draggingPane;
    private double grabOffset;
    private boolean openingGuide;
    private int candidateScroll;
    private int enchantScroll;
    private int pendingScroll;
    private int selectedCandidate = -1;
    private int selectedEnchant = -1;
    private int targetLevel;
    private int refreshTicks;
    private boolean syncingLevel;
    private ItemStack observedEquipment = ItemStack.EMPTY;
    private final Map<String, Integer> pendingChanges = new LinkedHashMap<>();
    private Button storeButton;
    private Button stripAllButton;
    private Button minusButton;
    private Button plusButton;
    private Button applyButton;
    private EditBox searchBox;
    private EditBox levelBox;

    @Override protected int leftRail() { return 28; }

    public EnchantmentExchangerScreen(
            EnchantmentExchangerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 360;
        imageHeight = 340;
    }

    @Override protected void init() {
        openingGuide = false;
        if (minecraft.player != null && minecraft.player.containerMenu != menu) {
            minecraft.execute(() -> {if(minecraft.screen==this)minecraft.setScreen(null);});
            return;
        }
        String query = searchBox == null ? "" : searchBox.getValue();
        if (levelBox != null) targetLevel = parseTargetLevel();
        layout = EnchantmentExchangerLayout.fit(width,height);
        imageWidth = layout.width(); imageHeight = layout.height();
        super.init();
        titleLabelY = inventoryLabelY = -1000;
        menu.layoutSlots(layout); draggingPane = 0;
        var search = layout.search();
        searchBox = ProjectionUi.edit(leftPos+search.x()+4,topPos+search.y()+4,search.width()-8,search.height()-8,label("search"));
        searchBox.setValue(query);
        searchBox.setHint(label("search"));
        searchBox.setTooltip(Tooltip.create(label("search_hint")));
        searchBox.setResponder(ignored -> { candidateScroll=0;enchantScroll=0;selectedCandidate=-1; });
        addRenderableWidget(searchBox);
        sourceTab=action(layout.sourceTab(),"sources_tab",b->{sourcePage=true;refreshButtons();});
        pointsTab=action(layout.pointsTab(),"points_tab",b->{sourcePage=false;refreshButtons();});
        storeButton=action(layout.store(),"store_short",b->storeSelected());
        storeButton.setTooltip(Tooltip.create(label("store")));
        stripAllButton=action(layout.stripAll(),"strip_all_short",b->stripAll());
        stripAllButton.setTooltip(Tooltip.create(label("strip_all")));
        minusButton=action(layout.minus(),"minus",b->adjust(-1));
        var level=layout.level();
        levelBox=ProjectionUi.edit(leftPos+level.x()+4,topPos+level.y()+4,level.width()-8,level.height()-8,label("target_level"));
        levelBox.setTooltip(Tooltip.create(label("target_level")));
        levelBox.setMaxLength(3);
        levelBox.setFilter(value->value.isEmpty()||value.matches("[0-9]{1,3}"));
        addRenderableWidget(levelBox);
        plusButton=action(layout.plus(),"plus",b->adjust(1));
        applyButton=action(layout.apply(),"apply",b->applyPending());
        // EditBox.setValue invokes its responder synchronously. Create every
        // dependent button before wiring and synchronizing the level input.
        levelBox.setResponder(ignored->{targetLevel=parseTargetLevel();if(!syncingLevel)stageSelected();refreshButtons();});
        syncLevelBox();
        var help=layout.help();
        var guide=addRenderableWidget(new Button(leftPos+help.x(),topPos+help.y(),24,24,label("guide"),b->openGuide(),supplier->supplier.get()) {
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial) {AeUi.iconButton(g,getX(),getY(),176,0,isHoveredOrFocused());}
        });guide.setTooltip(Tooltip.create(label("guide")));
        observedEquipment=menu.equipmentStack().copyWithCount(1);
        clampScrolls();requestState();refreshButtons();
    }

    private static Component label(String key) {return Component.translatable("gui.recursivecraft.enchantment_exchanger."+key);}
    private Button action(EnchantmentExchangerLayout.Rect r,String key,Button.OnPress press) {
        return addRenderableWidget(ProjectionUi.create(leftPos+r.x(),topPos+r.y(),r.width(),r.height(),label(key),press));
    }
    private void openGuide() {
        if(minecraft==null||minecraft.player==null)return;
        // Opening a guide is a temporary screen change, not a container close.
        // Vanilla removed() would otherwise refund/drop the carried stack during that change.
        openingGuide = true;
        try {
            GuidesCommon.openGuide(minecraft.player,GuideItem.GUIDE_ID,
                    PageAnchor.page(ResourceLocation.parse("recursivecraft:enchantment_exchanger.md")));
            if(minecraft.screen instanceof GuideScreen guide)guide.setReturnToOnClose(this);
            else openingGuide=false;
        } catch(RuntimeException error) {openingGuide=false;throw error;}
    }
    @Override public void removed() {if(!openingGuide)super.removed();}
    private void clampScrolls() {
        candidateScroll=Mth.clamp(candidateScroll,0,Math.max(0,filteredCandidates().size()-layout.rows()));
        enchantScroll=Mth.clamp(enchantScroll,0,Math.max(0,filteredEnchantments().size()-layout.rows()));
        pendingScroll=Mth.clamp(pendingScroll,0,Math.max(0,pendingChanges.size()-layout.pendingRows()));
    }

    public void updateState(EnchantmentExchangerPayloads.State next) {
        if (next.position() != menu.blockPos().asLong()) return;
        EnchantmentExchangerPayloads.EnchantView previous = selectedEntry();
        String selectedId = previous == null ? "" : previous.id();
        int previousTarget = targetLevel;
        state = next;
        pendingChanges.entrySet().removeIf(change -> state.enchantments().stream()
                .anyMatch(value -> value.id().equals(change.getKey())
                        && value.currentLevel() == change.getValue()));
        candidateScroll = Mth.clamp(candidateScroll, 0, Math.max(0, filteredCandidates().size() - layout.rows()));
        enchantScroll = Mth.clamp(enchantScroll, 0, Math.max(0, filteredEnchantments().size() - layout.rows()));
        selectedCandidate = Mth.clamp(selectedCandidate, -1, state.candidates().size() - 1);
        selectedEnchant = -1;
        if (!selectedId.isEmpty()) {
            for (int index = 0; index < state.enchantments().size(); index++) {
                if (state.enchantments().get(index).id().equals(selectedId)) {
                    selectedEnchant = index;
                    break;
                }
            }
        }
        if (selectedEnchant >= 0) {
            var updated = selectedEntry();
            targetLevel = pendingChanges.getOrDefault(updated.id(),
                    previous != null && updated.currentLevel() == previous.currentLevel()
                            ? Mth.clamp(previousTarget, 0, updated.maxLevel())
                            : updated.currentLevel());
        }
        syncLevelBox();
        refreshButtons();
    }

    @Override protected void containerTick() {
        super.containerTick();
        if (!ItemStack.isSameItemSameComponents(observedEquipment, menu.equipmentStack())) {
            observedEquipment = menu.equipmentStack().copyWithCount(1);
            pendingChanges.clear();
            pendingScroll = 0;
            EnchantmentExchangerPayloads.EnchantView entry = selectedEntry();
            targetLevel = entry == null ? 0 : entry.currentLevel();
            syncLevelBox();
            refreshTicks = 0;
            requestState();
        }
        if (++refreshTicks >= 40) {
            refreshTicks = 0;
            requestState();
        }
        refreshButtons();
    }

    private void requestState() {
        PacketDistributor.sendToServer(
                new EnchantmentExchangerPayloads.Request(menu.blockPos().asLong()),
                new CustomPacketPayload[0]);
    }

    private void storeSelected() {
        if (selectedCandidate < 0 || selectedCandidate >= state.candidates().size()) return;
        PacketDistributor.sendToServer(new EnchantmentExchangerPayloads.Store(
                menu.blockPos().asLong(), state.candidates().get(selectedCandidate).stack()),
                new CustomPacketPayload[0]);
    }

    private void stripAll() {
        PacketDistributor.sendToServer(new EnchantmentExchangerPayloads.StripAll(
                menu.blockPos().asLong()), new CustomPacketPayload[0]);
    }

    private void adjust(int delta) {
        EnchantmentExchangerPayloads.EnchantView entry = selectedEntry();
        if (entry == null) return;
        targetLevel = Mth.clamp(parseTargetLevel() + delta, 0,
                EnchantmentExchangerBlockEntity.TECHNICAL_MAX_LEVEL);
        syncLevelBox();
        stageSelected();
        refreshButtons();
    }

    private void stageSelected() {
        EnchantmentExchangerPayloads.EnchantView entry = selectedEntry();
        if (entry == null || menu.equipmentStack().isEmpty()) return;
        int target = parseTargetLevel();
        if (target == entry.currentLevel()) {
            pendingChanges.remove(entry.id());
        }
        else {
            pendingChanges.put(entry.id(), target);
        }
        pendingScroll = Mth.clamp(pendingScroll, 0, Math.max(0, pendingChanges.size() - layout.pendingRows()));
    }

    private void applyPending() {
        stageSelected();
        if (pendingChanges.isEmpty()) return;
        BatchSummary summary = batchSummary();
        if (!summary.affordable()) {
            if (minecraft != null && minecraft.player != null) {
                minecraft.player.displayClientMessage(Component.literal(missingText(summary)), true);
            }
            return;
        }
        List<EnchantmentExchangerPayloads.LevelChange> changes = pendingChanges.entrySet().stream()
                .map(value -> new EnchantmentExchangerPayloads.LevelChange(
                        value.getKey(), value.getValue()))
                .toList();
        PacketDistributor.sendToServer(new EnchantmentExchangerPayloads.ApplyBatch(
                menu.blockPos().asLong(), changes), new CustomPacketPayload[0]);
    }

    private void refreshButtons() {
        if (storeButton == null) return;
        sourceTab.active=!sourcePage; pointsTab.active=sourcePage;
        storeButton.active = state.online() && selectedCandidate >= 0;
        if(selectedCandidate>=0&&selectedCandidate<state.candidates().size()) {
            var source=state.candidates().get(selectedCandidate);
            storeButton.setTooltip(Tooltip.create(Component.literal(label("store").getString()+"\n"
                    +source.stack().getHoverName().getString()+" ×"+compact(source.amount())+"\n"
                    +compact(source.points())+" pt / "+compact(source.xpCost())+" XP")));
        }else storeButton.setTooltip(Tooltip.create(label("store")));
        stripAllButton.active = state.online() && !state.candidates().isEmpty();
        EnchantmentExchangerPayloads.EnchantView entry = selectedEntry();
        boolean editable = state.online() && entry != null && !menu.equipmentStack().isEmpty();
        int target = parseTargetLevel();
        minusButton.active = editable && target > 0;
        plusButton.active = editable && target < EnchantmentExchangerBlockEntity.TECHNICAL_MAX_LEVEL;
        applyButton.active = state.online() && !pendingChanges.isEmpty();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        EditBox focused = focusedTextBox();
        if (focused != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                focused.setFocused(false);
                setFocused(null);
                return true;
            }
            focused.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        EditBox focused = focusedTextBox();
        if (focused != null) {
            focused.charTyped(codePoint, modifiers);
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    private EditBox focusedTextBox() {
        if (searchBox != null && searchBox.isFocused()) return searchBox;
        if (levelBox != null && levelBox.isFocused()) return levelBox;
        return null;
    }

    @Override protected void renderContent(GuiGraphics graphics,int mouseX,int mouseY,float partialTick) {

        super.renderContent(graphics,mouseX,mouseY,partialTick);
        GuiLayering.beginTooltip(graphics);
        renderTooltip(graphics,mouseX,mouseY);
        renderCandidateTooltip(graphics,mouseX,mouseY);
        renderEnchantmentTooltip(graphics,mouseX,mouseY);
        renderBatchTooltip(graphics,mouseX,mouseY);
        renderExperienceTooltip(graphics,mouseX,mouseY);
        GuiLayering.endTooltip(graphics);
    }

    @Override public void renderBackground(
            GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBg(graphics, partialTick, mouseX, mouseY);
    }

    @Override protected void renderBg(GuiGraphics graphics,float partialTick,int mouseX,int mouseY) {
        int x=leftPos,y=topPos;
        EnchantmentExchangerUi.frame(graphics,layout,x,y);
        graphics.renderItem(new ItemStack(ModContent.ENCHANTMENT_EXCHANGER.get()),x+8,y+6);
        if(sourcePage)renderCandidates(graphics,x,y);else renderEnchantments(graphics,x,y);
        renderEditor(graphics,x,y);renderPendingChanges(graphics,x,y,mouseX,mouseY);renderInventory(graphics,x,y);
        renderExperiencePie(graphics,x,y);
        var r=layout.listScroll();AeUi.wellScrollbar(graphics,x+r.x(),y+r.y(),r.width(),r.height(),layout.rows(),sourcePage?candidateScroll:enchantScroll,sourcePage?filteredCandidates().size():filteredEnchantments().size());
        r=layout.pendingScroll();AeUi.wellScrollbar(graphics,x+r.x(),y+r.y(),r.width(),r.height(),layout.pendingRows(),pendingScroll,pendingChanges.size());
    }

    private void renderCandidates(GuiGraphics g,int x,int y) {
        var visible=filteredCandidates();int end=Math.min(visible.size(),candidateScroll+layout.rows());
        for(int index=candidateScroll;index<end;index++) {
            var value=visible.get(index);var r=layout.row(index-candidateScroll);
            EnchantmentExchangerUi.row(g,font,r,x,y,value.stack().getHoverName().getString(),
                    "×"+compact(value.amount())+" · "+compact(value.points())+" pt / "+compact(value.xpCost())+" XP",
                    state.candidates().indexOf(value)==selectedCandidate,value.stripsEquipment()?MUTED:GREEN,true);
            g.renderItem(value.stack(),x+r.x()+3,y+r.y()+2);
        }
    }

    private void renderEnchantments(GuiGraphics g,int x,int y) {
        var visible=filteredEnchantments();int end=Math.min(visible.size(),enchantScroll+layout.rows());
        for(int index=enchantScroll;index<end;index++) {
            var value=visible.get(index);var r=layout.row(index-enchantScroll);
            EnchantmentExchangerUi.enchantment(g,font,r,x,y,value.id(),value.name(),compact(value.storedPoints())+"pt","L"+value.currentLevel(),
                    state.enchantments().indexOf(value)==selectedEnchant,value.supported()&&value.compatible()?MUTED:RED,false,false);
        }
    }

    private void renderEditor(GuiGraphics g,int x,int y) {
        var value=selectedEntry();
        EnchantmentExchangerUi.editor(g,font,layout,x,y,value==null?label("equipment").getString():value.name(),
                value==null?"":"L"+value.currentLevel(),value!=null&&!(value.supported()&&value.compatible())?RED:MUTED);
    }

    private void renderPendingChanges(GuiGraphics g,int x,int y,int mouseX,int mouseY) {
        BatchSummary summary=batchSummary();String amount=(summary.netCost()>0?"-":"+")+compact(summary.netCost()>0?summary.netCost():summary.netRefund())+" XP";
        String heading=label("pending_short").getString()+" "+pendingChanges.size();
        EnchantmentExchangerUi.headings(g,font,layout,x,y,label(sourcePage?"sources_short":"enchantments_short").getString(),heading,amount,summary.affordable()?GREEN:RED);
        var entries=new ArrayList<>(pendingChanges.entrySet());int end=Math.min(entries.size(),pendingScroll+layout.pendingRows());
        for(int index=pendingScroll;index<end;index++) {
            var change=entries.get(index);var value=enchantment(change.getKey());int current=value==null?0:value.currentLevel();
            EnchantmentExchangerUi.enchantment(g,font,layout.pendingRow(index-pendingScroll),x,y,change.getKey(),
                    value==null?change.getKey():value.name(),value==null?"":compact(value.storedPoints())+"pt",current+"→"+change.getValue(),false,
                    value!=null&&!(value.supported()&&value.compatible())?RED:TEXT,true,
                    layout.remove(index-pendingScroll).contains(mouseX-leftPos,mouseY-topPos));
        }
    }

    private void renderInventory(GuiGraphics g,int x,int y) {
        var b=layout.backpack();g.drawString(font,Component.translatable("container.inventory"),x+b.x()+8,y+b.y()+5,TEXT,false);
    }

    private void renderCandidateTooltip(GuiGraphics g,int mouseX,int mouseY) {
        if(!sourcePage)return;int row=layout.hitRow(mouseX-leftPos,mouseY-topPos,false);
        var visible=filteredCandidates();int index=candidateScroll+row;
        if(row>=0&&index<visible.size()) {
            var value=visible.get(index);g.renderTooltip(font,value.stack(),mouseX,mouseY);
        }
    }

    private void renderEnchantmentTooltip(GuiGraphics g, int mouseX, int mouseY) {
        if(sourcePage||minecraft==null||minecraft.level==null)return;
        int row=layout.hitRow(mouseX-leftPos,mouseY-topPos,false);
        var visible=filteredEnchantments();int index=enchantScroll+row;
        if(row<0||index>=visible.size())return;
        ResourceLocation id = ResourceLocation.tryParse(visible.get(index).id());
        if (id == null) return;
        var lookup = minecraft.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        var holder = lookup.get(ResourceKey.create(Registries.ENCHANTMENT, id)).orElse(null);
        if (holder == null) return;
        int level = Math.max(1, visible.get(index).currentLevel());
        ItemStack book = EnchantedBookItem.createForEnchantment(
                new EnchantmentInstance(holder, Math.min(255, level)));
        // Rendering a real enchanted-book tooltip lets Enchantment Descriptions
        // and similar tooltip mods append their own localized explanation.
        g.renderTooltip(font, book, mouseX, mouseY);
    }

    private void renderBatchTooltip(GuiGraphics g, int mouseX, int mouseY) {
        double x=mouseX-leftPos,y=mouseY-topPos;
        if(!layout.pending().contains(x,y)&&!layout.apply().contains(x,y)
                &&!layout.pendingHeading().contains(x,y))return;
        BatchSummary summary = batchSummary();
        if(summary.affordable()) {
            if(!pendingChanges.isEmpty())g.renderTooltip(font,Component.translatable(summary.netCost()>0
                    ?"gui.recursivecraft.enchantment_exchanger.batch_cost":"gui.recursivecraft.enchantment_exchanger.batch_refund",
                    compact(summary.netCost()>0?summary.netCost():summary.netRefund()),approximateLevels(summary.netCost()>0?summary.netCost():summary.netRefund())),mouseX,mouseY);
            return;
        }
        List<Component> lines = new ArrayList<>();
        lines.add(Component.translatable("gui.recursivecraft.enchantment_exchanger.missing_title")
                .withColor(RED));
        for (MissingPoint point : summary.missingPoints()) {
            lines.add(Component.translatable(
                    "gui.recursivecraft.enchantment_exchanger.missing_points",
                    point.name(), compact(point.amount())).withColor(RED));
        }
        if (summary.missingXp() > 0) {
            lines.add(Component.translatable(
                    "gui.recursivecraft.enchantment_exchanger.missing_xp",
                    compact(summary.missingXp())).withColor(RED));
        }
        g.renderTooltip(font, lines, Optional.empty(), mouseX, mouseY);
    }

    @Override protected boolean clickContent(double mouseX,double mouseY,int button) {
        double x=mouseX-leftPos,y=mouseY-topPos;
        if(button==0) {
            if(layout.search().contains(x,y)||layout.level().contains(x,y)) {
                EditBox box=layout.search().contains(x,y)?searchBox:levelBox;
                clearTextFocus();setFocused(box);box.setFocused(true);box.mouseClicked(mouseX,mouseY,button);return true;
            }
            for(int pane=1;pane<=2;pane++) {
                boolean pending=pane==2;var rail=pending?layout.pendingScroll():layout.listScroll();
                int count=pending?pendingChanges.size():sourcePage?filteredCandidates().size():filteredEnchantments().size();
                int rows=pending?layout.pendingRows():layout.rows();int scroll=pending?pendingScroll:sourcePage?candidateScroll:enchantScroll;
                if(count>rows&&rail.contains(x,y)) {
                    var thumb=layout.thumb(pending,count,scroll);grabOffset=thumb.contains(x,y)?y-thumb.y():thumb.height()/2.0;
                    draggingPane=pane;scrollAt(mouseY);return true;
                }
            }
            int row=layout.hitRow(x,y,false);
            if(row>=0) {
                if(sourcePage) {
                    var visible=filteredCandidates();int index=candidateScroll+row;
                    if(index<visible.size())selectedCandidate=state.candidates().indexOf(visible.get(index));
                }else {
                    var visible=filteredEnchantments();int index=enchantScroll+row;
                    if(index<visible.size()) {var entry=visible.get(index);selectedEnchant=state.enchantments().indexOf(entry);
                        targetLevel=pendingChanges.getOrDefault(entry.id(),entry.currentLevel());syncLevelBox();}
                }
                clearTextFocus();UpgradeClickSound.play();refreshButtons();return true;
            }
            row=layout.hitRow(x,y,true);
            if(row>=0) {
                var changes=new ArrayList<>(pendingChanges.entrySet());int index=pendingScroll+row;
                if(index<changes.size()) {
                    var change=changes.get(index);
                    if(layout.remove(row).contains(x,y)) {
                        pendingChanges.remove(change.getKey());var selected=selectedEntry();
                        if(selected!=null&&selected.id().equals(change.getKey())){targetLevel=selected.currentLevel();syncLevelBox();}
                    }else selectEnchantment(change.getKey(),change.getValue());
                    clampScrolls();refreshButtons();UpgradeClickSound.play();
                }
                clearTextFocus();return true;
            }
        }
        // Native container input owns equipment/backpack pickup, quick-craft and installed Mouse Tweaks gestures.
        if(!layout.search().contains(x,y)&&!layout.level().contains(x,y))clearTextFocus();
        return super.clickContent(mouseX,mouseY,button);
    }
    private void clearTextFocus(){if(searchBox!=null)searchBox.setFocused(false);if(levelBox!=null)levelBox.setFocused(false);setFocused(null);}
    private void scrollAt(double mouseY) {
        boolean pending=draggingPane==2;var r=pending?layout.pendingScroll():layout.listScroll();
        int count=pending?pendingChanges.size():sourcePage?filteredCandidates().size():filteredEnchantments().size();
        int rows=pending?layout.pendingRows():layout.rows();int previous=pending?pendingScroll:sourcePage?candidateScroll:enchantScroll;
        var thumb=layout.thumb(pending,count,previous);
        int next=(int)Math.round(Math.clamp((mouseY-topPos-r.y()-1-grabOffset)/Math.max(1,r.height()-2-thumb.height()),0.0,1.0)*Math.max(0,count-rows));
        if(pending)pendingScroll=next;else if(sourcePage)candidateScroll=next;else enchantScroll=next;
    }
    @Override protected boolean dragContent(double x,double y,int button,double dx,double dy) {
        if(button==0&&draggingPane!=0){scrollAt(y);return true;}return super.dragContent(x,y,button,dx,dy);
    }
    @Override protected boolean releaseContent(double x,double y,int button) {
        if(button==0&&draggingPane!=0){draggingPane=0;return true;}return super.releaseContent(x,y,button);
    }

    @Override protected boolean scrollContent(double mouseX,double mouseY,double scrollX,double scrollY) {
        double x=mouseX-leftPos,y=mouseY-topPos;int delta=(int)Math.signum(scrollY);
        if(delta!=0&&layout.list().contains(x,y)) {
            if(sourcePage)candidateScroll-=delta;else enchantScroll-=delta;clampScrolls();return true;
        }
        if(delta!=0&&layout.pending().contains(x,y)){pendingScroll-=delta;clampScrolls();return true;}
        return super.scrollContent(mouseX,mouseY,scrollX,scrollY);
    }

    private List<EnchantmentExchangerPayloads.CandidateView> filteredCandidates() {
        String query = searchBox == null ? "" : searchBox.getValue();
        if (query.isBlank()) return state.candidates();
        return state.candidates().stream().filter(value -> PinyinSearch.matches(
                value.stack().getHoverName().getString() + " " + value.searchText(),
                value.searchText(), query)).toList();
    }

    private List<EnchantmentExchangerPayloads.EnchantView> filteredEnchantments() {
        String query = searchBox == null ? "" : searchBox.getValue();
        if (query.isBlank()) return state.enchantments();
        return state.enchantments().stream().filter(value ->
                PinyinSearch.matches(value.name(), value.id(), query)).toList();
    }

    private void selectEnchantment(String id, int level) {
        for (int index = 0; index < state.enchantments().size(); index++) {
            if (!state.enchantments().get(index).id().equals(id)) continue;
            selectedEnchant = index;
            targetLevel = Mth.clamp(level, 0,
                    EnchantmentExchangerBlockEntity.TECHNICAL_MAX_LEVEL);
            syncLevelBox();
            List<EnchantmentExchangerPayloads.EnchantView> visible = filteredEnchantments();
            int visibleIndex = visible.indexOf(state.enchantments().get(index));
            if (visibleIndex >= 0) {
                enchantScroll = Mth.clamp(visibleIndex, 0, Math.max(0, visible.size() - layout.rows()));
            }
            return;
        }
    }

    private EnchantmentExchangerPayloads.EnchantView enchantment(String id) {
        for (EnchantmentExchangerPayloads.EnchantView value : state.enchantments()) {
            if (value.id().equals(id)) return value;
        }
        return null;
    }

    private BatchSummary batchSummary() {
        long totalCost = 0;
        long totalRefund = 0;
        List<MissingPoint> missingPoints = new ArrayList<>();
        for (Map.Entry<String, Integer> change : pendingChanges.entrySet()) {
            EnchantmentExchangerPayloads.EnchantView value = enchantment(change.getKey());
            if (value == null) continue;
            int targetLevel = Mth.clamp(change.getValue(), 0,
                    EnchantmentExchangerBlockEntity.TECHNICAL_MAX_LEVEL);
            long current = EnchantmentPointModel.pointsForLevel(value.currentLevel());
            long target = EnchantmentPointModel.pointsForLevel(targetLevel);
            if (targetLevel > value.currentLevel()) {
                long needed = Math.max(0, target - current);
                totalCost = EnchantmentPointModel.saturatedAdd(totalCost,
                        EnchantmentPointModel.saturatedMultiply(
                                needed, EnchantmentExchangerBlockEntity.XP_PER_POINT));
                if (needed > value.storedPoints()) {
                    missingPoints.add(new MissingPoint(value.name(), needed - value.storedPoints()));
                }
            } else if (targetLevel < value.currentLevel()) {
                long returned = Math.max(0, current - target);
                if (returned > 0) {
                    totalRefund = EnchantmentPointModel.saturatedAdd(totalRefund,
                            Math.max(1, EnchantmentPointModel.saturatedMultiply(returned,
                                    EnchantmentExchangerBlockEntity.XP_PER_POINT) / 4));
                }
            }
        }
        long netCost = totalCost > totalRefund ? totalCost - totalRefund : 0;
        long netRefund = totalRefund > totalCost ? totalRefund - totalCost : 0;
        long availableXp = EnchantmentPointModel.saturatedAdd(
                Math.max(0, state.aeExperience()), Math.max(0, state.playerExperience()));
        long missingXp = netCost > availableXp ? netCost - availableXp : 0;
        return new BatchSummary(netCost, netRefund, List.copyOf(missingPoints), missingXp);
    }

    private String missingText(BatchSummary summary) {
        List<String> values = new ArrayList<>();
        if (!summary.missingPoints().isEmpty()) {
            MissingPoint first = summary.missingPoints().getFirst();
            String point = Component.translatable(
                    "gui.recursivecraft.enchantment_exchanger.missing_points",
                    first.name(), compact(first.amount())).getString();
            if (summary.missingPoints().size() > 1) {
                point += Component.translatable(
                        "gui.recursivecraft.enchantment_exchanger.missing_more",
                        summary.missingPoints().size() - 1).getString();
            }
            values.add(point);
        }
        if (summary.missingXp() > 0) {
            values.add(Component.translatable(
                    "gui.recursivecraft.enchantment_exchanger.missing_xp",
                    compact(summary.missingXp())).getString());
        }
        return Component.translatable("gui.recursivecraft.enchantment_exchanger.missing",
                String.join(" · ", values)).getString();
    }

    private int parseTargetLevel() {
        if (levelBox == null || levelBox.getValue().isBlank()) return Math.max(0, targetLevel);
        try {
            return Mth.clamp(Integer.parseInt(levelBox.getValue()), 0,
                    EnchantmentExchangerBlockEntity.TECHNICAL_MAX_LEVEL);
        } catch (NumberFormatException ignored) {
            return Math.max(0, targetLevel);
        }
    }

    private void syncLevelBox() {
        if (levelBox == null) return;
        String value = Integer.toString(Mth.clamp(targetLevel, 0,
                EnchantmentExchangerBlockEntity.TECHNICAL_MAX_LEVEL));
        if (!levelBox.getValue().equals(value)) {
            syncingLevel = true;
            try {
                levelBox.setValue(value);
            } finally {
                syncingLevel = false;
            }
        }
    }

    private void renderExperiencePie(GuiGraphics g,int x,int y) {
        EnchantmentExchangerUi.experience(g,layout,x,y,state.aeExperience(),state.playerExperience());
    }
    private void renderExperienceTooltip(GuiGraphics g,int mouseX,int mouseY) {
        if(!layout.experience().contains(mouseX-leftPos,mouseY-topPos))return;
        long ae=Math.max(0,state.aeExperience()),player=Math.max(0,state.playerExperience());
        g.renderTooltip(font,List.of(Component.translatable("gui.recursivecraft.enchantment_exchanger.xp_ae",compact(ae)),
                Component.translatable("gui.recursivecraft.enchantment_exchanger.xp_player",compact(player)),
                Component.translatable("gui.recursivecraft.enchantment_exchanger.xp_total",compact(EnchantmentPointModel.saturatedAdd(ae,player)))),Optional.empty(),mouseX,mouseY);
    }

    private static int approximateLevels(long experience) {
        if (experience <= 0) return 0;
        int low = 0;
        int high = 1_500_000_000;
        while (low < high) {
            int middle = low + (high - low + 1) / 2;
            if (totalExperienceForLevel(middle) <= experience) low = middle;
            else high = middle - 1;
        }
        return low;
    }

    private static double totalExperienceForLevel(int level) {
        if (level <= 16) return (double) level * level + 6.0 * level;
        if (level <= 31) return 2.5 * level * level - 40.5 * level + 360.0;
        return 4.5 * level * level - 162.5 * level + 2220.0;
    }

    private EnchantmentExchangerPayloads.EnchantView selectedEntry() {
        return selectedEnchant >= 0 && selectedEnchant < state.enchantments().size()
                ? state.enchantments().get(selectedEnchant) : null;
    }

    private record MissingPoint(String name, long amount) { }
    private record BatchSummary(
            long netCost, long netRefund, List<MissingPoint> missingPoints, long missingXp) {
        private boolean affordable() { return missingPoints.isEmpty() && missingXp <= 0; }
    }

    @Override protected void renderLabels(GuiGraphics g,int mouseX,int mouseY) {
        long total=EnchantmentPointModel.saturatedAdd(Math.max(0,state.aeExperience()),Math.max(0,state.playerExperience()));
        String xp="XP "+compact(total);int xpWidth=font.width(xp);
        g.drawString(font,clipped(title.getString(),layout.width()-xpWidth-52),30,9,TEXT,false);
        g.drawString(font,xp,layout.width()-xpWidth-18,9,MUTED,false);
        g.fill(layout.width()-12,11,layout.width()-8,15,state.online()?GREEN:RED);
    }

    private String clipped(String value, int width) { return font.plainSubstrByWidth(value, width); }
    private static String compact(long value) {
        if (value >= 1_000_000_000L) return String.format(Locale.ROOT, "%.1fG", value / 1_000_000_000F);
        if (value >= 1_000_000L) return String.format(Locale.ROOT, "%.1fM", value / 1_000_000F);
        if (value >= 1_000L) return String.format(Locale.ROOT, "%.1fK", value / 1_000F);
        return Long.toString(value);
    }




}
