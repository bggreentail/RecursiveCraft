package dev.recursivecraft.client;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import dev.recursivecraft.network.ReplenishmentPayloads;
import net.neoforged.neoforge.network.PacketDistributor;

/** Requester-style virtual targets beside the real AE Menu/Slot inventory. */
public final class ReplenishmentUpgradePanel extends TerminalSidecarPanel {
    private CompoundTag snapshot;
    private final EditBox amount,lowWater;
    private final ReplenishmentEdits<Draft> edits=new ReplenishmentEdits<>();
    private int selected,scroll,supplyScroll,poll,pendingCancel=-1;
    private final java.util.LinkedHashSet<Integer> deleting=new java.util.LinkedHashSet<>();
    private boolean picker,scrollingSupply;
    private long pendingRevision,pendingReceipt,noticeUntil;
    private boolean openingPlan;
    private boolean scrolling;
    private double scrollGrab;
    private String notice="";
    private static int returnSlot=-1;
    private static final java.util.concurrent.atomic.AtomicLong RECEIPTS=new java.util.concurrent.atomic.AtomicLong();
    private static final List<ReplenishmentUpgradePanel> draining=new ArrayList<>();
    private static ReplenishmentUpgradePanel guideReturn;
    private record Draft(ItemStack sample,String target,boolean enabled,int destination,String low) {}
    private ReplenishmentUpgradePanel(AbstractContainerScreen<?> screen,CompoundTag snapshot) {
        super(screen,"replenishment",ReplenishmentLayout.WIDTH,ReplenishmentLayout.HEIGHT);this.snapshot=snapshot;
        shell.replenishment = true;
        shell.headerActionsWidth=ReplenishmentLayout.WIDTH-19-ReplenishmentLayout.help().x();
        amount=new CompactUpgradeEditBox(ReplenishmentLayout.field(0).w()-8,9,Component.empty());amount.setMaxLength(4);amount.setFilter(v->v.matches("\\d{0,4}"));
        lowWater=new CompactUpgradeEditBox(ReplenishmentLayout.current(0).w()-8,9,Component.empty());lowWater.setMaxLength(4);lowWater.setFilter(v->v.matches("\\d{0,4}"));
        if(returnSlot>=0){selected=Math.min(returnSlot,Math.max(0,snapshot.getInt("capacity")-1));scroll=Math.max(0,selected-(ReplenishmentLayout.ROWS-1));returnSlot=-1;}
        load();
    }
    private static ReplenishmentUpgradePanel current(){return active instanceof ReplenishmentUpgradePanel p?p:null;}
    public static void receive(CompoundTag data) {
        if(data.contains("return_slot",Tag.TAG_INT)) {
            returnSlot=data.getInt("return_slot");NetworkLinkerUpgradeClient.afterJeiTransfer("replenishment");return;
        }
        var screen=Minecraft.getInstance().screen;var p=current();
        if(data.getLong("receipt")>0){
            long receipt=data.getLong("receipt");
            if(p==null||p.pendingReceipt!=receipt)p=draining.stream().filter(old->old.pendingReceipt==receipt).findFirst().orElse(null);
        }
        if(p!=null && (p.screen==screen || draining.contains(p))){
            if(data.getBoolean("retry")){p.edits.retry();p.pendingCancel=-1;return;}
            if(data.hasUUID("network") && p.snapshot.hasUUID("network") && !data.getUUID("network").equals(p.snapshot.getUUID("network"))){
                p.edits.rejected();p.snapshot.putBoolean("frozen",true);p.notice("来源网络已变化，未提交");draining.remove(p);return;
            }
            p.snapshot=data;String message=data.getString("notice");if(!message.isEmpty())p.notice(message);
            if(p.edits.pending()>=0){
                var row=p.at(p.edits.pending());var sent=p.edits.sent();
                if(p.pendingCancel>=0){
                    if(row==null||!message.isEmpty()){p.deleting.remove(p.pendingCancel);p.pendingCancel=-1;p.edits.accepted();}
                }else if(row!=null && row.getLong("revision")>p.pendingRevision && sent!=null && p.matches(row,sent.value()))p.edits.accepted();
                else if(!message.isEmpty() || data.getBoolean("frozen"))p.edits.rejected();
            }
            p.load();return;
        }
        if(screen instanceof AbstractContainerScreen<?> c && screen instanceof NativeSmeltingTerminal && NetworkLinkerUpgradeClient.acceptFeature(screen,"replenishment"))new ReplenishmentUpgradePanel(c,data).show();
    }
    static void tickCurrent(){
        var mc=Minecraft.getInstance();if(mc.player==null){guideReturn=null;returnSlot=-1;draining.clear();return;}
        if(guideReturn!=null){if(mc.screen==guideReturn.screen){var previous=guideReturn;guideReturn=null;previous.show();}
            else if(!(mc.screen instanceof guideme.internal.screen.GuideScreen))guideReturn=null;}
        if(!draining.isEmpty()){
            var old=draining.getFirst();
            if(old.snapshot.getBoolean("frozen")){draining.removeFirst();return;}
            if(old.edits.pending()>=0)return;
            if(!old.deleting.isEmpty()){old.cancelNext();return;}
            int next=old.edits.next(net.minecraft.Util.getMillis());
            if(next>=0){old.submit("save",next);return;}
            draining.removeFirst();
        }
        var p=current();if(p==null||p.screen!=mc.screen)return;
        if(++p.poll>=20){p.poll=0;var t=new CompoundTag();t.putString("action","snapshot");send(t);}
        if(p.snapshot.getBoolean("frozen"))return;
        if(!p.deleting.isEmpty() && p.edits.pending()<0){p.cancelNext();p.load();return;}
        int next=p.edits.next(net.minecraft.Util.getMillis());if(next>=0)p.submit(p.edits.planning()==next?"plan":"save",next);
    }
    private static boolean supply(int slot){return slot>=ReplenishmentLayout.SUPPLY_OFFSET;}
    private CompoundTag at(int slot){for(Tag entry:snapshot.getList(supply(slot)?"supplies":"rules",Tag.TAG_COMPOUND)){var r=(CompoundTag)entry;if(r.getInt("slot")==slot%64)return r;}return null;}
    private ReplenishmentLayout.Box field(){return supply(selected)?ReplenishmentLayout.supplyField(selected%64-supplyScroll):ReplenishmentLayout.field(selected-scroll);}
    private ItemStack savedItem(CompoundTag row){return row==null?ItemStack.EMPTY:ItemStack.parseOptional(Minecraft.getInstance().player.registryAccess(),row.getCompound("sample"));}
    private Draft draft(int slot){var edit=edits.get(slot);if(edit!=null)return edit.value();var r=at(slot);return new Draft(savedItem(r),r==null?"64":""+r.getInt("target"),r==null||r.getBoolean("enabled"),r==null?-1:r.getInt("destination"),r==null?"16":""+(r.contains("low")?r.getInt("low"):r.getInt("target")));}
    private boolean matches(CompoundTag row,Draft sent){return ItemStack.isSameItemSameComponents(savedItem(row),sent.sample())&&row.getInt("target")==ReplenishmentLayout.target(sent.target())&&row.getBoolean("enabled")==sent.enabled()&&(supply(edits.pending())?row.getInt("destination")==sent.destination():row.getInt("low")==ReplenishmentLayout.low(sent.low(),ReplenishmentLayout.target(sent.target())));}
    private void load(){
        var field=field();amount.setX(field.x()+4);amount.setY(ReplenishmentLayout.textY(field));
        String value=draft(selected).target();if(!amount.getValue().equals(value))amount.setValue(value);
        var low=ReplenishmentLayout.current(supply(selected)?0:selected-scroll);lowWater.setX(low.x()+4);lowWater.setY(ReplenishmentLayout.textY(low));String threshold=draft(selected).low();if(!lowWater.getValue().equals(threshold))lowWater.setValue(threshold);
    }
    private void edit(Draft value){edits.put(selected,value,net.minecraft.Util.getMillis());load();}
    // Preserve the seven original marker coordinates so carried stacks and JEI drops
    // use exactly the same handlers with the editor folded away from the inventory.
    private void drawRail(GuiGraphics g, int mx, int my) {
        text(g, "请求器", 8, 38);
        text(g, picker ? "选槽" : "供货", 8, 158);
        int visible = picker ? ReplenishmentLayout.ROWS : ReplenishmentLayout.DROP_ROWS;
        for (int i = 0; i < visible; i++) {
            int slot = dropSlot(i);
            var cell = i < ReplenishmentLayout.ROWS ? ReplenishmentLayout.item(i)
                    : ReplenishmentLayout.supplyItem(i - ReplenishmentLayout.ROWS);
            text(g, Integer.toString(slot % 64 + 1), 10, ReplenishmentLayout.textY(cell));
            AeUi.textFieldFrame(g, cell.x(), cell.y(), cell.w(), cell.h(), slot == selected);
            var sample = draft(slot).sample();
            if (sample.isEmpty() || deleting.contains(slot)) continue;
            g.renderItem(sample, cell.x()+2, cell.y()+2);
            if (cell.contains(mx,my)) g.renderTooltip(Minecraft.getInstance().font, sample, mx, my);
        }
    }

