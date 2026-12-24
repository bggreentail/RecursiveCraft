package dev.recursivecraft.client;
import appeng.api.stacks.*;
import appeng.client.gui.Icon;
import appeng.client.gui.widgets.TabButton;
import dev.recursivecraft.content.*;
import dev.recursivecraft.search.EnhancedSearchIndex;
import dev.recursivecraft.search.MossBusRuleMerge.Rule;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.*;
import guideme.GuidesCommon;
import guideme.PageAnchor;
/** Independent rule editors share one real container screen. */
public final class MossIOBusScreen extends FittedMachineScreen<MossIOBusMenu> implements MossRuleDropTarget {
    private boolean changing;
    private final int[] firstRows={0,0},editing={-1,-1};
    private final String[] errors={"",""},drafts={"",""};
    private final EditBox[] queries=new EditBox[2];
    private final EnhancedSearchSession[] sessions={new EnhancedSearchSession(),new EnhancedSearchSession()};
    private final Map<String,String>[] meanings=new Map[]{Map.of(),Map.of()};
    private final Rule[] editingExpected=new Rule[2];
    private final Button[] creates=new Button[2];
    private final Map<Rule,ItemStack> books=new HashMap<>();
    private Button scheduling,containerScheduling,rateButton;
    private MossTransferPopup popup;
    private TabButton priorityButton;
    private record Entry(Rule rule,int ruleIndex,GenericStack sample,int sampleSlot){}
    private static boolean input(int page){return page==0;}
    @Override protected int leftRail() { return 28; }
    @Override protected int rightRail() { return 28; }

