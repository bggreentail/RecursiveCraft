package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/** Compact sidebar; the original detector's candidate and search model is shared. */
public final class DetectorUpgradePanel extends TerminalSidecarPanel {
    public static final int HEIGHT = 318, SEARCH_Y = 100, CANDIDATE_Y = 130, SELECTED_Y = 228, ROWS = 4;
    public static final int RANGE_Y = 82;
    final DetectorTargetModel model;
    private final CompactUpgradeEditBox search;
    private final CompactUpgradeEditBox rangeBox;
    private DetectorColorPicker picker;
    private boolean rangeDragging;

    private DetectorUpgradePanel(AbstractContainerScreen<?> screen, ItemStack stack) {
        super(screen, "detector", HEIGHT);
        model = new DetectorTargetModel(InteractionHand.MAIN_HAND, stack, ROWS, ROWS);
        search = new CompactUpgradeEditBox(152, 10, Component.literal("搜索"));
        search.setPosition(12,SEARCH_Y+4);
        search.setHint(Component.literal("搜索"));
        search.setResponder(query -> { model.query = query; model.candidateScroll = model.selectedScroll = 0; model.rebuildFilters(); });
        rangeBox = new CompactUpgradeEditBox(34, 10, Component.literal("半径"));
        rangeBox.setPosition(132, RANGE_Y - 3);
        rangeBox.setFilter(value -> value.matches("[0-9]*"));
        rangeBox.setMaxLength(3);
        rangeBox.setValue(Integer.toString(model.range));
    }
    static void attach(Screen screen, ItemStack stack) {
        if (screen instanceof AbstractContainerScreen<?> container && screen instanceof NativeSmeltingTerminal)
            new DetectorUpgradePanel(container, stack).show();
    }
    @Override void draw(GuiGraphics g, int mx, int my, float partial) {
        if(picker!=null){picker.draw(g,mx,my,partial);return;}
        toggle(g, "启用探测", 38, model.enabled, mx, my);
        text(g, "探测半径", 8, 64);
        AeUpgradeStyle.inset(g,8,RANGE_Y,114,5,false);
        int thumb=AeScaleSlider.thumb(8,114,(model.range-dev.recursivecraft.content.DetectorSettings.MIN_RANGE)/(double)
                (dev.recursivecraft.content.DetectorSettings.MAX_RANGE-dev.recursivecraft.content.DetectorSettings.MIN_RANGE));
        g.fill(9,RANGE_Y+1,thumb+AeUi.SLIDER_KNOB_WIDTH/2,RANGE_Y+4,AeUpgradeStyle.ACCENT);
        AeUi.sliderKnob(g,thumb,AeScaleSlider.knobY(RANGE_Y,5),rangeDragging||hit(mx,my,8,RANGE_Y-5,114,15),true);
        if (!rangeBox.isFocused() && !rangeBox.getValue().equals(Integer.toString(model.range)))
            rangeBox.setValue(Integer.toString(model.range));
        AeUpgradeStyle.inset(g,128,RANGE_Y-7,40,18,rangeBox.isFocused());
        rangeBox.render(g,mx,my,partial);
        AeUpgradeStyle.inset(g, 8, SEARCH_Y, 160, 14, search.isFocused());
        search.render(g, mx, my, partial);
        text(g, "可选目标", 8, CANDIDATE_Y-12);
        text(g, "已选目标 · " + model.selected.size() + "/64", 8, SELECTED_Y-12);
        drawList(g, mx, my, false, CANDIDATE_Y, ROWS);
        drawList(g, mx, my, true, SELECTED_Y, ROWS);
    }
    private void drawList(GuiGraphics g, int mx, int my, boolean chosen, int y, int rows) {
        var font = Minecraft.getInstance().font;
        AeUi.wellFrame(g, 8, y, 160, rows*18+2);
        int scroll = chosen ? model.selectedScroll : model.candidateScroll;
        int total = chosen ? model.filteredSelected().size() : model.filtered().size();
        for (int row=0; row<rows && scroll+row<total; row++) {
            String key = chosen ? model.filteredSelected().get(scroll+row) : model.filtered().get(scroll+row).key();
            var target = model.find(key);
            int top = y+1+row*18;
            boolean selected = model.selected.containsKey(key);
            if (hit(mx, my, 9, top, 155, 18)) g.fill(9, top, 165, top+18, AeUi.FACE);
            if (target != null) g.renderItem(target.icon(), 10, top+1);
            text(g, font.plainSubstrByWidth(target == null ? key : target.name(), chosen ? 85 : 118), 29, top+5);
            if (chosen) AeUi.toggle(g, 122, top+3, !model.disabled.contains(key), hit(mx,my,120,top,27,18));
            if (selected) {
                g.fill(151, top+4, 161, top+14, AeUi.EDGE);
                g.fill(152, top+5, 160, top+13, 0xff000000 | model.selected.get(key));
            }
            if (hit(mx,my,9,top,155,18)) g.renderTooltip(font, Component.literal((target == null ? key : target.name()+" · "+target.id())
                    + (chosen ? " · 开关单独启停；色块调色；点击名称移除" : selected ? " · 点击移除" : " · 点击加入")), mx, my);
        }
        AeUi.wellScrollbar(g, 8, y, 160, rows*18+2, rows, scroll, total);
    }
    @Override void click(double x, double y, int button) {
        if(picker!=null){picker.click(x,y,button);return;}
        boolean searchHit = hit(x,y,8,SEARCH_Y,160,14);
        boolean rangeHit = hit(x,y,128,RANGE_Y-7,40,18);
        if (rangeBox.isFocused() && !rangeHit) commitRange();
        rangeBox.setFocused(rangeHit);
        if (rangeHit) { rangeBox.mouseClicked(x,y,button); return; }
        search.setFocused(searchHit);
        if (searchHit) { search.mouseClicked(x,y,button); return; }
        if (button==0 && hit(x,y,8,RANGE_Y-5,114,15)) { rangeDragging=true;setRange(x);return; }
        if (button == 0 && hit(x,y,134,38,34,24)) {
            model.enabled = !model.enabled; model.sync(); UpgradeClickSound.play(); return;
        }
        boolean chosen = hit(x,y,9,SELECTED_Y+1,155,ROWS*18);
        if (!chosen && !hit(x,y,9,CANDIDATE_Y+1,155,ROWS*18)) return;
        if (button != 0 && !(chosen && button == 1)) return;
        int row = (int)(y-(chosen ? SELECTED_Y : CANDIDATE_Y)-1)/18;
        int index = row + (chosen ? model.selectedScroll : model.candidateScroll);
        int count = chosen ? model.filteredSelected().size() : model.filtered().size();
        if (row<0 || row>=ROWS || index>=count) return;
        String key = chosen ? model.filteredSelected().get(index) : model.filtered().get(index).key();
        if (chosen && button == 0 && x >= 120 && x < 147) {
            if (!model.disabled.remove(key)) model.disabled.add(key);
            model.sync(); UpgradeClickSound.play(); return;
        }
        int top = (chosen ? SELECTED_Y : CANDIDATE_Y) + 1 + row * 18;
        if (button == 0 && model.selected.containsKey(key) && hit(x,y,151,top+4,10,10)) {
            var target=model.find(key);
            picker=new DetectorColorPicker(target==null?key:target.name(),model.selected.get(key),color->{
                model.selected.put(key,color);model.sync();picker=null;
            },()->picker=null);
            UpgradeClickSound.play();return;
        }
        // Only the icon/name lane changes membership. Keep right-click colour cycling.
        if (button == 0 && x >= (chosen ? 120 : 151)) return;
        if (chosen && button == 1) model.selected.put(key, DetectorColorPalette.next(model.selected.get(key)));
        else if (model.selected.containsKey(key)) model.selected.remove(key);
        else if (model.selected.size()<64) model.selected.put(key, model.find(key).entity()?0x55ffff:0xffaa00);
        model.rebuildFilters(); model.sync(); UpgradeClickSound.play();
    }
    @Override void scroll(double x, double y, double delta) {
        if(picker!=null)return;
        if(hit(x,y,8,CANDIDATE_Y,160,ROWS*18+2)) model.candidateScroll = Math.clamp(model.candidateScroll-(int)Math.signum(delta),0,Math.max(0,model.filtered().size()-ROWS));
        if(hit(x,y,8,SELECTED_Y,160,74)) model.selectedScroll = Math.clamp(model.selectedScroll-(int)Math.signum(delta),0,Math.max(0,model.filteredSelected().size()-ROWS));
    }
    @Override void blur() { rangeDragging=false;search.setFocused(false);if(rangeBox.isFocused())commitRange();if(picker!=null)picker.blur(); }
    @Override boolean key(int key,int scan,int mods) { if(picker!=null)return picker.key(key,scan,mods);if(rangeBox.isFocused()){if(key==257||key==335||key==256)commitRange();else rangeBox.keyPressed(key,scan,mods);return true;}if (key==256 || !search.isFocused()) return false; search.keyPressed(key,scan,mods); return true; }
    @Override boolean character(char ch,int mods) { if(picker!=null)return picker.character(ch,mods);if(rangeBox.isFocused())return rangeBox.charTyped(ch,mods);return search.isFocused() && search.charTyped(ch,mods); }
    private void commitRange() {
        rangeBox.setFocused(false);
        try { model.range=dev.recursivecraft.content.DetectorSettings.clampRange(Integer.parseInt(rangeBox.getValue())); }
        catch(NumberFormatException ignored) { }
        rangeBox.setValue(Integer.toString(model.range));
        model.sync();
    }
    private void setRange(double x) {
        int value=dev.recursivecraft.content.DetectorSettings.clampRange((int)Math.round(
                dev.recursivecraft.content.DetectorSettings.MIN_RANGE+AeScaleSlider.ratio(x,8,114)
                        *(dev.recursivecraft.content.DetectorSettings.MAX_RANGE-dev.recursivecraft.content.DetectorSettings.MIN_RANGE)));
        if(value!=model.range){model.range=value;rangeBox.setValue(Integer.toString(value));model.sync();}
    }
    @Override boolean drag(double x,double y,int button){if(rangeDragging&&button==0){setRange(x);return true;}return picker!=null&&button==0&&picker.drag(x,y);}
    @Override boolean release(double x,double y,int button){if(rangeDragging){rangeDragging=false;return true;}return picker!=null&&picker.release();}
}
