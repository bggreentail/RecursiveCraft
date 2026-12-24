package dev.recursivecraft.client;

import appeng.items.tools.GuideItem;
import dev.recursivecraft.content.PowerNodeMenu;
import dev.recursivecraft.network.PowerNodePayloads;
import guideme.GuidesCommon;
import guideme.PageAnchor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/** Current compact AE primitives, shared drawing and hit geometry, native GuideME entry. */
public final class PowerNodeScreen extends AbstractContainerScreen<PowerNodeMenu> {
    private static final int LEFT=10,RIGHT=226,VALUE=94,MODE_Y=76,POLICY_Y=102,CONVERT_Y=122,LIMIT_Y=142,FACES_Y=156,RESERVE_Y=182;
    private static final int HELP_X=-28,HELP_Y=0,HELP_INSET_X=3,HELP_INSET_Y=4;
    private int footerY(){return input()?184:208;}
    private CompoundTag state=new CompoundTag();
    private boolean renaming,faces;
    private EditBox name,limit,reserve;
    private Button guide;
    private int draftSides;
    private boolean input(){return state.getBoolean("input");}
    private boolean popup(){return renaming||faces;}
    private String displayName(){String n=state.getString("name");return n.isBlank()?Component.translatable(input()?"block.recursivecraft.power_input":"block.recursivecraft.power_output").getString():n;}
    public PowerNodeScreen(PowerNodeMenu menu,Inventory inv,Component title){super(menu,inv,title);imageWidth=236;imageHeight=230;inventoryLabelY=10000;if(menu.node!=null)state=menu.node.snapshot();}
    public static void receive(PowerNodePayloads.State packet){if(Minecraft.getInstance().screen instanceof PowerNodeScreen s&&s.menu.containerId==packet.menu()){
        s.state=packet.data();s.updateFields();}}
    private void updateFields(){if(limit==null)return;
        imageHeight=input()?206:230;topPos=(height-imageHeight)/2;
        limit.setPosition(leftPos+VALUE,topPos+LIMIT_Y);reserve.setPosition(leftPos+VALUE,topPos+RESERVE_Y);
        name.setPosition(leftPos+34,topPos+112);guide.setPosition(leftPos+HELP_X+HELP_INSET_X,topPos+HELP_Y+HELP_INSET_Y);
        if(!limit.isFocused())limit.setValue(Integer.toString(state.getInt("limit")));
        if(!reserve.isFocused())reserve.setValue(Long.toString((long)state.getDouble("reserve")));
        limit.visible=!popup()&&!state.getBoolean("unlimited");limit.active=limit.visible;
        reserve.visible=!popup()&&!input()&&!state.getBoolean("smartReserve");reserve.active=reserve.visible;
        guide.active=!popup();
    }
    private void action(String action,String text,int value){PacketDistributor.sendToServer(new PowerNodePayloads.Action(menu.containerId,action,text,value));}
    @Override protected void init(){super.init();
        limit=ProjectionUi.edit(leftPos+VALUE,topPos+LIMIT_Y,96,9,Component.literal("传输上限"));limit.setFilter(s->s.isEmpty()||s.matches("[0-9]{1,7}"));limit.setMaxLength(7);addRenderableWidget(limit);
        reserve=ProjectionUi.edit(leftPos+VALUE,topPos+RESERVE_Y,64,9,Component.literal("AE 预留电量"));reserve.setFilter(s->s.isEmpty()||s.matches("[0-9]{1,10}"));reserve.setMaxLength(10);addRenderableWidget(reserve);
        ((CompactUpgradeEditBox)limit).setBaselineOffset(1);((CompactUpgradeEditBox)reserve).setBaselineOffset(1);
        name=ProjectionUi.edit(leftPos+34,topPos+112,168,9,Component.literal("节点名称"));name.setMaxLength(48);name.visible=false;addWidget(name);
        guide=addRenderableWidget(new Button(leftPos+HELP_X+HELP_INSET_X,topPos+HELP_Y+HELP_INSET_Y,24,24,Component.literal("节点指南"),b->openGuide(),supplier->supplier.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float p){AeUi.button(g,getX(),getY(),24,24,active&&isHovered());AeUi.icon(g,getX()+4,getY()+2,176,0);}
        });guide.setTooltip(Tooltip.create(Component.literal("节点指南")));updateFields();
    }
    private void openGuide(){commit();if(minecraft!=null&&minecraft.player!=null)GuidesCommon.openGuide(minecraft.player,GuideItem.GUIDE_ID,PageAnchor.page(ResourceLocation.parse("recursivecraft:power_nodes.md")));}
    private boolean hit(double mx,double my,int x,int y,int w,int h){return mx>=leftPos+x&&mx<leftPos+x+w&&my>=topPos+y&&my<topPos+y+h;}
    private void text(GuiGraphics g,String text,int x,int y){boolean numeric=text.codePoints().allMatch(c->c<128)&&text.chars().anyMatch(Character::isDigit);JoinedUpgradeSidecar.drawText(g,text,leftPos+x,topPos+y+(numeric?1:0),AeUi.TEXT);}
    private int buttonWidth(String... labels){int w=24;for(String label:labels)w=Math.max(w,ProjectionUi.buttonWidth(label));return w;}
    private int rightButtonWidth(String kind){return switch(kind){case "rename"->buttonWidth("重命名");case "faces"->buttonWidth("全部方向","6 个方向");case "reserve"->buttonWidth("自动","手动");default->buttonWidth("关闭");};}
    private int rightEdge(String kind){return kind.equals("rename")?RIGHT-31:RIGHT;}
    private boolean enableHit(double mx,double my){return hit(mx,my,RIGHT-24,8,25,16);}
    private void rightButton(GuiGraphics g,String label,String kind,int y,int mx,int my){int w=rightButtonWidth(kind);ProjectionUi.drawButton(g,leftPos+rightEdge(kind)-w,topPos+y,w,18,label,hit(mx,my,rightEdge(kind)-w,y,w,18),true);}
    private boolean rightHit(double mx,double my,String kind,int y){int w=rightButtonWidth(kind);return hit(mx,my,rightEdge(kind)-w,y,w,18);}
    private int switchX(String label,int x){return x+font.width(label)+8;}
    private boolean switchHit(double mx,double my,String label,int x,int y){return hit(mx,my,switchX(label,x)-1,y-3,25,16);}
    private void toggle(GuiGraphics g,String label,int x,int y,boolean on,int mx,int my){text(g,label,x,y);AeUi.toggle(g,leftPos+switchX(label,x),topPos+y-2,on,switchHit(mx,my,label,x,y));}
    private String[] modes(){return input()?new String[]{"AE","FE","自动"}:new String[]{"AE","FE"};}
    private int modeWidth(){return input()?buttonWidth("AE","FE","自动"):buttonWidth("AE","FE");}
    private int modeX(int i){int count=modes().length;return RIGHT-(modeWidth()*count+6*(count-1))+i*(modeWidth()+6);}
    private String titleLabel(){return font.plainSubstrByWidth(displayName(),rightEdge("rename")-rightButtonWidth("rename")-LEFT-8);}
    @Override public void render(GuiGraphics g,int mx,int my,float partial){super.render(g,mx,my,partial);
        if(popup()){
            g.pose().pushPose();g.pose().translate(0,0,200);AeUi.panel(g,leftPos+18,topPos+76,200,renaming?90:108);text(g,renaming?"重命名":"节点方向",30,88);
            if(renaming){name.render(g,mx,my,partial);ProjectionUi.drawButton(g,leftPos+166,topPos+140,40,18,"确定",hit(mx,my,166,140,40,18),true);}
            else {String[] labels={"下","上","北","南","西","东"};for(int i=0;i<6;i++)ProjectionUi.drawButton(g,leftPos+30+(i%3)*60,topPos+108+(i/3)*24,56,18,labels[i],hit(mx,my,30+(i%3)*60,108+(i/3)*24,56,18),true);
                for(int i=0;i<6;i++)if((draftSides&(1<<i))!=0)markSelected(g,30+(i%3)*60,108+(i/3)*24,56);
                ProjectionUi.drawButton(g,leftPos+166,topPos+158,40,18,"确定",hit(mx,my,166,158,40,18),true);}
            g.pose().popPose();
        }else {renderTooltip(g,mx,my);renderHints(g,mx,my);}
    }
    private void markSelected(GuiGraphics g,int x,int y,int w){
        g.fill(leftPos+x+3,topPos+y+14,leftPos+x+w-3,topPos+y+16,0xFF205575);
    }
    private String sourceLabel(){
        if(!state.getBoolean("connected"))return "未连接";
        if(!state.getBoolean("enabled"))return "已暂停";
        double fe=state.getDouble("sourceFeRate"),ae=state.getDouble("sourceAeRate");
        if(!Double.isFinite(fe)||!Double.isFinite(ae))return "采样中";
        if(fe>0&&ae>0)return "网络 FE + AE";
        if(ae>0)return "AE 补供";
        if(fe>0)return "网络 FE";
        return state.getDouble("outputRate")>0?"节点缓冲":"待机";
    }
    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my){
        AeUi.panel(g,leftPos,topPos,imageWidth,imageHeight);AeUi.sideTab(g,leftPos+HELP_X,topPos+HELP_Y,30,34,true);
        text(g,titleLabel(),LEFT,12);rightButton(g,"重命名","rename",8,mx,my);AeUi.toggle(g,leftPos+RIGHT-23,topPos+10,state.getBoolean("enabled"),enableHit(mx,my));
        text(g,input()?"实际输入":"实际输出",LEFT,30);text(g,rate(state.getDouble(input()?"inputRate":"outputRate")),VALUE,30);
        text(g,"节点缓冲",LEFT,46);text(g,compact(state.getDouble("credit"))+" / 1 M FE",VALUE,46);
        g.fill(leftPos+LEFT,topPos+59,leftPos+RIGHT,topPos+62,AeUi.SUNK);g.fill(leftPos+LEFT,topPos+59,leftPos+LEFT+(int)((RIGHT-LEFT)*Math.clamp(state.getDouble("credit")/1_000_000,0,1)),topPos+62,0xFF7AACA4);
        text(g,input()?"累计输入":"取电来源",LEFT,66);text(g,input()?compact(state.getLong("totalInput"))+" FE":sourceLabel(),VALUE,66);
        text(g,input()?"接收能源":"输出能源",LEFT,MODE_Y+6);for(int i=0;i<modes().length;i++){
            boolean selected=input()?state.getInt("mode")==i:(i==0?state.getInt("mode")==0:state.getInt("mode")!=0);
            ProjectionUi.drawButton(g,leftPos+modeX(i),topPos+MODE_Y,modeWidth(),18,modes()[i],hit(mx,my,modeX(i),MODE_Y,modeWidth(),18),true);
            if(selected)markSelected(g,modeX(i),MODE_Y,modeWidth());
        }
        if(input()){text(g,"存入顺序",LEFT,POLICY_Y);text(g,"FE 优先，AE 其次",VALUE,POLICY_Y);}
        else {text(g,"智能补供",LEFT,POLICY_Y);AeUi.toggle(g,leftPos+switchX("智能补供",LEFT),topPos+POLICY_Y-2,state.getInt("mode")==2,state.getInt("mode")!=0&&switchHit(mx,my,"智能补供",LEFT,POLICY_Y));}
        toggle(g,"自动转换",LEFT,CONVERT_Y,state.getBoolean("convert"),mx,my);
        toggle(g,"无上限",LEFT,LIMIT_Y,state.getBoolean("unlimited"),mx,my);
        if(state.getBoolean("unlimited"))text(g,"不限速",VALUE,LIMIT_Y);else text(g,"FE/t",202,LIMIT_Y);
        text(g,input()?"输入方向":"输出方向",LEFT,FACES_Y+6);rightButton(g,state.getInt("sides")==63?"全部方向":Integer.bitCount(state.getInt("sides"))+" 个方向","faces",FACES_Y,mx,my);
        if(!input()){
            text(g,"AE 预留",LEFT,RESERVE_Y);if(state.getBoolean("smartReserve"))text(g,compact(state.getDouble("effectiveReserve"))+" AE",VALUE,RESERVE_Y);else text(g,"AE",170,RESERVE_Y);
            rightButton(g,state.getBoolean("smartReserve")?"自动":"手动","reserve",RESERVE_Y-6,mx,my);
        }
        String status=dev.recursivecraft.content.PowerNodeStatus.label(state);
        text(g,status,LEFT,footerY());
    }
    private void renderHints(GuiGraphics g,int mx,int my){
        String[] lines=null;
        if(enableHit(mx,my))lines=new String[]{state.getBoolean("enabled")?"停用节点":"启用节点"};
        else if(input()&&hit(mx,my,LEFT,POLICY_Y-6,RIGHT-LEFT,18))lines=new String[]{"AE 低于预留时，先保障网络运行。","正常先存入 FE 磁盘，未接收的余量转存 AE。","AE 存储包含网络缓冲和能源元件；关闭转换只存 FE。"};
        else if(hit(mx,my,LEFT,footerY()-3,RIGHT-LEFT,14))lines=new String[]{"用已绑定网络的链接器右键节点，可无线接入。","Shift + 右键解除绑定，恢复 AE 线缆接入。","Mekanism 电缆只能传 FE，不能接入 AE 网络。","AE 保底补电："+rate(state.getDouble("maintenanceRate"))};
        else if(hit(mx,my,LEFT,42,RIGHT-LEFT,22))lines=new String[]{"节点中转缓冲，容量 1 M FE。","实时转发时，缓冲为空也可正常供电。"};
        else if(!input()&&hit(mx,my,LEFT,64,RIGHT-LEFT,12))lines=new String[]{"最近一个实际采样窗口的取电来源。","网络 FE："+rate(state.getDouble("sourceFeRate")),"AE 补供："+rate(state.getDouble("sourceAeRate"))+"（FE 等效）"};
        else if(!input()&&hit(mx,my,LEFT,POLICY_Y-3,RIGHT-LEFT,16))lines=new String[]{state.getInt("mode")==0?"选择 FE 输出后可启用智能补供。":"开启后优先使用网络 FE，不足时使用 AE。","AE 补供受自动转换与 AE 预留限制。"};
        else if(hit(mx,my,LEFT,LIMIT_Y-4,RIGHT-LEFT,18))lines=new String[]{input()?"输入速度上限（FE/t）。":"输出速度上限（FE/t）。","无上限取消配置限速，保留原来的数值。","仍受接口、目标接收能力与有限缓冲限制。"};
        else if(!input()&&hit(mx,my,LEFT,RESERVE_Y-6,RIGHT-LEFT,18))lines=state.getBoolean("smartReserve")?new String[]{"自动预留：较高负载 × 20 tick。","网络待机："+compact(state.getDouble("reserveIdle"))+" AE/t","近期耗电："+compact(state.getDouble("reserveWork"))+" AE/t","已扣除节点、玩家及周围机器的 AE 充电消耗。","同网取最高预留，共同保护；低电量优先补电。","点击“自动”可切换为手动数值。"}:new String[]{"手动预留 AE 电量；点击“手动”恢复自动推算。","同网采用最高预留，玩家和机器充电共用保护。","AE 空间不足时，保留对应 FE 作为补电储备。"};
        else if(hit(mx,my,LEFT,MODE_Y,RIGHT-LEFT,18))lines=input()?new String[]{"AE：仅接收外部原生 AE 输入，不抽取本网络。","FE：接收外部 FE；自动：允许两种能源。"}:new String[]{"AE：将磁盘 FE 转为本网络的 AE 电源。","FE：为相邻机器输出 FE。"};
        if(lines!=null)g.renderComponentTooltip(font,java.util.Arrays.stream(lines).map(Component::literal).map(c->(Component)c).toList(),mx,my);
    }
    @Override protected void renderLabels(GuiGraphics g,int mx,int my){}
    private void commitField(EditBox box, String key, int min, int max) {
        if (box == null || !box.isFocused()) return;
        box.setFocused(false);
        String value = box.getValue();
        long n = value.isEmpty() ? -1 : Long.parseLong(value);
        if (n < min || n > max) {
            box.setValue(key.equals("limit") ? Integer.toString(state.getInt(key)) : Long.toString((long)state.getDouble(key)));
            if (minecraft.player != null) minecraft.player.displayClientMessage(Component.literal(
                    (key.equals("limit") ? "传输上限" : "AE 预留") + "：" + min + "～" + max), true);
        } else action(key, "", (int)n);
    }
    private void commit() {
        commitField(limit, "limit", 1, 1_000_000);
        commitField(reserve, "reserve", 0, Integer.MAX_VALUE);
    }
    @Override public boolean mouseClicked(double mx,double my,int b){
        if(popup()){
            if(b!=0)return true;
            if(hit(mx,my,166,renaming?140:158,40,18)){if(renaming)action("rename",name.getValue(),0);else action("sides","",draftSides);closePopup();UpgradeClickSound.play();return true;}
            if(faces)for(int i=0;i<6;i++)if(hit(mx,my,30+(i%3)*60,108+(i/3)*24,56,18)){draftSides^=1<<i;UpgradeClickSound.play();return true;}
            if(renaming){name.mouseClicked(mx,my,b);setFocused(name);}return true;
        }
        if(b!=0)return super.mouseClicked(mx,my,b);
        if(limit.visible&&hit(mx,my,VALUE-4,LIMIT_Y-4,104,17)){if(reserve.isFocused())commit();limit.setFocused(true);setFocused(limit);limit.mouseClicked(mx,my,b);return true;}
        if(reserve.visible&&hit(mx,my,VALUE-4,RESERVE_Y-4,72,17)){if(limit.isFocused())commit();reserve.setFocused(true);setFocused(reserve);reserve.mouseClicked(mx,my,b);return true;}
        commit();String action=null;int value=0;
        if(rightHit(mx,my,"rename",8)){renaming=true;name.setValue(displayName());name.visible=true;name.setFocused(true);setFocused(name);}
        else if(enableHit(mx,my)){action="enabled";value=state.getBoolean("enabled")?0:1;}
        else if(switchHit(mx,my,"自动转换",LEFT,CONVERT_Y)){action="convert";value=state.getBoolean("convert")?0:1;}
        else if(switchHit(mx,my,"无上限",LEFT,LIMIT_Y)){action="unlimited";value=state.getBoolean("unlimited")?0:1;}
        else if(!input()&&state.getInt("mode")!=0&&switchHit(mx,my,"智能补供",LEFT,POLICY_Y)){action="mode";value=state.getInt("mode")==2?1:2;}
        else if(rightHit(mx,my,"faces",FACES_Y)){faces=true;draftSides=state.getInt("sides");}
        else if(rightHit(mx,my,"reserve",RESERVE_Y-6)&&!input()){action="smartReserve";value=state.getBoolean("smartReserve")?0:1;}
        else for(int i=0;i<modes().length;i++)if(hit(mx,my,modeX(i),MODE_Y,modeWidth(),18)){action="mode";value=!input()&&i==1&&state.getInt("mode")==2?2:i;}
        if(popup())updateFields();if(action!=null)action(action,"",value);if(action!=null||popup()){UpgradeClickSound.play();return true;}return super.mouseClicked(mx,my,b);
    }
    private void closePopup(){renaming=faces=false;name.visible=false;name.setFocused(false);setFocused(null);updateFields();}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){return popup()||super.mouseScrolled(x,y,dx,dy);}
    @Override public boolean keyPressed(int key,int scan,int mods){if(key==256&&popup()){closePopup();return true;}if(key==257||key==335){if(renaming){action("rename",name.getValue(),0);closePopup();}else if(!popup())commit();return true;}return super.keyPressed(key,scan,mods);}
    @Override public void onClose(){commit();super.onClose();}
    private static String rate(double d){return Double.isFinite(d)?compact(d)+" FE/t":"— FE/t";}
    private static String compact(double d){return d>=1_000_000_000?String.format(java.util.Locale.ROOT,"%.1f G",d/1_000_000_000):d>=1_000_000?String.format(java.util.Locale.ROOT,"%.1f M",d/1_000_000):d>=1000?String.format(java.util.Locale.ROOT,"%.1f k",d/1000):Long.toString((long)d);}
}
