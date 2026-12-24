package dev.recursivecraft.client;

import appeng.api.stacks.*;
import appeng.menu.me.common.GridInventoryEntry;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.runtime.AccelerationTimeText;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.component.ItemLore;
import java.util.List;

/** Inline time controls and a non-extractable balance entry in the native AE repository. */
public final class AccelerationUpgradeClient {
    private static CompoundTag state=new CompoundTag();
    private static int seconds=15;
    private static boolean dragging;
    private static CompactUpgradeEditBox durationBox;
    private static CompactUpgradeEditBox durationBox() {
        if (durationBox == null) {
            durationBox = new CompactUpgradeEditBox(36, 10, Component.literal("秒"));
            durationBox.setPosition(173, 94);
            durationBox.setFilter(value -> value.matches("[0-9]*"));
            durationBox.setMaxLength(2);
        }
        return durationBox;
    }
    public static void receive(CompoundTag value){
        state=value.copy();if(!dragging)seconds=Math.clamp(value.getInt("ticks")/20,1,60);
        if(Minecraft.getInstance().screen instanceof NativeSmeltingTerminal terminal&&terminal.recursivecraft$upgradePage().equals("acceleration"))terminal.recursivecraft$refreshTime();
    }
    public static void clear(){state=new CompoundTag();seconds=15;dragging=false;if(durationBox!=null)durationBox.setFocused(false);}
    /**
     * 是否已收到服务端加速状态。终端「合成执行」页只对**装了加速升级**的玩家下发，所以这个
     * 标志顺带说明了「这台终端到底能不能加速」——没装就还是能拖，但服务端会给出解释文案。
     */
    public static boolean known(){return state.contains("maximum");}
    /** 倍率上限（JDT 配置值向下取 2 的幂）；未收到状态时兜底 2。 */
    public static int maximum(){return Math.max(2,state.getInt("maximum"));}
    /** 「单次时长」按秒计的 tick 数，与加速升级页同一个值。 */
    public static int ticks(){return Math.max(1,state.getInt("ticks"));}
    public static void draw(GuiGraphics g,int mx,int my){
        var font=Minecraft.getInstance().font;
        AeUpgradeStyle.slot(g,20,44);g.renderItem(ModContent.TIME.get().getDefaultInstance(),21,45);
        g.drawString(font,"剩余时间",46,43,AeUpgradeStyle.TEXT,false);
        g.drawString(font,AccelerationTimeText.balance(state.getLong("stored"),state.getBoolean("unlimited")),46,56,AeUpgradeStyle.TEXT,false);
        g.drawString(font,"单次时长",20,78,AeUpgradeStyle.TEXT,false);
        String label=seconds+" 秒";g.drawString(font,label,212-font.width(label),78,AeUpgradeStyle.TEXT,false);
        int thumb=AeScaleSlider.thumb(20,140,(seconds-1)/59d);
        AeUpgradeStyle.inset(g,20,96,140,5,false);g.fill(21,97,thumb+AeUi.SLIDER_KNOB_WIDTH/2,100,AeUpgradeStyle.ACCENT);
        AeScaleSlider.ticks(g,20,96,140,6);
        AeUi.sliderKnob(g,thumb,AeScaleSlider.knobY(96,5),dragging||hit(mx,my,20,87,140,24),true);
        var box=durationBox();
        if(!box.isFocused()&&!box.getValue().equals(Integer.toString(seconds)))box.setValue(Integer.toString(seconds));
        AeUpgradeStyle.inset(g,168,90,44,18,box.isFocused());
        box.render(g,mx,my,0);
        button(g,20,118,92,"时间",!state.getBoolean("fluid_mode"),mx,my);
        button(g,120,118,92,"时间流体",state.getBoolean("fluid_mode"),mx,my);
        String fluid=state.getBoolean("fluid_available")?state.getLong("fluid_stored")+" mB":"未安装 Just Dire Things";
        g.drawString(font,fluid,20,146,AeUpgradeStyle.MUTED,false);
        // 加速选区：与磁铁升级那两颗按钮同一套（创建 → 进世界框选、管理 → 开列表）。

        // 与设计稿 ae_magnet_time_v2 的「V = 对瞄准的机器加速」一致。
        button(g,20,166,92,Component.translatable("gui.recursivecraft.accel_region.create").getString(),false,mx,my);
        button(g,120,166,92,Component.translatable("gui.recursivecraft.accel_region.manage").getString(),false,mx,my);
        String key=RecursiveCraftClient.ACCELERATE_KEY.getTranslatedKeyMessage().getString();
        String hint=Component.translatable("gui.recursivecraft.accel_region.hotkey",key).getString();
        g.drawString(font,hint,20,192,AeUpgradeStyle.MUTED,false);
    }
    private static void button(GuiGraphics g,int x,int y,int w,String label,boolean selected,int mx,int my){
        AeUpgradeStyle.button(g,x,y,w,22,selected||hit(mx,my,x,y,w,22));
        if(selected)g.fill(x+2,y+20,x+w-2,y+21,0xff286c96);
        var font=Minecraft.getInstance().font;g.drawString(font,label,x+(w-font.width(label))/2,y+7,AeUpgradeStyle.TEXT,false);
    }
    public static void click(Screen screen,double x,double y,int button){
        if(button!=0)return;
        if(hit(x,y,168,90,44,18)){durationBox().setFocused(true);durationBox().mouseClicked(x,y,button);return;}
        if(durationBox!=null&&durationBox.isFocused())commitDuration();
        if(hit(x,y,20,87,140,24)){dragging=true;drag(x);return;}
        if(hit(x,y,20,118,92,22)){source(false);return;}
        if(hit(x,y,120,118,92,22)&&state.getBoolean("fluid_available")){source(true);return;}
        // 创建选区：进世界框选（服务端回包会把界面收起来并切到选区模式）——与磁铁那颗同一个动作
        if(hit(x,y,20,166,92,22)){TerminalFeaturesClient.send("accel_region","begin","",0);return;}
        // 管理选区：开那份列表（每行比消磁区域多一根加速条）
        if(hit(x,y,120,166,92,22)){TerminalFeaturesClient.open("accel_region");return;}
    }
    public static void drag(double x){if(dragging){seconds=Math.clamp(1+(int)Math.round(AeScaleSlider.ratio(x,20,140)*59),1,60);durationBox().setValue(Integer.toString(seconds));}}
    public static void release(){if(dragging){dragging=false;TerminalFeaturesClient.send("acceleration","duration","",seconds*20);}}
    public static boolean key(int key,int scan,int modifiers){
        if(durationBox==null||!durationBox.isFocused())return false;
        if(key==257||key==335||key==256)commitDuration();
        else durationBox.keyPressed(key,scan,modifiers);
        return true;
    }
    public static boolean character(char value,int modifiers){
        return durationBox!=null&&durationBox.isFocused()&&durationBox.charTyped(value,modifiers);
    }
    public static void commitDuration(){
        if(durationBox==null||!durationBox.isFocused())return;
        try{seconds=Math.clamp(Integer.parseInt(durationBox.getValue()),1,60);}
        catch(NumberFormatException ignored){}
        durationBox.setValue(Integer.toString(seconds));
        durationBox.setFocused(false);
        sendDuration();
    }
    public static boolean isTime(AEKey key){return key instanceof AEItemKey item&&item.getItem()==ModContent.TIME.get();}
    public static boolean isFluid(AEKey key){return key instanceof AEFluidKey fluid&&net.minecraft.core.registries.BuiltInRegistries.FLUID.getKey(fluid.getFluid()).toString().equals(state.getString("fluid_id"));}
    public static boolean selected(AEKey key){return state.getBoolean("fluid_mode")?isFluid(key):isTime(key);}
    public static void source(boolean fluid){TerminalFeaturesClient.send("acceleration","source","",fluid?1:0);}
    public static void promote(List<GridInventoryEntry> view){
        view.removeIf(entry->isTime(entry.getWhat()));
        var stack=ModContent.TIME.get().getDefaultInstance();
        stack.set(DataComponents.LORE,new ItemLore(List.of(Component.literal("剩余时间："+AccelerationTimeText.balance(state.getLong("stored"),state.getBoolean("unlimited"))))));
        view.addFirst(new GridInventoryEntry(Long.MIN_VALUE,AEItemKey.of(stack),state.getLong("stored")/1000,0,false));
    }
    public static String remainingText(boolean fluid){return fluid?"时间流体："+state.getLong("fluid_stored")+" mB":"剩余储存时间："+AccelerationTimeText.balance(state.getLong("stored"),state.getBoolean("unlimited"));}
    /** 当前扣费方式下「还剩多少可用来加速」的文案，供合成执行页加速条上方实时显示。 */
    public static String remainingText(){return remainingText(state.getBoolean("fluid_mode"));}
    /** 调试/创造模式下时间视为无限，用不同颜色提示。 */
    public static boolean unlimited(){return state.getBoolean("unlimited");}
    /* ── 给侧车面板（AccelerationUpgradePanel）用的只读入口与两个发送动作 ── */
    /** 当前付费资源是不是「时间流体」（另一档就是时间银行）。切换只在 AE 库存里**中键**点资源。 */
    public static boolean fluidMode(){return state.getBoolean("fluid_mode");}
    public static boolean fluidAvailable(){return state.getBoolean("fluid_available");}
    public static long stored(){return state.getLong("stored");}
    public static long fluidStored(){return state.getLong("fluid_stored");}
    /** 加速条（单次时长）当前秒数；拖动中是本地待发值。 */
    public static int seconds(){return seconds;}

    public static void setSeconds(int value){
        int next=Math.clamp(value,1,60);
        int before=tierFor(seconds);
        seconds=next;
        int tier=tierFor(next);
        if(tier!=before) AccelerationSound.engage(1<<tier,null);
    }
    /** 条上位置（秒）→ 加速音的档位（1..8）。 */
    private static int tierFor(int seconds){return 1+(Math.clamp(seconds,1,60)-1)*7/59;}
    /** 松手才发包：与旧页面同一条动作（{@code duration}，单位是 tick）。 */
    public static void sendDuration(){TerminalFeaturesClient.send("acceleration","duration","",seconds*20);}
    private static boolean hit(double x,double y,int l,int t,int w,int h){return x>=l&&x<l+w&&y>=t&&y<t+h;}
}