    @Override void draw(GuiGraphics g,int mx,int my,float partial){
        if (shell.overlay()) {
            var fold = ReplenishmentLayout.foldButton(shell.folded);
            ProjectionUi.drawButton(g, fold.x(), fold.y(), fold.w(), fold.h(),
                    shell.folded ? "展开" : "收起", fold.contains(mx,my), true);
            if (shell.folded) { drawRail(g, mx, my); return; }
        }
        var rows=new ReplenishmentUi.Row[ReplenishmentLayout.ROWS];boolean frozen=snapshot.getBoolean("frozen");
        for(int i=0;i<ReplenishmentLayout.ROWS;i++){int slot=i+scroll;var d=draft(slot);var r=at(slot);int target=ReplenishmentLayout.target(d.target());
            rows[i]=new ReplenishmentUi.Row(slot<snapshot.getInt("capacity")&&!d.sample().isEmpty()&&!deleting.contains(slot),d.enabled(),d.low(),d.target(),r==null||target<=0?0:Math.min(1,(double)r.getInt("current")/target));}
        var selectedRule=at(selected);String status=snapshot.getBoolean("unavailable")?"网络不可用":frozen?"待核对":selectedRule==null?"":state(selectedRule.getString("state"));
        if(edits.get(selected)!=null)status=edits.pending()==selected?"正在保存":"待提交";
        if(net.minecraft.Util.getMillis()<noticeUntil)status=notice;
        ReplenishmentUi.draw(g,mx,my,supply(selected)?-1:selected-scroll,lowWater.isFocused(),amount.isFocused(),rows,!frozen,status,snapshot.getInt("capacity"),scroll);
        for(int i=0;i<ReplenishmentLayout.ROWS;i++){var d=draft(i+scroll);if(!rows[i].occupied())continue;var r=ReplenishmentLayout.item(i);g.renderItem(d.sample(),r.x()+2,r.y()+2);
            if(r.contains(mx,my))g.renderTooltip(Minecraft.getInstance().font,d.sample(),mx,my);
            if(ReplenishmentLayout.plan(i).contains(mx,my)){var saved=at(i+scroll);g.renderTooltip(Minecraft.getInstance().font,Component.literal(saved==null||saved.getString("recipe").isEmpty()?"选择默认配方后点“存”，返回补货":saved.getString("recipe")),mx,my);}
            if(ReplenishmentLayout.current(i).contains(mx,my)){var saved=at(i+scroll);g.renderTooltip(Minecraft.getInstance().font,Component.literal(saved==null?"网络现货待核实":"网络现货 "+saved.getInt("current")+" · 合成在途 "+saved.getInt("in_flight")+" · 缺少数量 "+saved.getInt("uncovered")),mx,my);}
        }
        var suppliers=new SupplyUi.Row[ReplenishmentLayout.SUPPLY_ROWS];
        for(int i=0;i<suppliers.length;i++){int slot=64+supplyScroll+i;var d=draft(slot);var saved=at(slot);int current=saved==null?0:saved.getInt("current"),target=ReplenishmentLayout.target(d.target());
            suppliers[i]=new SupplyUi.Row(!d.sample().isEmpty()&&!deleting.contains(slot),d.enabled(),""+current,d.target(),d.destination(),target<=0?0:(double)current/target);
        }
        SupplyUi.draw(g,mx,my,supply(selected)?selected%64-supplyScroll:-1,amount.isFocused(),suppliers,!frozen,supplyScroll,picker,draft(selected).destination());
        if(picker){for(int i=0;i<36;i++){var cell=ReplenishmentLayout.pickerSlot(i);var item=Minecraft.getInstance().player.getInventory().items.get(i);g.renderItem(item,cell.x()+2,cell.y()+2);if(cell.contains(mx,my))g.renderTooltip(Minecraft.getInstance().font,Component.literal((i<9?"快捷栏 "+(i+1):"背包 "+(i-8))+" · "+(item.isEmpty()?"空槽":item.getHoverName().getString())),mx,my);}}
        else for(int i=0;i<suppliers.length;i++){if(!suppliers[i].occupied())continue;var cell=ReplenishmentLayout.supplyItem(i);var d=draft(64+supplyScroll+i);g.renderItem(d.sample(),cell.x()+2,cell.y()+2);if(cell.contains(mx,my))g.renderTooltip(Minecraft.getInstance().font,d.sample(),mx,my);if(ReplenishmentLayout.supplyDestination(i).contains(mx,my))g.renderTooltip(Minecraft.getInstance().font,Component.literal(d.destination()<0?"选择背包槽位":(d.destination()<9?"快捷栏 "+(d.destination()+1):"背包 "+(d.destination()-8))+" · 点击重新选择"),mx,my);}
        if(!picker&&!draft(selected).sample().isEmpty() && !deleting.contains(selected)){amount.setEditable(!frozen);amount.render(g,mx,my,partial);if(!supply(selected)){lowWater.setEditable(!frozen);lowWater.render(g,mx,my,partial);}}
        if(ReplenishmentLayout.status().contains(mx,my)&&!status.isEmpty())g.renderTooltip(Minecraft.getInstance().font,Component.literal(status),mx,my);
    }
    private static String state(String value){return switch(value){
        case "waiting_destination"->"待选择背包槽位";case "destination_blocked"->"目标槽位被其他物品占用";case "waiting_stock"->"等待网络现货";case "supplying"->"正在供货";case "paused"->"已暂停";case "crafting"->"正在合成";case "planning"->"正在规划";case "waiting_recipe"->"待选择默认配方";
        case "waiting_low_water"->"等待低于最低水位线";case "waiting_craft"->"等待合成";case "returning"->"产物等待回到网络";case "network_unavailable"->"网络不可用";case "reconcile"->"待管理员核对";case "monitoring"->"库存充足";
        default->dev.recursivecraft.runtime.CraftingStorageNotice.component(value).getString();
    };}
    private void notice(String text){notice=text;noticeUntil=net.minecraft.Util.getMillis()+5000;}
    @Override void click(double x,double y,int button){
        if(button!=0&&button!=1)return;
        if (button == 0 && shell.overlay() && ReplenishmentLayout.foldButton(shell.folded).contains(x,y)) {
            blur();
            shell.folded = !shell.folded;
            UpgradeClickSound.play();
            return;
        }
        if(button==1){int marker=ReplenishmentLayout.deleteMarkerAt(button,picker,x,y);if(marker>=0){blur();selected=dropSlot(marker);picker=false;load();delete();}return;}
        blur();if(ReplenishmentLayout.help().contains(x,y)){guide();return;}
        if(picker&&y>=148){if(ReplenishmentLayout.pickerBack().contains(x,y)){picker=false;UpgradeClickSound.play();return;}int index=ReplenishmentLayout.pickerAt(x,y);if(index>=0&&!snapshot.getBoolean("frozen")){var d=draft(selected);edit(new Draft(d.sample(),d.target(),d.enabled(),index,d.low()));picker=false;UpgradeClickSound.play();}return;}
        for(boolean lower:new boolean[]{false,true}){
            var rail=lower?ReplenishmentLayout.supplyScrollbar():ReplenishmentLayout.scrollbar();if(rail.contains(x,y)){
                var thumb=lower?ReplenishmentLayout.supplyThumb(64,supplyScroll):ReplenishmentLayout.thumb(64,scroll);scrollGrab=thumb.contains(x,y)?y-thumb.y():thumb.h()/2.0;scrolling=true;scrollingSupply=lower;scrollTo(lower?ReplenishmentLayout.supplyScrollAt(64,y,scrollGrab):ReplenishmentLayout.scrollAt(64,y,scrollGrab),lower);UpgradeClickSound.play();return;
            }
        }
        int row=ReplenishmentLayout.rowAt(x,y);boolean lower=false;
        if(row<0){row=ReplenishmentLayout.supplyRowAt(x,y);lower=true;}if(row<0)return;
        selected=lower?64+supplyScroll+row:scroll+row;picker=false;load();var d=draft(selected);UpgradeClickSound.play();if(snapshot.getBoolean("frozen"))return;
        var item=lower?ReplenishmentLayout.supplyItem(row):ReplenishmentLayout.item(row);
        if(item.contains(x,y)&&!screen.getMenu().getCarried().isEmpty()){marker(selected,screen.getMenu().getCarried());return;}
        if (shell.compactRail()) return;
        if(d.sample().isEmpty()||deleting.contains(selected))return;
        if(!lower&&ReplenishmentLayout.current(row).contains(x,y)){lowWater.setFocused(true);lowWater.mouseClicked(x,y,button);return;}
        if(field().contains(x,y)){amount.setFocused(true);amount.mouseClicked(x,y,button);return;}
        var toggle=new ReplenishmentLayout.Box(8,item.y()+4,23,12);if(toggle.contains(x,y)){edit(new Draft(d.sample(),d.target(),!d.enabled(),d.destination(),d.low()));return;}
        if(lower&&ReplenishmentLayout.supplyDestination(row).contains(x,y)){picker=true;return;}
        if(!lower&&ReplenishmentLayout.plan(row).contains(x,y))edits.plan(selected);
    }
    private void submit(String action,int slot){
        var d=draft(slot);int target=ReplenishmentLayout.target(d.target());
        if(d.sample().isEmpty()||target<1||supply(slot)&&target>Math.min(64,d.sample().getMaxStackSize())){edits.invalid(slot);notice(supply(slot)?"供货量不能超过物品堆叠上限":"目标量需为 1–4096");return;}
        int low=ReplenishmentLayout.low(d.low(),target);if(!supply(slot)&&low<0){edits.invalid(slot);notice("最低水位线需为 0–目标量");return;}
        var t=intent(supply(slot)?"supply_save":action,slot);t.put("sample",d.sample().copyWithCount(1).save(Minecraft.getInstance().player.registryAccess()));t.putInt("slot",slot%64);t.putInt("destination",d.destination());t.putInt("low",low);t.putInt("target",target);t.putBoolean("enabled",d.enabled());
        if(action.equals("plan")){
            openingPlan=true;edits.planned(slot);RecursiveCraftClient.expectModTerminalOpen();
        }else{var rule=at(slot);pendingRevision=rule==null?0:rule.getLong("revision");edits.sending(slot);pendingReceipt=RECEIPTS.incrementAndGet();t.putLong("receipt",pendingReceipt);}
        send(t);
    }
    private CompoundTag intent(String action,int slot){var t=new CompoundTag();t.putString("action",action);if(snapshot.hasUUID("network"))t.putUUID("network",snapshot.getUUID("network"));var r=at(slot);if(r!=null){t.putUUID("rule",r.getUUID("id"));t.putLong("revision",r.getLong("revision"));}return t;}
    private void delete(){if(snapshot.getBoolean("frozen"))return;blur();int slot=selected;edits.remove(slot);if(at(slot)!=null||edits.pending()==slot)deleting.add(slot);load();UpgradeClickSound.play();}
    private void cancelNext(){int slot=deleting.getFirst();if(at(slot)==null){deleting.remove(slot);return;}var t=intent(supply(slot)?"supply_cancel":"cancel",slot);pendingCancel=slot;edits.sending(slot);pendingReceipt=RECEIPTS.incrementAndGet();t.putLong("receipt",pendingReceipt);send(t);}
    private static void send(CompoundTag t){PacketDistributor.sendToServer(new ReplenishmentPayloads.Action(t));}
    private void marker(int slot,ItemStack item){if(deleting.contains(slot))return;blur();selected=slot;picker=false;var old=draft(slot);String target=supply(slot)?""+Math.min(Math.max(1,ReplenishmentLayout.target(old.target())),Math.min(64,item.getMaxStackSize())):old.target();edit(new Draft(item.copyWithCount(1),target,true,old.destination(),old.low()));}
    private int dropSlot(int visible){return visible<ReplenishmentLayout.ROWS?visible+scroll:64+visible-ReplenishmentLayout.ROWS+supplyScroll;}
    public static Rect2i dropArea(Screen owner,int visible){var p=current();if(p==null||p.screen!=owner||p.snapshot.getBoolean("frozen")||visible<0||visible>=ReplenishmentLayout.DROP_ROWS||p.picker&&visible>=ReplenishmentLayout.ROWS)return null;var r=visible<ReplenishmentLayout.ROWS?ReplenishmentLayout.item(visible):ReplenishmentLayout.supplyItem(visible-ReplenishmentLayout.ROWS);return p.shell.rect(r.x(),r.y(),r.w(),r.h());}
    public static void drop(Screen owner,int visible,ItemStack item){var p=current();if(dropArea(owner,visible)!=null&&!item.isEmpty())p.marker(p.dropSlot(visible),item);}
    @Override boolean drag(double x,double y,int button){
        if(button==0&&scrolling){scrollTo(scrollingSupply?ReplenishmentLayout.supplyScrollAt(64,y,scrollGrab):ReplenishmentLayout.scrollAt(64,y,scrollGrab),scrollingSupply);return true;}
        if(button==0&&!screen.getMenu().getCarried().isEmpty()&&!snapshot.getBoolean("frozen")){for(int i=0;i<ReplenishmentLayout.DROP_ROWS;i++){var cell=i<ReplenishmentLayout.ROWS?ReplenishmentLayout.item(i):ReplenishmentLayout.supplyItem(i-ReplenishmentLayout.ROWS);if((!picker||i<ReplenishmentLayout.ROWS)&&cell.contains(x,y)){marker(dropSlot(i),screen.getMenu().getCarried());return true;}}}return false;
    }
    @Override boolean release(double x,double y,int button){if(button==0&&scrolling){scrolling=false;return true;}return false;}
    private void scrollTo(int next,boolean lower){blur();picker=false;if(lower){supplyScroll=Math.clamp(next,0,64-ReplenishmentLayout.SUPPLY_ROWS);if(supply(selected))selected=64+Math.clamp(selected%64,supplyScroll,supplyScroll+ReplenishmentLayout.SUPPLY_ROWS-1);}else{scroll=Math.clamp(next,0,64-ReplenishmentLayout.ROWS);if(!supply(selected))selected=Math.clamp(selected,scroll,scroll+ReplenishmentLayout.ROWS-1);}load();}
    @Override void scroll(double x,double y,double delta){if(scrolling)return;if(ReplenishmentLayout.rowAt(x,y)>=0||ReplenishmentLayout.scrollbar().contains(x,y))scrollTo(scroll-(int)Math.signum(delta),false);else if(!picker&&(ReplenishmentLayout.supplyRowAt(x,y)>=0||ReplenishmentLayout.supplyScrollbar().contains(x,y)))scrollTo(supplyScroll-(int)Math.signum(delta),true);}
    @Override void blur(){if(amount.isFocused()||lowWater.isFocused())edits.expedite(selected);amount.setFocused(false);lowWater.setFocused(false);}
    @Override void closed(){blur();if(!openingPlan){edits.expediteAll();if(!draining.contains(this))draining.add(this);}}
    @Override boolean key(int key,int scan,int mods){
        if(key==256&&picker){picker=false;return true;}
        EditBox box=lowWater.isFocused()?lowWater:amount;
        if(box.isFocused()){
            if(key==256){blur();return true;}
            if(key==257||key==335){blur();if(edits.pending()<0&&edits.get(selected)!=null)submit("save",selected);return true;}
            String before=box.getValue();if(box.keyPressed(key,scan,mods)){if(!before.equals(box.getValue()))editNumeric(box);return true;}
        }return false;
    }
    private void editNumeric(EditBox box){var d=draft(selected);edit(new Draft(d.sample(),box==amount?amount.getValue():d.target(),d.enabled(),d.destination(),box==lowWater?lowWater.getValue():d.low()));}
    @Override boolean outsideClick(double x,double y,int button){
        if(!picker)return false;
        if(button==0&&!snapshot.getBoolean("frozen"))for(var slot:screen.getMenu().slots){
            if(slot.container!=Minecraft.getInstance().player.getInventory()||slot.getContainerSlot()<0||slot.getContainerSlot()>=36)continue;
            if(hit(x,y,screen.getGuiLeft()+slot.x,screen.getGuiTop()+slot.y,16,16)){var d=draft(selected);edit(new Draft(d.sample(),d.target(),d.enabled(),slot.getContainerSlot(),d.low()));picker=false;UpgradeClickSound.play();return true;}
        }
        picker=false;return true;
    }
    @Override boolean character(char c,int modifiers){EditBox box=lowWater.isFocused()?lowWater:amount;if(box.isFocused()&&box.charTyped(c,modifiers)){editNumeric(box);return true;}return false;}
    private void guide(){UpgradeClickSound.play();guideReturn=this;var mc=Minecraft.getInstance();guideme.GuidesCommon.openGuide(mc.player,appeng.items.tools.GuideItem.GUIDE_ID,guideme.PageAnchor.page(net.minecraft.resources.ResourceLocation.parse("recursivecraft:replenishment.md")));if(mc.screen instanceof guideme.internal.screen.GuideScreen guide)guide.setReturnToOnClose(screen);else guideReturn=null;}
}