    public MossIOBusScreen(MossIOBusMenu menu,Inventory inventory,Component title){super(menu,inventory,title);imageWidth=MossIOBusLayout.WIDTH;imageHeight=MossIOBusLayout.HEIGHT;}
    @Override protected void init(){
        rememberDrafts();detach();super.init();
        for(int page=0;page<2;page++){
            final int p=page;int top=MossIOBusLayout.sectionY(input(p));
            var query=ProjectionUi.edit(leftPos+18,topPos+top+26,154,9,Component.literal(input(p)?"输入规则":"输出规则"));queries[p]=query;
            query.setMaxLength(2048);addRenderableWidget(query);
            creates[p]=addRenderableWidget(ProjectionUi.create(leftPos+94,topPos+top,82,18,Component.literal("新建规则"),b->createOrSave(p)));
            creates[p].setTooltip(Tooltip.create(Component.literal("保存为独立规则书本；可从 JEI 搜索框拖入多条规则")));
            query.setResponder(text->{if(changing)return;errors[p]="";
                if(!text.isEmpty()&&!EnhancedSearchIndex.enhanced(text)){changing=true;query.setValue("!"+text);changing=false;text=query.getValue();}
                sessions[p].observe(text,query.getCursorPosition());drafts[p]=text;creates[p].setMessage(Component.literal("保存规则"));});
            load(p);
        }
        var help=addRenderableWidget(new Button(leftPos+MossIOBusLayout.HELP_BUTTON_X,topPos+MossIOBusLayout.HELP_BUTTON_Y,24,24,Component.literal("接口指南"),b->openGuide(),s->s.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float p){AeUi.button(g,getX(),getY(),24,24,isHovered());AeUi.icon(g,getX()+4,getY()+2,176,0);}
        });help.setTooltip(Tooltip.create(Component.literal("接口指南")));
        priorityButton=new TabButton(Icon.PRIORITY,Component.literal("执行优先级"),b->menu.action("priority",true,""));
        priorityButton.setPosition(leftPos+MossIOBusLayout.PRIORITY_X,topPos+MossIOBusLayout.PRIORITY_Y);addRenderableWidget(priorityButton);
        scheduling=addRenderableWidget(ProjectionUi.create(leftPos+15,topPos+172,78,18,Component.literal("书签顺序"),b->openTransfer(false,true)));
        containerScheduling=addRenderableWidget(ProjectionUi.create(leftPos+99,topPos+172,78,18,Component.literal("容器顺序"),b->openTransfer(false,false)));
        rateButton=addRenderableWidget(ProjectionUi.create(leftPos+133,topPos+196,44,16,Component.literal("速率"),b->openTransfer(true,false)));
        rateButton.visible=menu.rateUnlocked;rateButton.setTooltip(Tooltip.create(Component.literal("四级加速卡：分别设置输入、输出每秒传输量")));
        if(popup!=null)popup.layout(logicalWidth(),logicalHeight());
    }
    private void prepare(int p){MossBusSearchSnapshot.prepare(sessions[p]);queries[p].setEditable(sessions[p].snapshotReady());}
    private void rememberDrafts(){for(int p=0;p<2;p++)if(queries[p]!=null){drafts[p]=queries[p].getValue();meanings[p]=sessions[p].bookmarkBindings();}}
    private void detach(){for(var query:queries)if(query!=null)EnhancedSearchOverlay.detach(query);}
    private void load(int p){changing=true;queries[p].setValue(drafts[p]);sessions[p].restoreBookmark(drafts[p],meanings[p]);changing=false;creates[p].setMessage(Component.literal(drafts[p].isBlank()?"新建规则":"保存规则"));prepare(p);}
    private void focus(int p){for(int other=0;other<2;other++)queries[other].setFocused(other==p);setFocused(queries[p]);}
    private void createOrSave(int p){
        String text=queries[p].getValue();if(!text.isBlank()&&!text.equals("!")&&!text.equals("！")){saveRule(p);return;}
        drafts[p]="!";meanings[p]=Map.of();editing[p]=-1;editingExpected[p]=null;load(p);focus(p);
    }
    private void saveRule(int p){
        var session=sessions[p];var query=queries[p];
        if(!session.snapshotReady()){errors[p]=MossBusSearchSnapshot.failed()?"规则索引加载失败，请重载资源":"规则索引加载中";return;}
        session.observe(query.getValue(),query.getCursorPosition());session.finish();String value=query.getValue();
        if(value.isBlank()||value.equals("!")||value.equals("！"))return;
        if(!session.query().error().isEmpty()){errors[p]=session.query().error();return;}
        try{
            var rule=new Rule(value,session.bookmarkBindings());var next=new ArrayList<>(menu.rules(input(p)));
            if(editing[p]<0)next.add(rule);else{if(editing[p]>=next.size()||!next.get(editing[p]).equals(editingExpected[p]))throw new IllegalArgumentException("规则已变化，请重新选择");next.set(editing[p],rule);}
            MossBusRules.combined(next);var object=MossBusRules.json(rule);
            if(editing[p]>=0){object.addProperty("index",editing[p]);object.add("expected",MossBusRules.json(editingExpected[p]));}
            menu.action(editing[p]<0?"rule_add":"rule_update",input(p),object.toString());
            drafts[p]="";meanings[p]=Map.of();editing[p]=-1;editingExpected[p]=null;errors[p]="";load(p);query.setFocused(false);
        }catch(IllegalArgumentException exception){errors[p]=exception.getMessage();}
    }
    @Override protected void containerTick(){
        super.containerTick();
        for(int p=0;p<2;p++){final int page=p;prepare(p);if(popup==null)EnhancedSearchOverlay.attach(queries[p],sessions[p],()->prepare(page),true);sessions[p].update();firstRows[p]=Math.clamp(firstRows[p],0,Math.max(0,(entries(p).size()+8)/9-MossIOBusLayout.ROWS));}
        priorityButton.setTooltip(Tooltip.create(Component.literal("执行优先级："+menu.priority+"；同网络内数值高的总线先传输")));
        scheduling.setTooltip(Tooltip.create(Component.literal("书签输出顺序："+MossTransferSettings.readOrder(menu.scheduling,MossTransferSettings.Order.SEQUENTIAL).label)));
        containerScheduling.setTooltip(Tooltip.create(Component.literal("容器输入输出顺序："+MossTransferSettings.readOrder(menu.containerScheduling,MossTransferSettings.Order.ROUND_ROBIN).label)));
        scheduling.setMessage(Component.literal("书签："+MossTransferSettings.readOrder(menu.scheduling,MossTransferSettings.Order.SEQUENTIAL).label));
        containerScheduling.setMessage(Component.literal("容器："+MossTransferSettings.readOrder(menu.containerScheduling,MossTransferSettings.Order.ROUND_ROBIN).label));
        rateButton.visible=menu.rateUnlocked;
        if(popup!=null){if(popup.rate()&&!menu.rateUnlocked)popup=null;else popup.tick();}
    }
    private List<Entry> entries(int p){var result=new ArrayList<Entry>();var rules=menu.rules(input(p));for(int i=0;i<rules.size();i++)result.add(new Entry(rules.get(i),i,null,-1));for(int i=0;i<63;i++){var sample=menu.marker(input(p),i);if(sample!=null)result.add(new Entry(null,-1,sample,i));}return result;}
    private ItemStack book(Rule rule){if(books.size()>126)books.clear();return books.computeIfAbsent(rule,key->new ItemStack(Items.BOOK));}
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my){MossIOBusUi.frame(g,font,leftPos,topPos,menu.enabled(true),menu.enabled(false),mx,my);for(int i=0;i<5;i++)MachineSlots.upgradeMark(g,menu.getSlot(i),leftPos,topPos);}
    @Override protected void renderLabels(GuiGraphics g,int mx,int my){}
    @Override protected void renderContent(GuiGraphics g,int mx,int my,float partial){
        super.renderContent(g,mx,my,partial);
        for(int p=0;p<2;p++){var entries=entries(p);for(int cell=0;cell<9*MossIOBusLayout.ROWS;cell++){int index=firstRows[p]*9+cell;if(index>=entries.size())continue;var entry=entries.get(index);g.renderItem(entry.rule!=null?book(entry.rule):entry.sample.what().wrapForDisplayOrFilter(),leftPos+15+cell%9*18,topPos+MossIOBusLayout.filterY(input(p))+cell/9*18);}}
        if(popup!=null){popup.render(g,mx,my,partial);return;}
        for(int p=0;p<2;p++){
            var entries=entries(p);int top=MossIOBusLayout.sectionY(input(p));String error=errors[p].isBlank()?menu.error(input(p)):errors[p];
            if(!error.isBlank())g.drawString(font,"!",leftPos+83,topPos+top+6,0xF08090,false);
            if(entries.size()>9){int thumbY=topPos+MossIOBusLayout.filterY(input(p))+(int)(8.0*firstRows[p]/Math.max(1,(entries.size()+8)/9-1));g.fill(leftPos+181,topPos+MossIOBusLayout.filterY(input(p)),leftPos+183,topPos+MossIOBusLayout.filterY(input(p))+16,AeUi.SHADOW);g.fill(leftPos+180,thumbY,leftPos+184,thumbY+8,AeUi.HILITE);}
        }
    }
    @Override protected void renderOverlay(GuiGraphics g,int sx,int sy,float partial) {
        if (popup != null) return;
        int mx=(int)local(sx), my=(int)local(sy);
        if(menu.getCarried().isEmpty()&&hoveredSlot!=null&&hoveredSlot.index<5&&TieredUpgradeCards.isSpeed(hoveredSlot.getItem())){
            var stack=hoveredSlot.getItem();var lines=new ArrayList<>(getTooltipFromItem(minecraft,stack));
            int tier=TieredUpgradeCards.level(stack,TieredUpgradePolicy.Kind.SPEED);
            lines.add(Component.literal("本接口：等效 "+tier+" 张 AE 加速卡"));
            lines.add(Component.literal(tier==4?"可用“速率”设置每秒传输量，上限 21 亿":"每轮每方向 "+MossBusPolicy.operations(tier)+" 次操作"));
            lines.add(Component.literal("同类限一张；混装取最高等级"));
            g.renderTooltip(font,lines,stack.getTooltipImage(),sx,sy);
        }else renderTooltip(g,sx,sy);
        for(int p=0;p<2;p++){
            var entries=entries(p);int top=MossIOBusLayout.sectionY(input(p));String error=errors[p].isBlank()?menu.error(input(p)):errors[p];
            int index=MossIOBusLayout.markerAt(mx-leftPos,my-topPos,firstRows[p],input(p));
            if(index>=0&&index<entries.size()){var entry=entries.get(index);if(entry.rule!=null){var preview=MossBusSearchSnapshot.preview(entry.rule);g.renderTooltip(font,List.of(Component.literal((input(p)?"输入":"输出")+"过滤规则 "+(entry.ruleIndex+1)),EnhancedSearchSyntax.styled(entry.rule.text()),Component.literal(preview.loading()?"匹配物品加载中…":"匹配 "+preview.count()+" 种物品"),Component.literal("左键移除 · 右键编辑")),Optional.of(new MossBusRuleTooltip.Data(preview)),sx,sy);}else g.renderTooltip(font,List.of(entry.sample.what().getDisplayName(),Component.literal("虚拟标记 · 空手点击移除")),Optional.empty(),sx,sy);}
            if(mx>=leftPos+15&&mx<leftPos+88&&my>=topPos+top&&my<topPos+top+18)g.renderTooltip(font,Component.literal(error.isBlank()?(input(p)?"相邻容器 → ME 网络":"ME 网络 → 相邻容器"):error),sx,sy);
        }
    }
    public Rect2i dropArea(boolean input){if(popup!=null)return new Rect2i(0,0,0,0);var r=MossIOBusLayout.filter(input);return screenArea(leftPos+r.x(),topPos+r.y(),r.width(),r.height());}
    public List<Rect2i> ruleDropAreas(){if(popup!=null)return List.of();return List.of(sectionArea(true),sectionArea(false));}
    private Rect2i sectionArea(boolean input){var r=MossIOBusLayout.section(input);return screenArea(leftPos+r.x(),topPos+r.y(),r.width(),r.height());}
    public List<Rect2i> extraAreas(){var h=MossIOBusLayout.helpTab();var u=MossIOBusLayout.upgradeTab();return List.of(screenArea(leftPos+h.x(),topPos+h.y(),h.width(),h.height()),screenArea(leftPos+u.x(),topPos+u.y(),u.width(),u.height()));}
    public void drop(boolean input,AEKey key){if(popup!=null)return;menu.addMarker(input,key);}
    @Override public Optional<Boolean> ruleDropDirection(double x,double y){if(popup!=null)return Optional.empty();for(boolean input:new boolean[]{true,false})if(MossIOBusLayout.section(input).contains(local(x)-leftPos,local(y)-topPos))return Optional.of(input);return Optional.empty();}
    @Override public void importRule(boolean input,String text,Map<String,String> bindings){if(popup!=null)return;int p=input?0:1;try{var rule=new Rule(EnhancedSearchIndex.enhanced(text)?text:"!"+text,bindings);menu.action("rule_add",input,MossBusRules.json(rule).toString());errors[p]="";}catch(IllegalArgumentException exception){errors[p]=exception.getMessage();}}
    @Override public void drawRuleDropTargets(GuiGraphics g){for(var r:ruleDropAreas())g.renderOutline(r.getX(),r.getY(),r.getWidth(),r.getHeight(),0xFF55D6BE);}
    @Override protected boolean clickContent(double mx,double my,int button){
        if(popup!=null)return popup.click(mx,my,button);
        if (button == 0) for (int page=0; page<2; page++) {
            final int i = page;
            if (grabTrack(mx,my,leftPos+181,topPos+MossIOBusLayout.filterY(input(i)),16,1,
                    (entries(i).size()+8)/9,firstRows[i],
                    n -> firstRows[i]=Math.min(n,Math.max(0,(entries(i).size()+8)/9-1)))) return true;
        }
        for(int p=0;p<2;p++){var query=queries[p];if(mx>=query.getX()-4&&mx<query.getX()+query.getWidth()+4&&my>=query.getY()-4&&my<query.getY()+query.getHeight()+4){focus(p);query.mouseClicked(mx,my,button);return true;}}
        for(var query:queries)query.setFocused(false);
        for(int p=0;p<2;p++){int top=topPos+MossIOBusLayout.sectionY(input(p)),toggleX=leftPos+15+font.width(input(p)?"输入":"输出")+8;
            if(button==0&&mx>=toggleX-1&&mx<toggleX+24&&my>=top+1&&my<top+17){menu.action("toggle",input(p),"");UpgradeClickSound.play();return true;}
            if(MossIOBusLayout.filter(input(p)).contains(mx-leftPos,my-topPos)&&(button==0||button==1)){
                var stack=menu.getCarried();if(!stack.isEmpty()){AEKey key=AEItemKey.of(stack);if(button==1){var fluid=net.neoforged.neoforge.fluids.FluidUtil.getFluidContained(stack);if(fluid.isPresent())key=AEFluidKey.of(fluid.get());}drop(input(p),key);}
                else{int index=MossIOBusLayout.markerAt(mx-leftPos,my-topPos,firstRows[p],input(p));var entries=entries(p);if(index>=0&&index<entries.size()){var entry=entries.get(index);if(entry.rule!=null&&button==1){editing[p]=entry.ruleIndex;editingExpected[p]=entry.rule;drafts[p]=entry.rule.text();meanings[p]=entry.rule.bindings();load(p);focus(p);}else if(entry.rule!=null){var object=new com.google.gson.JsonObject();object.addProperty("index",entry.ruleIndex);object.add("expected",MossBusRules.json(entry.rule));menu.action("rule_remove",input(p),object.toString());editing[p]=-1;editingExpected[p]=null;}else menu.action("remove",input(p),Integer.toString(entry.sampleSlot));}}
                return true;
            }
        }return super.clickContent(mx,my,button);
    }
    @Override protected boolean scrollContent(double mx,double my,double dx,double dy){if(popup!=null)return true;for(int p=0;p<2;p++)if(MossIOBusLayout.filter(input(p)).contains(mx-leftPos,my-topPos)){firstRows[p]=Math.clamp(firstRows[p]-(int)Math.signum(dy),0,Math.max(0,(entries(p).size()+8)/9-MossIOBusLayout.ROWS));return true;}return super.scrollContent(mx,my,dx,dy);}
    private void openTransfer(boolean rate,boolean books){for(var query:queries)query.setFocused(false);detach();popup=new MossTransferPopup(menu,()->popup=null,rate,books,logicalWidth(),logicalHeight());}
    @Override protected boolean dragContent(double mx,double my,int button,double dx,double dy){return popup!=null?popup.drag(mx):super.dragContent(mx,my,button,dx,dy);}
    @Override protected boolean releaseContent(double mx,double my,int button){return popup!=null?popup.release(mx):super.releaseContent(mx,my,button);}
    @Override public boolean keyPressed(int key,int scan,int mods){return popup!=null?popup.key(key,scan,mods):super.keyPressed(key,scan,mods);}
    @Override public boolean charTyped(char character,int mods){return popup!=null?popup.character(character,mods):super.charTyped(character,mods);}
    private void openGuide(){rememberDrafts();if(minecraft!=null&&minecraft.player!=null)GuidesCommon.openGuide(minecraft.player,appeng.items.tools.GuideItem.GUIDE_ID,PageAnchor.page(ResourceLocation.parse("recursivecraft:moss_interface.md")));}
    @Override public void onClose(){if(popup!=null){popup.finish();return;}detach();super.onClose();}
    @Override public void removed(){rememberDrafts();detach();super.removed();}
}
