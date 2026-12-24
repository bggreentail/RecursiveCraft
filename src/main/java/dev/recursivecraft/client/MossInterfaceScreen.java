package dev.recursivecraft.client;

import appeng.api.stacks.AEItemKey;
import com.google.gson.JsonObject;
import dev.recursivecraft.content.*;
import dev.recursivecraft.search.EnhancedSearchIndex;
import dev.recursivecraft.search.MossBusRuleMerge.Rule;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;

/** Preview cells select retention settings only. Player inventory keeps the native container gestures. */
public final class MossInterfaceScreen extends AbstractContainerScreen<MossInterfaceMenu> implements MossRuleDropTarget {
    private boolean preview,changing,numbersDirty;
    private int firstRow,previewFirstRow,editing=-1,selected=-1;
    private long selectedEpoch=-1;
    private Rule expected;
    private AEItemKey selectedKey;
    private String draft="",localError="";
    private Map<String,String> bindings=Map.of();
    private final EnhancedSearchSession session=new EnhancedSearchSession();
    private EditBox query,reserve,maintain;
    private Button create,mode,inherit;
    private record PendingNumbers(String request,AEItemKey key,MossInterfaceNumbers.Values values){}
    private final LinkedHashMap<String,PendingNumbers> pendingNumbers=new LinkedHashMap<>();
    private record Entry(Rule rule,int index,AEItemKey key){}
    public MossInterfaceScreen(MossInterfaceMenu menu,Inventory inventory,Component title){super(menu,inventory,title);imageWidth=208;imageHeight=298;}
    private Button button(int x,int y,int w,String label,Button.OnPress action){return addRenderableWidget(ProjectionUi.create(leftPos+x,topPos+y,w,18,Component.literal(label),action));}
    @Override protected void init(){
        boolean retainDraft=numbersDirty;String oldReserve=reserve==null?"":reserve.getValue(),oldMaintain=maintain==null?"":maintain.getValue();
        if(query!=null){remember();EnhancedSearchOverlay.detach(query);}super.init();
        query=ProjectionUi.edit(leftPos+18,topPos+62,170,9,Component.literal("筛选规则"));query.setMaxLength(2048);addRenderableWidget(query);
        query.setResponder(value->{if(changing)return;if(!value.isEmpty()&&!EnhancedSearchIndex.enhanced(value)){changing=true;query.setValue("!"+value);changing=false;value=query.getValue();}draft=value;session.observe(value,query.getCursorPosition());create.setMessage(Component.literal("保存规则"));localError="";});
        create=button(110,32,80,"新建规则",b->{if(settings(false))save();});
        mode=button(15,170,80,"库存预览",b->{if(!settings(false))return;remember();preview=!preview;selected=-1;selectedKey=null;selectedEpoch=-1;numbersDirty=false;updateVisibility();refreshNumbers();});
        reserve=ProjectionUi.edit(leftPos+19,topPos+152,72,9,Component.literal("保留量"));reserve.setMaxLength(19);addRenderableWidget(reserve);
        maintain=ProjectionUi.edit(leftPos+114,topPos+152,72,9,Component.literal("输出维持数量"));maintain.setMaxLength(7);addRenderableWidget(maintain);
        reserve.setFilter(MossInterfaceNumbers::reserveText);maintain.setFilter(MossInterfaceNumbers::maintainText);
        for(var box:List.of(reserve,maintain))box.setResponder(value->{if(!changing)numbersDirty=true;});
        inherit=button(110,170,80,"继承默认",b->settings(true));
        var helpArea=MossInterfaceLayout.helpButton();
        var help=addRenderableWidget(new Button(leftPos+helpArea.x(),topPos+helpArea.y(),helpArea.width(),helpArea.height(),Component.literal("接口指南"),b->guide(),s->s.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float p){AeUi.button(g,getX(),getY(),24,24,isHovered());AeUi.icon(g,getX()+4,getY()+2,176,0);}
        });help.setTooltip(Tooltip.create(Component.literal("接口指南")));
        changing=true;query.setValue(draft);session.restoreBookmark(draft,bindings);changing=false;updateVisibility();
        if(retainDraft){changing=true;reserve.setValue(oldReserve);maintain.setValue(oldMaintain);changing=false;numbersDirty=true;}else refreshNumbers();prepare();
    }
    private void remember(){if(query!=null){draft=query.getValue();bindings=session.bookmarkBindings();}}
    private void prepare(){MossBusSearchSnapshot.prepare(session);query.setEditable(session.snapshotReady());}
    private void refreshNumbers(){
        AEItemKey scope=preview?selectedKey:null;long keep=selected>=0?menu.retained(selected):menu.reserve;int target=selected>=0?menu.maintained(selected):menu.maintain;
        for(var pending:pendingNumbers.values())if(Objects.equals(scope,pending.key)){target=pending.values.maintain();keep=pending.values.reserve();}
        changing=true;reserve.setValue(Long.toString(keep));maintain.setValue(Integer.toString(target));changing=false;
    }
    private void updateVisibility(){query.visible=!preview;create.visible=!preview;mode.setMessage(Component.literal(preview?"返回规则":"库存预览"));
        inherit.visible=preview&&selected>=0;
        if(preview)EnhancedSearchOverlay.detach(query);
    }
    private boolean settings(boolean inherited){
        if(!numbersDirty&&!inherited)return true;
        try{var values=MossInterfaceNumbers.parse(reserve.getValue(),maintain.getValue());var data=new JsonObject();data.addProperty("reserve",values.reserve());data.addProperty("maintain",values.maintain());
            AEItemKey scope=preview?selectedKey:null;
            if(scope!=null){if(!scope.equals(menu.preview(selected)))throw new IllegalArgumentException("预览已变化，请重新选择");data.addProperty("slot",selected);data.addProperty("key",scope.toTagGeneric(minecraft.level.registryAccess()).toString());data.addProperty("inherit",inherited);}
            String request=UUID.randomUUID().toString();data.addProperty("request",request);
            pendingNumbers.put(request,new PendingNumbers(request,scope,inherited?new MossInterfaceNumbers.Values(menu.reserve,menu.maintain):values));
            menu.action("settings",data);numbersDirty=false;localError="";refreshNumbers();return true;
        }catch(IllegalArgumentException exception){localError=exception.getMessage();return false;}
    }
    private void save(){
        if(query.getValue().isBlank()||query.getValue().equals("!")){changing=true;query.setValue("!");session.restoreBookmark("!",Map.of());changing=false;query.setFocused(true);setFocused(query);create.setMessage(Component.literal("保存规则"));return;}
        if(!session.snapshotReady()){localError="规则索引加载中";return;}session.observe(query.getValue(),query.getCursorPosition());session.finish();if(!session.query().error().isEmpty()){localError=session.query().error();return;}
        try{var rule=new Rule(query.getValue(),session.bookmarkBindings());var data=new JsonObject();data.add("rule",MossBusRules.json(rule));if(editing>=0){data.addProperty("index",editing);data.add("expected",MossBusRules.json(expected));}menu.action(editing<0?"rule_add":"rule_update",data);
            editing=-1;expected=null;draft="";bindings=Map.of();changing=true;query.setValue("");session.restoreBookmark("",Map.of());changing=false;create.setMessage(Component.literal("新建规则"));localError="";
        }catch(IllegalArgumentException e){localError=e.getMessage();}
    }
    private List<Entry> entries(){var result=new ArrayList<Entry>();var rules=menu.rules();for(int i=0;i<rules.size();i++)result.add(new Entry(rules.get(i),i,null));for(int i=0;i<63;i++){var key=menu.sample(i);if(key!=null)result.add(new Entry(null,i,key));}return result;}
    @Override protected void containerTick(){super.containerTick();prepare();if(!preview){EnhancedSearchOverlay.attach(query,session,this::prepare,true);session.update();}firstRow=Math.clamp(firstRow,0,Math.max(0,(entries().size()+8)/9-MossInterfaceLayout.RULE_ROWS));
        if(pendingNumbers.containsKey(menu.settingsAck)){var requests=pendingNumbers.keySet().iterator();while(requests.hasNext()){String request=requests.next();requests.remove();if(request.equals(menu.settingsAck))break;}}
        if(selected>=0&&!Objects.equals(selectedKey,menu.preview(selected))){selected=-1;selectedKey=null;numbersDirty=false;updateVisibility();}
        if(selected>=0)selectedEpoch=menu.epoch;
        if(!numbersDirty)refreshNumbers();
    }
    @Override protected void renderBg(GuiGraphics g,float p,int mx,int my){MossInterfaceUi.frame(g,font,leftPos,topPos,preview,menu.enabled,mx,my);}
    @Override protected void renderLabels(GuiGraphics g,int x,int y){}
    @Override public void render(GuiGraphics g,int mx,int my,float partial){super.render(g,mx,my,partial);
        if(preview){int thumb=topPos+42+previewFirstRow*74;g.fill(leftPos+182,topPos+42,leftPos+184,topPos+132,AeUi.SHADOW);g.fill(leftPos+181,thumb,leftPos+185,thumb+16,AeUi.HILITE);for(int local=0;local<MossInterfaceLayout.PREVIEW_ROWS*9;local++){int i=previewFirstRow*9+local;var key=menu.preview(i);int x=leftPos+15+local%9*18,y=topPos+42+local/9*18;if(key!=null){g.renderItem(key.toStack(1),x,y);if(menu.amount(i)==0)g.fill(x,y,x+16,y+16,0x779AA0AF);}if(i==selected)g.renderOutline(x-1,y-1,18,18,0xFF55D6BE);}
            g.drawString(font,selectedKey==null?"已匹配 "+menu.kinds+" 种":font.plainSubstrByWidth(selectedKey.getDisplayName().getString(),176),leftPos+15,topPos+27,AeUi.MUTED,false);
        }else{var entries=entries();for(int i=0;i<MossInterfaceLayout.RULE_ROWS*9;i++){int index=firstRow*9+i;if(index<entries.size()){var entry=entries.get(index);g.renderItem(entry.rule!=null?new ItemStack(Items.BOOK):entry.key.toStack(1),leftPos+15+i%9*18,topPos+82+i/9*18);}}
            if(menu.warning.isEmpty())g.drawString(font,"筛选",leftPos+15,topPos+37,AeUi.TEXT,false);
            else MossInterfaceUi.ruleConsent(g,font,leftPos,topPos,menu.rulesAccepted,mx,my);
        }
        String error=localError.isBlank()?menu.actionError:localError;g.drawString(font,font.plainSubstrByWidth(error.isBlank()?menu.status:error,180),leftPos+15,topPos+189,error.isBlank()?AeUi.MUTED:0xF08090,false);
        renderTooltip(g,mx,my);
        int cell=MossInterfaceLayout.cell(mx-leftPos,my-topPos,preview,preview?previewFirstRow:firstRow);
        if(preview&&cell>=0&&cell<54){var key=menu.preview(cell);if(key!=null){var lines=new ArrayList<Component>(getTooltipFromItem(minecraft,key.toStack(1)));lines.add(Component.literal("网络："+menu.amount(cell)+" · 保留："+menu.retained(cell)));lines.add(Component.literal("输出维持数量："+menu.maintained(cell)+(menu.customMaintain(cell)?"（单独设置）":"（继承默认）")));lines.add(Component.literal("只读预览 · 点击设置数量"));g.renderTooltip(font,lines,Optional.empty(),mx,my);}}
        else if(!preview&&cell>=0){var entries=entries();if(cell<entries.size()){var entry=entries.get(cell);if(entry.rule!=null){var data=MossBusSearchSnapshot.preview(entry.rule);g.renderTooltip(font,List.of(Component.literal("过滤规则 "+(entry.index+1)),EnhancedSearchSyntax.styled(entry.rule.text()),Component.literal(data.loading()?"匹配物品加载中…":"匹配 "+data.count()+" 种物品"),Component.literal("左键移除 · 右键编辑")),Optional.of(new MossBusRuleTooltip.Data(data)),mx,my);}else g.renderTooltip(font,List.of(entry.key.getDisplayName(),Component.literal("精确物品样本 · 空手点击移除")),Optional.empty(),mx,my);}}
        int toggle=leftPos+MossInterfaceUi.toggleX(font);
        if(mx>=toggle-1&&mx<toggle+24&&my>=topPos+6&&my<topPos+22)g.renderTooltip(font,Component.literal(menu.enabled?"暂停输出":"启用输出"),mx,my);
        int consent=leftPos+MossInterfaceUi.ruleToggleX(font);
        if(!preview&&!menu.warning.isEmpty()&&mx>=leftPos+15&&mx<consent+24&&my>=topPos+32&&my<topPos+48)
            g.renderTooltip(font,font.split(Component.literal(menu.warning+"\n"+(menu.rulesAccepted?"已按完整规则启用；点击可暂停":"先查看库存预览，再开启模糊规则；不会忽略任何条件")),190),mx,my);
        if(mx>=leftPos+15&&mx<leftPos+195&&my>=topPos+189&&my<topPos+199)g.renderTooltip(font,Component.literal(error.isBlank()?menu.status:error),mx,my);
    }
    @Override public boolean mouseClicked(double mx,double my,int button){
        for(var box:List.of(query,reserve,maintain))if(box.visible&&mx>=box.getX()-4&&mx<box.getX()+box.getWidth()+4&&my>=box.getY()-4&&my<box.getY()+box.getHeight()+4){
            for(var other:List.of(query,reserve,maintain))other.setFocused(other==box);setFocused(box);box.mouseClicked(mx,my,button);return true;
        }
        query.setFocused(false);reserve.setFocused(false);maintain.setFocused(false);if(!settings(false))return true;
        int toggle=leftPos+MossInterfaceUi.toggleX(font);
        if(button==0&&mx>=toggle-1&&mx<toggle+24&&my>=topPos+6&&my<topPos+22){menu.action("toggle");UpgradeClickSound.play();return true;}
        int consent=leftPos+MossInterfaceUi.ruleToggleX(font);
        if(!preview&&!menu.warning.isEmpty()&&button==0&&mx>=consent-1&&mx<consent+24&&my>=topPos+32&&my<topPos+48){
            var data=new JsonObject();data.addProperty("expected",menu.ruleToken);data.addProperty("accept",!menu.rulesAccepted);menu.action("confirm_rules",data);UpgradeClickSound.play();return true;
        }
        if(MossInterfaceLayout.grid(preview).contains(mx-leftPos,my-topPos)&&(button==0||button==1)){
            int cell=MossInterfaceLayout.cell(mx-leftPos,my-topPos,preview,preview?previewFirstRow:firstRow);
            if(preview){if(cell>=0&&cell<54&&menu.preview(cell)!=null){selected=cell;selectedKey=menu.preview(cell);selectedEpoch=menu.epoch;numbersDirty=false;refreshNumbers();updateVisibility();}return true;}
            if(!menu.getCarried().isEmpty()){menu.addSample(AEItemKey.of(menu.getCarried()));return true;}
            var entries=entries();if(cell>=0&&cell<entries.size()){var entry=entries.get(cell);if(entry.rule!=null&&button==1){editing=entry.index;expected=entry.rule;changing=true;query.setValue(entry.rule.text());session.restoreBookmark(entry.rule.text(),entry.rule.bindings());changing=false;create.setMessage(Component.literal("保存规则"));query.setFocused(true);setFocused(query);}
                else{var data=new JsonObject();data.addProperty("index",entry.index);if(entry.rule!=null){data.add("expected",MossBusRules.json(entry.rule));menu.action("rule_remove",data);}else{data.addProperty("key",entry.key.toTagGeneric(minecraft.level.registryAccess()).toString());menu.action("sample_remove",data);}}}return true;
        }return super.mouseClicked(mx,my,button);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){if(preview&&MossInterfaceLayout.grid(true).contains(mx-leftPos,my-topPos)){previewFirstRow=Math.clamp(previewFirstRow-(int)Math.signum(dy),0,6-MossInterfaceLayout.PREVIEW_ROWS);return true;}if(!preview&&MossInterfaceLayout.grid(false).contains(mx-leftPos,my-topPos)){firstRow=Math.clamp(firstRow-(int)Math.signum(dy),0,Math.max(0,(entries().size()+8)/9-MossInterfaceLayout.RULE_ROWS));return true;}return super.mouseScrolled(mx,my,dx,dy);}
    public Rect2i dropArea(){var r=MossInterfaceLayout.grid(false);return new Rect2i(leftPos+r.x(),topPos+r.y(),r.width(),r.height());}
    public List<Rect2i> extraAreas(){var area=MossInterfaceLayout.helpTab();return List.of(new Rect2i(leftPos+area.x(),topPos+area.y(),area.width(),area.height()));}
    public void drop(AEItemKey key){if(!preview)menu.addSample(key);}
    @Override public Optional<Boolean> ruleDropDirection(double x,double y){return !preview&&x>=leftPos+14&&x<leftPos+195&&y>=topPos+54&&y<topPos+MossInterfaceLayout.RULE_Y+MossInterfaceLayout.RULE_ROWS*18?Optional.of(true):Optional.empty();}
    @Override public void importRule(boolean ignored,String text,Map<String,String> bindings){try{var data=new JsonObject();data.add("rule",MossBusRules.json(new Rule(EnhancedSearchIndex.enhanced(text)?text:"!"+text,bindings)));menu.action("rule_add",data);}catch(IllegalArgumentException e){localError=e.getMessage();}}
    @Override public void drawRuleDropTargets(GuiGraphics g){if(!preview){var area=dropArea();g.renderOutline(area.getX(),area.getY(),area.getWidth(),area.getHeight(),0xFF55D6BE);}}
    public boolean previewMode(){return preview;}
    @Override protected boolean hasClickedOutside(double x,double y,int left,int top,int button){for(var area:extraAreas())if(area.contains((int)x,(int)y))return false;return super.hasClickedOutside(x,y,left,top,button);}
    private void guide(){if(!settings(false))return;remember();if(minecraft.player!=null)guideme.GuidesCommon.openGuide(minecraft.player,appeng.items.tools.GuideItem.GUIDE_ID,guideme.PageAnchor.page(ResourceLocation.parse("recursivecraft:moss_interface.md")));}
    @Override public boolean keyPressed(int key,int scan,int modifiers){if((key==257||key==335)&&(reserve.isFocused()||maintain.isFocused())){reserve.setFocused(false);maintain.setFocused(false);settings(false);return true;}return super.keyPressed(key,scan,modifiers);}
    @Override public void onClose(){settings(false);EnhancedSearchOverlay.detach(query);super.onClose();}
    @Override public void removed(){remember();EnhancedSearchOverlay.detach(query);super.removed();}
}
