package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import static dev.recursivecraft.client.UpgradePageGeometry.*;
import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import dev.recursivecraft.runtime.CraftResource;
import dev.recursivecraft.runtime.ExperienceMath;
import appeng.client.gui.AEBaseScreen;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** Legacy native drawers only; migrated pages are exclusively handled by current compact panels. */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT,
        bus = EventBusSubscriber.Bus.GAME)
public final class NativeSmeltingTerminalPanel {
    private static final int SLOT = 18;
    private static final int GAP = 18;
    private static final Map<AbstractContainerScreen<?>, Integer> MAGNET_PAGES = new WeakHashMap<>();

    private static int pointerX, pointerY;
    private static final Map<AbstractContainerScreen<?>, Boolean> COLLAPSED = new WeakHashMap<>();
    private static final Map<AbstractContainerScreen<?>, Boolean> CAPTURED = new WeakHashMap<>();
    private static final Map<AbstractContainerScreen<?>, UpgradeValueControls> VALUES = new WeakHashMap<>();
    private static final Map<AbstractContainerScreen<?>, String> LAST_PAGE = new WeakHashMap<>();
    private static final Map<AbstractContainerScreen<?>, Long> OPENED = new WeakHashMap<>();
    private NativeSmeltingTerminalPanel() { }

    public static UpgradeConsoleLayout layout(AbstractContainerScreen<?> screen, NativeSmeltingTerminal terminal) {
        if (COLLAPSED.getOrDefault(screen,false))
            return new UpgradeConsoleLayout(screen.width-54,screen.height-26,48,20,1,true);
        int right=screen.getGuiLeft()+screen.getXSize();
        int occupied=right+48;
        for (var child:screen.children()) {
            if (child instanceof net.minecraft.client.gui.components.AbstractWidget widget
                    && widget.getX()>=right-2 && widget.getX()<right+160)
                occupied=Math.max(occupied,widget.getX()+widget.getWidth());
        }
        return UpgradeConsoleLayout.calculate(screen.width,screen.height,
                occupied+8-56,screen.getGuiTop(),contentHeight(terminal.recursivecraft$upgradePage()));
    }

    @SubscribeEvent public static void init(ScreenEvent.Init.Post event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen) { LAST_PAGE.remove(screen); VALUES.remove(screen); COLLAPSED.remove(screen); CAPTURED.remove(screen); }
    }

    @SubscribeEvent public static void key(ScreenEvent.KeyPressed.Pre event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen && sidecarOpen(screen)) return;
        if(event.getScreen() instanceof NativeSmeltingTerminal terminal
                && terminal.recursivecraft$upgradePage().equals("acceleration")
                && AccelerationUpgradeClient.key(event.getKeyCode(),event.getScanCode(),event.getModifiers())){
            event.setCanceled(true);return;
        }
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen && VALUES.containsKey(screen)
                && VALUES.get(screen).key(event.getKeyCode(),event.getScanCode(),event.getModifiers())) {
            event.setCanceled(true); return;
        }
        if (event.getKeyCode()==256 && event.getScreen() instanceof NativeSmeltingTerminal terminal
                && terminal.recursivecraft$isUpgradeOpen()) {
            terminal.recursivecraft$openUpgrade(""); event.setCanceled(true);
        }
    }

    @SubscribeEvent public static void character(ScreenEvent.CharacterTyped.Pre event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen && sidecarOpen(screen)) return;
        if(event.getScreen() instanceof NativeSmeltingTerminal terminal
                && terminal.recursivecraft$upgradePage().equals("acceleration")
                && AccelerationUpgradeClient.character(event.getCodePoint(),event.getModifiers())){
            event.setCanceled(true);return;
        }
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen && VALUES.containsKey(screen)
                && VALUES.get(screen).character(event.getCodePoint(),event.getModifiers())) event.setCanceled(true);
    }
    @SubscribeEvent public static void released(ScreenEvent.MouseButtonReleased.Pre event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen && sidecarOpen(screen)) return;
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen
                && CAPTURED.remove(screen) != null) {
            AccelerationUpgradeClient.release();
            if (VALUES.containsKey(screen)) VALUES.get(screen).release();
            event.setCanceled(true);
        }
    }
    @SubscribeEvent public static void dragged(ScreenEvent.MouseDragged.Pre event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen && sidecarOpen(screen)) return;
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen
                && screen instanceof NativeSmeltingTerminal terminal && CAPTURED.containsKey(screen)) {
            if(terminal.recursivecraft$upgradePage().equals("acceleration")){AccelerationUpgradeClient.drag(layout(screen,terminal).localX(event.getMouseX()));event.setCanceled(true);return;}
            if(terminal.recursivecraft$upgradePage().equals("tools"))return;
            if (VALUES.containsKey(screen)) VALUES.get(screen).drag(layout(screen,terminal).localX(event.getMouseX()));
            event.setCanceled(true);
        }
    }
    @SubscribeEvent public static void scroll(ScreenEvent.MouseScrolled.Pre event) {
        if (event.getScreen() instanceof AbstractContainerScreen<?> screen
                && screen instanceof NativeSmeltingTerminal terminal && terminal.recursivecraft$isUpgradeOpen()
                && !sidecarOpen(screen)
                && layout(screen,terminal).contains(event.getMouseX(),event.getMouseY())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void render(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)
                || !(screen instanceof NativeSmeltingTerminal terminal)
                || !terminal.recursivecraft$isUpgradeOpen()) return;
        // 磁铁页由附加面板自己画（它比抽屉宽，且是同一份数据的另一套版式）——抽屉让位，别叠两层
        if (sidecarOpen(screen)) return;
        draw(screen, terminal, event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
    }

    @SubscribeEvent
    public static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)
                || !(screen instanceof NativeSmeltingTerminal terminal)
                || !terminal.recursivecraft$isUpgradeOpen()) return;
        String page = terminal.recursivecraft$upgradePage();
        // 附加面板（磁铁 352 宽那套 / 照明 260 宽那套）开着时，抽屉的 render / click / scroll
        // 三处都要闭嘴，**判据是面板自己的 isOpenOn(screen)**，不是 upgradePage ——
        // 侧车这条路线不设页（规范 02 的两条硬口径之二），查 upgradePage 会漏掉这种情况：
        // 抽屉停在别的页上、侧车又开着 → 两套 UI 叠在一起。
        if (sidecarOpen(screen)) return;
        UpgradeConsoleLayout layout=layout(screen,terminal);
        if (!layout.contains(event.getMouseX(),event.getMouseY())) {
            if (VALUES.containsKey(screen)) VALUES.get(screen).blur();
            if (!layout.docked() && ToolUpgradeClient.silkDropArea(screen)==null) COLLAPSED.put(screen,true);
            return;
        }
        double mx=layout.localX(event.getMouseX()),my=layout.localY(event.getMouseY());
        // ★ 加速页那根「单次时长」条**不补点击音**：它的反馈是那一记「加速」铁木琴

        boolean onAccelBar=page.equals("acceleration") && hover(mx,my,20,87,140,24);
        if (!onAccelBar) UpgradeClickSound.play();
        CAPTURED.put(screen,true);
        if (COLLAPSED.getOrDefault(screen,false)) {
            COLLAPSED.put(screen,false); event.setCanceled(true); return;
        }
        if (event.getButton()==0 && hover(mx,my,178,12,20,20)) {
            if (VALUES.containsKey(screen)) VALUES.get(screen).blur();
            COLLAPSED.put(screen,true); event.setCanceled(true); return;
        }
        if (hover(mx,my,202,12,20,20)) {
            if (VALUES.containsKey(screen)) VALUES.get(screen).blur();
            event.setCanceled(true); terminal.recursivecraft$openUpgrade(""); return;
        }
        Bounds b = bounds(screen, terminal, page);
        event.setCanceled(true);
        if(page.equals("acceleration")){AccelerationUpgradeClient.click(screen,mx,my,event.getButton());return;}
        if(page.equals("tools")){ToolUpgradeClient.click(screen,mx,my,event.getButton());return;}
        if (event.getButton() != 0 && event.getButton() != 1) return;
        NetworkLinkerUpgradePayloads.State state = terminal.recursivecraft$upgradeState();
        if (state == null) return;
        if (event.getButton()==1) {
            if (page.equals("smelting")) clickSmeltingSlots(screen,state,b,mx,my,true);
            else if(page.equals("smithing") || page.equals("stonecutting")) clickWorkstationSlots(screen,page,state,mx,my,true);
            return;
        }
        if (controls(screen,page,state).click(mx,my)) return;
        if (page.equals("lighting")) clickLighting(screen,state,b,mx,my);
        else if (page.equals("smelting")) clickSmelting(screen, state, b, mx, my);
        if (page.equals("fluid")) clickFluid(screen, state, b, mx, my);
        else if (page.equals("magnet")) clickMagnet(screen, state, b, mx, my);
        else if (page.equals("feeding")) clickFeeding(screen, state, b, mx, my);
        else if (page.equals("anvil") || page.equals("smithing") || page.equals("stonecutting")) {
            clickWorkstation(screen, page, state, b, mx, my);
        }
    }

    private static void draw(AbstractContainerScreen<?> screen, NativeSmeltingTerminal terminal,
                             GuiGraphics g, int mouseX, int mouseY) {
        String page = terminal.recursivecraft$upgradePage();
        Bounds b = bounds(screen, terminal, page);
        NetworkLinkerUpgradePayloads.State state = terminal.recursivecraft$upgradeState();
        UpgradeConsoleLayout layout=layout(screen,terminal);
        if (COLLAPSED.getOrDefault(screen,false)) {
            smallButton(g,layout.x(),layout.y(),48,20,"功能",true); return;
        }
        if (!page.equals(LAST_PAGE.put(screen,page))) OPENED.put(screen,net.minecraft.Util.getMillis());
        float enter=Math.min(1F,(net.minecraft.Util.getMillis()-OPENED.getOrDefault(screen,0L))/220F);
        
        g.pose().pushPose(); g.pose().translate(layout.x(),layout.y(),100);
        g.pose().scale(layout.scale(),layout.scale(),1);
        mouseX=(int)layout.localX(mouseX); mouseY=(int)layout.localY(mouseY);
        pointerX=mouseX; pointerY=mouseY;
        int fullHeight=b.height()+76;
        g.fill(3,4,235,fullHeight+4,0x55080c18);
        AeUpgradeStyle.panel(g,0,0,232,fullHeight);
        g.drawString(screen.getMinecraft().font,
                Component.translatable("gui.recursivecraft.linker_upgrade."+page),14,18,AeUpgradeStyle.TEXT,false);
        if(state==null&&!page.equals("tools")&&!page.equals("acceleration"))g.drawString(screen.getMinecraft().font,"连接中…",14,36,AeUpgradeStyle.MUTED,false);
        smallButton(g,178,12,20,20,"−",true);
        AeUpgradeStyle.returnTab(g,202,12,hover(mouseX,mouseY,202,12,20,20));

        switch (page) {
            case "acceleration" -> AccelerationUpgradeClient.draw(g,mouseX,mouseY);
            case "tools" -> ToolUpgradeClient.draw(g,mouseX,mouseY);
            case "smelting" -> drawSmelting(screen, state, b, g, mouseX, mouseY);
            case "fluid" -> drawFluid(screen, state, b, g);
            case "experience" -> drawExperience(screen, state, b, g);
            case "magnet" -> drawMagnet(screen, state, b, g);
            case "feeding" -> drawFeeding(screen, state, b, g);
            case "lighting" -> drawLighting(screen,state,b,g);
            case "anvil", "smithing", "stonecutting" ->
                    drawWorkstation(screen, page, state, b, g, mouseX, mouseY);
            default -> { }
        }
        if (state != null) { controls(screen,page,state).sync(state); controls(screen,page,state).render(g,mouseX,mouseY); }
        if (!screen.getMenu().getCarried().isEmpty() && mouseX>=0 && mouseX<232 && mouseY>=0 && mouseY<fullHeight) {
            g.pose().translate(0,0,200);
            g.renderItem(screen.getMenu().getCarried(),mouseX-8,mouseY-8);
            g.renderItemDecorations(screen.getMinecraft().font,screen.getMenu().getCarried(),mouseX-8,mouseY-8);
        }
        g.pose().popPose();
    }

    private static void drawSmelting(AbstractContainerScreen<?> screen,
                                     NetworkLinkerUpgradePayloads.State state, Bounds b,
                                     GuiGraphics g, int mouseX, int mouseY) {
        int controlsX = TOGGLE_X;
        boolean refill = state != null && state.smeltRefill();
        boolean distribute = state != null && state.smeltDistribute();
        boolean send = state != null && state.smeltSend();
        toggle(g, controlsX, TOGGLE_Y, TOGGLE_WIDTH, 16, "自动补充", refill);
        toggle(g, controlsX + TOGGLE_STEP, TOGGLE_Y, TOGGLE_WIDTH, 16, "自动均分", distribute);
        toggle(g, controlsX + 2*TOGGLE_STEP, TOGGLE_Y, TOGGLE_WIDTH, 16, "回传网络", send);

        drawSmeltInputRow(screen, state, b, g, mouseX, mouseY, 0, INPUT_Y);
        drawSmeltInputRow(screen, state, b, g, mouseX, mouseY, 9, INPUT_Y + SLOT);
        drawBurning(g,state,b.slotsX(),INPUT_Y+2*SLOT+4);
        drawSmeltOutputRow(screen, state, b, g, mouseX, mouseY, 0, OUTPUT_Y);
        drawSmeltOutputRow(screen, state, b, g, mouseX, mouseY, 9, OUTPUT_Y + SLOT);

        int heatY = HEAT_Y;
        g.drawString(screen.getMinecraft().font, "加热条件", b.slotsX(), heatY - 14, AeUpgradeStyle.TEXT, false);
        for (int i = 0; i < 6; i++) {
            int x = b.slotsX() + i * GAP;
            slot(g, x, heatY);
            if (state == null || i >= state.smeltHeat().size() || state.smeltHeat().get(i).isBlank()) continue;
            ItemStack icon = icon(screen, state.smeltHeat().get(i));
            if (!icon.isEmpty()) g.renderItem(icon, x + 1, heatY + 1);
            if (hover(mouseX, mouseY, x, heatY, SLOT, SLOT) && !icon.isEmpty()) {
                g.renderTooltip(screen.getMinecraft().font, icon, mouseX, mouseY);
            }
        }
    }

    private static void drawBurning(GuiGraphics g,NetworkLinkerUpgradePayloads.State state,int x,int y) {
        boolean burning=state!=null && state.smeltInputCounts().stream().anyMatch(count->count>0)
                && state.smeltProgress().stream().anyMatch(progress->progress>0);
        if(!burning) {
            g.fill(x,y+5,x+162,y+7,AeUpgradeStyle.SLOT);
            return;
        }
        g.fill(x,y,x+162,y+11,0xff676078);
        double time=net.minecraft.Util.getMillis()/110.0;
        for(int column=0;column<81;column++) {
            int height=3+(int)(5*(.5+.5*Math.sin(time+column*.63)*Math.sin(time*.57+column*.27)));
            int px=x+column*2;
            g.fill(px,y+10-height,px+2,y+10,0xffff6b28);
            g.fill(px,y+11-Math.max(1,height/2),px+2,y+10,0xffffd966);
        }
        for(int i=0;i<8;i++) {
            int px=x+(i*23+(int)(time*2))%160;
            int py=y+9-(int)(time+i*2)%9;
            g.fill(px,py,px+1,py+1,0xffffecc0);
        }
    }

    private static void drawSmeltInputRow(AbstractContainerScreen<?> screen,
                                          NetworkLinkerUpgradePayloads.State state, Bounds b,
                                          GuiGraphics g, int mouseX, int mouseY,
                                          int offset, int y) {
        if (offset == 0) g.drawString(screen.getMinecraft().font, "原料", b.slotsX(), y - 14, AeUpgradeStyle.TEXT, false);
        for (int col = 0; col < 9; col++) {
            int x = b.slotsX() + col * GAP;
            int index = offset + col;
            slot(g, x, y);
            if (state == null || index >= state.smeltInputs().size()
                    || state.smeltInputs().get(index).isBlank() || index>=state.smeltInputCounts().size()
                    || state.smeltInputCounts().get(index)<=0) continue;
            String wire = state.smeltInputs().get(index);
            ItemStack icon = icon(screen, wire);
            if (!icon.isEmpty()) g.renderItem(icon, x + 1, y + 1);
            if (index < state.smeltProgress().size()) {
                int total = smeltingTime(screen, wire);
                int fill = Math.min(14, Math.round(state.smeltProgress().get(index) * 14.0F / total));
                g.fill(x + 2, y + 15, x + 16, y + 17, 0xFF4F5368);
                if (fill > 0) g.fill(x + 2, y + 15, x + 2 + fill, y + 17, 0xFF25BFE0);
            }
            if (!icon.isEmpty() && index < state.smeltInputCounts().size()) {
                icon.setCount(state.smeltInputCounts().get(index));
                g.renderItemDecorations(screen.getMinecraft().font, icon, x + 1, y + 1);
            }
            if (hover(mouseX, mouseY, x, y, SLOT, SLOT) && !icon.isEmpty()) {
                g.renderTooltip(screen.getMinecraft().font, icon, mouseX, mouseY);
            }
        }
    }

    private static void drawSmeltOutputRow(AbstractContainerScreen<?> screen,
                                           NetworkLinkerUpgradePayloads.State state, Bounds b,
                                           GuiGraphics g, int mouseX, int mouseY,
                                           int offset, int y) {
        if (offset == 0) g.drawString(screen.getMinecraft().font, "输出", b.slotsX(), y - 14, AeUpgradeStyle.TEXT, false);
        for (int col = 0; col < 9; col++) {
            int x = b.slotsX() + col * GAP;
            int index = offset + col;
            slot(g, x, y);
            if (state == null || index >= state.smeltOutputs().size()) continue;
            NetworkLinkerUpgradePayloads.ResourceView output = state.smeltOutputs().get(index);
            ItemStack icon = icon(screen, output.resource());
            if (!icon.isEmpty()) g.renderItem(icon, x + 1, y + 1);
            drawAmount(screen, g, output.amount(), x, y);
            if (hover(mouseX, mouseY, x, y, SLOT, SLOT) && !icon.isEmpty()) {
                g.renderTooltip(screen.getMinecraft().font, icon, mouseX, mouseY);
            }
        }
    }

    private static void clickSmelting(AbstractContainerScreen<?> screen,
                                      NetworkLinkerUpgradePayloads.State state, Bounds b,
                                      double mouseX, double mouseY) {
        int controlsX = TOGGLE_X;
        if (hover(mouseX, mouseY, controlsX, TOGGLE_Y, TOGGLE_WIDTH, 16)) {
            syncSmelting(!state.smeltRefill(), state.smeltDistribute(), state.smeltSend()); return;
        }
        if (hover(mouseX, mouseY, controlsX + TOGGLE_STEP, TOGGLE_Y, TOGGLE_WIDTH, 16)) {
            syncSmelting(state.smeltRefill(), !state.smeltDistribute(), state.smeltSend()); return;
        }
        if (hover(mouseX, mouseY, controlsX + 2*TOGGLE_STEP, TOGGLE_Y, TOGGLE_WIDTH, 16)) {
            syncSmelting(state.smeltRefill(), state.smeltDistribute(), !state.smeltSend()); return;
        }
        clickSmeltingSlots(screen,state,b,mouseX,mouseY,false);
    }

    private static void clickSmeltingSlots(AbstractContainerScreen<?> screen,
            NetworkLinkerUpgradePayloads.State state,Bounds b,double mouseX,double mouseY,boolean single) {
        ItemStack carried = screen.getMenu().getCarried();
        int input = slotIndex(mouseX, mouseY, INPUT_Y, ROWS, COLUMNS);
        if (input >= 0) {
            if (carried.isEmpty()) configure("smelting", single ? "smelt_take_input_half" : "smelt_take_input", "", input);
            else PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.PlaceCarried("smelting","input",input,single));
            return;
        }
        int output = slotIndex(mouseX, mouseY, OUTPUT_Y, ROWS, COLUMNS);
        if (output >= 0 && output < state.smeltOutputs().size()) {
            if (!single || carried.isEmpty())
                configure("smelting", single ? "smelt_take_half" : "smelt_take", state.smeltOutputs().get(output).resource(), output);
            return;
        }
        int heat = slotIndex(mouseX, mouseY, HEAT_Y, 1, 6);
        if (heat >= 0) {
            if (carried.isEmpty()) configure("smelting", "smelt_clear_heat", "", heat);
            else place("smelting", "heat", heat);
        }
    }

    private static void drawFluid(AbstractContainerScreen<?> screen,
                                  NetworkLinkerUpgradePayloads.State state, Bounds b, GuiGraphics g) {
        if (state == null) return;
        toggle(g, b.x() + b.width() - 68, b.y() + 3, 62, 16, "吸收液体", state.fluidEnabled());
        int y = b.y() + 32;
        g.drawString(screen.getMinecraft().font, "筛选", b.x() + 6, y + 5, AeUpgradeStyle.TEXT, false);
        slot(g, b.x() + 36, y);
        if (!state.fluidFilter().isBlank()) {
            drawResourceIcon(screen, g, state.fluidFilter(), b.x() + 37, y + 1);
            g.drawString(screen.getMinecraft().font,
                    screen.getMinecraft().font.plainSubstrByWidth(displayName(state.fluidFilter()),b.width()-65),
                    b.x() + 59, y + 5, AeUpgradeStyle.TEXT, false);
        }
    }

    private static void clickFluid(AbstractContainerScreen<?> screen,
                                   NetworkLinkerUpgradePayloads.State state, Bounds b,
                                   double mouseX, double mouseY) {
        if (hover(mouseX, mouseY, b.x() + b.width() - 68, b.y() + 3, 62, 16)) {
            configure("fluid", "fluid", state.fluidFilter(), state.fluidEnabled() ? 0 : 1);
            return;
        }
        if (!hover(mouseX, mouseY, b.x() + 36, b.y() + 32, 18, 18)) return;
        if (screen.getMenu().getCarried().isEmpty()) {
            configure("fluid", "fluid", "", state.fluidEnabled() ? 1 : 0);
        } else place("fluid", "filter", 0);
    }

    private static void drawExperience(AbstractContainerScreen<?> screen,
                                       NetworkLinkerUpgradePayloads.State state, Bounds b, GuiGraphics g) {
        if (state == null) return;
        var font = screen.getMinecraft().font;
        g.drawString(font, "维持等级", b.x() + 6, b.y() + 10, AeUpgradeStyle.TEXT, false);
        // 拖动条（0~100）由 UpgradeValueControls 画在同一行的 20,80 处，右侧是可直接改的数字框。
        g.drawString(font,
                Component.translatable("gui.recursivecraft.linker_upgrade.xp_stored", compact(state.networkXp())),
                b.x() + 6, b.y() + 62, AeUpgradeStyle.MUTED, false);
        g.drawString(font,
                Component.translatable("gui.recursivecraft.linker_upgrade.xp_withdrawable",
                        ExperienceMath.levelForPoints(state.networkXp())),
                b.x() + 6, b.y() + 78, AeUpgradeStyle.TEXT, false);
    }

    private static UpgradeValueControls controls(AbstractContainerScreen<?> screen,String page,NetworkLinkerUpgradePayloads.State state) {
        UpgradeValueControls result=VALUES.get(screen);
        if (result==null || !result.page.equals(page)) {
            if (result!=null) result.blur();
            result=new UpgradeValueControls(page,state); VALUES.put(screen,result);
        }
        return result;
    }
    private static void drawMagnet(AbstractContainerScreen<?> screen,
            NetworkLinkerUpgradePayloads.State state,Bounds b,GuiGraphics g) {
        if (state==null) return;
        var font=screen.getMinecraft().font;
        // 版式照设计稿 ae_magnet_time_v2 的磁铁面板，按抽屉 232 宽重排（不是另画一套）
        // ★ y 从 58 起：抽屉自带标题栏（「磁铁升级」在 y14~40），第一行压上去就叠字了
        g.drawString(font,"吸附开关",20,58,AeUpgradeStyle.TEXT,false);
        toggle(g,20,76,160,18,"磁铁吸附",state.magnetEnabled());
        toggle(g,20,100,160,18,"送入 AE 网络",state.magnetToAe());
        toggle(g,20,124,160,18,"吸附带 NBT 物品",state.magnetNbt());
        g.fill(14,148,218,149,AeUpgradeStyle.LIGHT);
        g.drawString(font,"吸附范围",20,156,AeUpgradeStyle.TEXT,false);
        rangeRow(g,screen,20,168,"半径",state.magnetRadius()+" 格",state.magnetRadius(),1,32);
        rangeRow(g,screen,120,168,"间隔",state.magnetInterval()+" 刻",state.magnetInterval(),1,40);
        g.fill(14,228,218,229,AeUpgradeStyle.LIGHT);
        g.drawString(font,"名单标记",20,236,AeUpgradeStyle.TEXT,false);
        smallButton(g,116,232,46,18,state.magnetWhitelist()?"白名单":"黑名单",true);
        smallButton(g,166,232,52,18,"编辑名单",true);
        g.drawString(font,state.magnetFilter().size()+" / 64 条",20,258,AeUpgradeStyle.MUTED,false);
        g.fill(14,272,218,273,AeUpgradeStyle.LIGHT);
        g.drawString(font,"消磁禁区",20,280,AeUpgradeStyle.TEXT,false);
        g.drawString(font,"区域内不吸附物品与经验",20,292,AeUpgradeStyle.MUTED,false);
        smallButton(g,20,306,96,18,"选取选区",true);
        smallButton(g,120,306,96,18,"管理选区",true);
        String hotkey="M = 开关磁铁";
        g.drawString(font,hotkey,218-font.width(hotkey),330,AeUpgradeStyle.MUTED,false);
    }

    /** 一行参数：标签 + 右对齐读数 + 滑条 + −/+（滑条可点，点哪是哪）。 */
    private static void rangeRow(GuiGraphics g,AbstractContainerScreen<?> screen,int x,int y,
                                 String key,String value,int current,int min,int max) {
        var font=screen.getMinecraft().font;
        g.drawString(font,key,x,y,AeUpgradeStyle.TEXT,false);
        g.drawString(font,value,x+96-font.width(value),y,AeUpgradeStyle.TEXT,false);
        int knob=AeScaleSlider.thumb(x,96,(current-min)/(double)(max-min));
        AeUpgradeStyle.sliderTrack(g,x,y+14,96,knob,5,false);
        smallButton(g,x,y+28,26,16,"−",true);
        smallButton(g,x+28,y+28,26,16,"+",true);
    }
    private static void clickMagnet(AbstractContainerScreen<?> screen,NetworkLinkerUpgradePayloads.State s,
            Bounds b,double x,double y) {
        boolean enabled=s.magnetEnabled(),nbt=s.magnetNbt(),ae=s.magnetToAe(),white=s.magnetWhitelist();
        int radius=s.magnetRadius(),interval=s.magnetInterval();
        if(hover(x,y,20,76,160,18)) {configure("magnet","magnet_enabled","",enabled?0:1);return;}
        if(hover(x,y,20,100,160,18)) {configure("magnet","magnet_destination","",ae?0:1);return;}
        if(hover(x,y,20,124,160,18)) {configure("magnet","magnet_nbt","",nbt?0:1);return;}
        if(hover(x,y,116,232,46,18)) {configure("magnet","magnet_mode","",white?0:1);return;}
        if(hover(x,y,166,232,52,18)) {MarkerScreen.openWith(s,screen);return;}
        // 两颗按钮**各管一件事**（原来是两颗都开同一个界面）：
        // 选取选区 = 进世界框选；管理选区 = 开消磁区域列表
        if(hover(x,y,20,306,96,18)) {TerminalFeaturesClient.send("demagnet","begin","",0);return;}
        if(hover(x,y,120,306,96,18)) {TerminalFeaturesClient.open("demagnet");return;}
        if(hover(x,y,20,196,26,16)) {configureMagnet(enabled,nbt,ae,radius-1,interval,white,s.magnetFilter());return;}
        if(hover(x,y,48,196,26,16)) {configureMagnet(enabled,nbt,ae,radius+1,interval,white,s.magnetFilter());return;}
        if(hover(x,y,120,196,26,16)) {configureMagnet(enabled,nbt,ae,radius,interval-1,white,s.magnetFilter());return;}
        if(hover(x,y,148,196,26,16)) {configureMagnet(enabled,nbt,ae,radius,interval+1,white,s.magnetFilter());return;}
        if(y>=182&&y<192) {
            if(x>=20&&x<116) {
                configureMagnet(enabled,nbt,ae,1+(int)Math.round(AeScaleSlider.ratio(x,20,96)*31),interval,white,s.magnetFilter());
                return;
            }
            if(x>=120&&x<216) {
                configureMagnet(enabled,nbt,ae,radius,1+(int)Math.round(AeScaleSlider.ratio(x,120,96)*39),white,s.magnetFilter());
                return;
            }
        }
    }
    private static void drawLighting(AbstractContainerScreen<?> screen,NetworkLinkerUpgradePayloads.State s,Bounds b,GuiGraphics g) {
        if(s==null)return;
        toggle(g,134,55,68,18,"自动照明",s.lightEnabled());
        g.drawString(screen.getMinecraft().font,"光源标记",20,60,AeUpgradeStyle.TEXT,false);
        slot(g,20,82);
        ItemStack item=icon(screen,s.lightSource());
        if(!item.isEmpty()) g.renderItem(item,21,83);
        g.drawString(screen.getMinecraft().font,item.isEmpty()?"请选择光源":screen.getMinecraft().font.plainSubstrByWidth(item.getHoverName().getString(),156),44,88,AeUpgradeStyle.TEXT,false);
        g.drawString(screen.getMinecraft().font,"检查间隔（刻）",20,179,AeUpgradeStyle.TEXT,false);
        g.drawString(screen.getMinecraft().font,"从网络取用光源，自动照亮暗处",20,211,AeUpgradeStyle.TEXT,false);
    }
    private static void clickLighting(AbstractContainerScreen<?> screen,NetworkLinkerUpgradePayloads.State s,Bounds b,double x,double y) {
        if(hover(x,y,134,55,68,18)) configure("lighting","light_enabled","",s.lightEnabled()?0:1);
        else if(hover(x,y,20,82,18,18)) {
            if(screen.getMenu().getCarried().isEmpty()) configure("lighting","light_clear","",0);
            else place("lighting","filter",0);
        }
    }

    private static int nextInterval(int current) {
        if (current < 5) return 5;
        if (current < 10) return 10;
        if (current < 20) return 20;
        if (current < 40) return 40;
        return 1;
    }

    private static void configureMagnet(boolean enabled, boolean nbt, boolean ae,
                                        int radius, int interval, boolean white, java.util.List<String> filter) {
        String value = enabled + "|" + nbt + "|" + ae + "|" + radius + "|" + interval
                + "|" + white + "|" + String.join(",", filter);
        configure("magnet", "magnet", value, 0);
    }

    private static void drawFeeding(AbstractContainerScreen<?> screen, NetworkLinkerUpgradePayloads.State state, Bounds b, GuiGraphics g) {
        if (state == null) return;
        g.drawString(net.minecraft.client.Minecraft.getInstance().font,"自动管理饥饿，按策略选取食物",b.x()+5,b.y()+8,AeUpgradeStyle.TEXT,false);
        toggle(g, b.x() + 5, b.y() + 28, 55, 18, "喂食", state.feedEnabled());
        smallButton(g, b.x() + 62, b.y() + 28, 72, 18,
                Component.translatable("gui.recursivecraft.linker_upgrade.feed_strategy_" + state.feedStrategy()).getString(), true);
        smallButton(g, b.x() + 136, b.y() + 28, 52, 18, "尝遍食物", true);
        drawFoodList(screen,state,g);
    }

    private static void clickFeeding(AbstractContainerScreen<?> screen, NetworkLinkerUpgradePayloads.State state, Bounds b,
                                     double mouseX, double mouseY) {
        if (hover(mouseX, mouseY, b.x() + 5, b.y() + 28, 55, 18)) {
            configure("feeding", "feeding", Integer.toString(state.feedStrategy()), state.feedEnabled() ? 0 : 1);
        } else if (hover(mouseX, mouseY, b.x() + 62, b.y() + 28, 72, 18)) {
            configure("feeding", "feeding", Integer.toString((state.feedStrategy() + 1) % 4), state.feedEnabled() ? 1 : 0);
        } else if (hover(mouseX, mouseY, b.x() + 136, b.y() + 28, 52, 18)) {
            configure("feeding", "feed_all", "", 0);
        } else clickFoodList(screen,state,mouseX,mouseY);
    }

    private static void drawFoodList(AbstractContainerScreen<?> screen,NetworkLinkerUpgradePayloads.State s,GuiGraphics g) {
        listSection(g,14,112,204,112);
        g.drawString(screen.getMinecraft().font,"喂食名单",20,122,AeUpgradeStyle.TEXT,false);
        smallButton(g,144,117,58,18,s.feedWhitelist()?"白名单":"黑名单",true);
        int pages=Math.max(1,(Math.min(64,s.feedFilter().size()+1)+17)/18);
        int page=Math.min(pages-1,MAGNET_PAGES.getOrDefault(screen,0));
        for(int i=0;i<18;i++) {
            int index=page*18+i,x=26+i%9*20,y=146+i/9*20;
            if(index>=64) continue;
            slot(g,x,y);
            if(index<s.feedFilter().size()) {
                ItemStack item=icon(screen,s.feedFilter().get(index));
                if(!item.isEmpty())g.renderItem(item,x+1,y+1);
            }
        }
        g.drawString(screen.getMinecraft().font,"自动喂食与尝遍食物均遵守名单",20,207,AeUpgradeStyle.TEXT,false);
        smallButton(g,158,186,44,18,(page+1)+"/"+pages,true);
    }
    private static void clickFoodList(AbstractContainerScreen<?> screen,NetworkLinkerUpgradePayloads.State s,double x,double y) {
        if(hover(x,y,144,117,58,18)) {configure("feeding","feed_mode","",s.feedWhitelist()?0:1);return;}
        int pages=Math.max(1,(Math.min(64,s.feedFilter().size()+1)+17)/18);
        int page=Math.min(pages-1,MAGNET_PAGES.getOrDefault(screen,0));
        if(hover(x,y,158,186,44,18)) {MAGNET_PAGES.put(screen,(page+1)%pages);return;}
        if(x<26 || x>=206 || y<146 || y>=186 || (x-26)%20>=18 || (y-146)%20>=18)return;
        int index=page*18+(int)(y-146)/20*9+(int)(x-26)/20;
        if(index>=64)return;
        if(!screen.getMenu().getCarried().isEmpty())place("feeding","filter",index);
        else if(index<s.feedFilter().size())configure("feeding","feed_remove","",index);
    }

    private static void drawWorkstation(AbstractContainerScreen<?> screen,String page,
            NetworkLinkerUpgradePayloads.State state,Bounds b,GuiGraphics g,int mouseX,int mouseY) {
        int slots=page.equals("smithing")?3:1;
        String[] names=page.equals("smithing")?new String[]{"模板","装备","材料"}:new String[]{"原料"};
        for(int i=0;i<slots;i++) {
            int x=35+i*54,y=78;
            g.drawString(screen.getMinecraft().font,names[i],x,64,AeUpgradeStyle.TEXT,false);
            slot(g,x,y);
            if(state!=null && i<state.workInputs().size()) {
                ItemStack item=state.workInputs().get(i);
                if(!item.isEmpty()) {
                    g.renderItem(item,x+1,y+1);
                    g.renderItemDecorations(screen.getMinecraft().font,item,x+1,y+1);
                    if(hover(mouseX,mouseY,x,y,18,18))g.renderTooltip(screen.getMinecraft().font,item,mouseX,mouseY);
                }
            }
        }
        g.drawString(screen.getMinecraft().font,"成品",35,112,AeUpgradeStyle.TEXT,false);
        if(state==null)return;
        int pages=Math.max(1,(state.workOutputs().size()+17)/18);
        int selected=Math.min(pages-1,MAGNET_PAGES.getOrDefault(screen,0));
        for(int i=0;i<18;i++) {
            int index=selected*18+i,x=35+i%9*18,y=126+i/9*18;
            slot(g,x,y);
            if(index>=state.workOutputs().size())continue;
            ItemStack item=state.workOutputs().get(index);
            g.renderItem(item,x+1,y+1);
            g.renderItemDecorations(screen.getMinecraft().font,item,x+1,y+1);
            if(hover(mouseX,mouseY,x,y,18,18))g.renderTooltip(screen.getMinecraft().font,item,mouseX,mouseY);
        }
        if(pages>1)smallButton(g,153,174,44,18,(selected+1)+"/"+pages,true);
    }

    private static void clickWorkstation(AbstractContainerScreen<?> screen,String page,
            NetworkLinkerUpgradePayloads.State state,Bounds b,double x,double y) {
        int pages=Math.max(1,(state.workOutputs().size()+17)/18);
        if(pages>1 && hover(x,y,153,174,44,18)) {
            MAGNET_PAGES.put(screen,(MAGNET_PAGES.getOrDefault(screen,0)+1)%pages);return;
        }
        clickWorkstationSlots(screen,page,state,x,y,false);
    }
    private static void clickWorkstationSlots(AbstractContainerScreen<?> screen,String page,
            NetworkLinkerUpgradePayloads.State state,double x,double y,boolean single) {
        int slots=page.equals("smithing")?3:1;
        for(int i=0;i<slots;i++)if(hover(x,y,35+i*54,78,18,18)) {
            if(screen.getMenu().getCarried().isEmpty())
                PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.WorkstationAction(page,single?"take_half":"clear",i));
            else PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.PlaceCarried(page,"input",i,single));
            return;
        }
        if(x<35 || x>=197 || y<126 || y>=162)return;
        int pages=Math.max(1,(state.workOutputs().size()+17)/18);
        int selected=Math.min(pages-1,MAGNET_PAGES.getOrDefault(screen,0));
        int index=selected*18+(int)(y-126)/18*9+(int)(x-35)/18;
        if(index<state.workOutputs().size())
            PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.WorkstationAction(page,"apply",index));
    }

    private static ItemStack icon(AbstractContainerScreen<?> screen, String wire) {
        CraftResource resource = CraftResource.parse(wire);
        if (resource == null || resource.kind() != CraftResource.Kind.ITEM
                || screen.getMinecraft().level == null) return ItemStack.EMPTY;
        return resource.itemStack(screen.getMinecraft().level.registryAccess());
    }

    private static void drawResourceIcon(AbstractContainerScreen<?> screen, GuiGraphics g,
                                         String wire, int x, int y) {
        CraftResource resource = CraftResource.parse(wire);
        if (resource == null) return;
        if (resource.kind() == CraftResource.Kind.ITEM) {
            ItemStack stack = icon(screen, wire);
            if (!stack.isEmpty()) g.renderItem(stack, x, y);
            return;
        }
        ResourceLocation texture = null;
        int color = 0xFFFFFFFF;
        if (resource.kind() == CraftResource.Kind.FLUID) {
            var fluid = BuiltInRegistries.FLUID.get(resource.id());
            FluidStack stack = new FluidStack(fluid, 1000);
            var visual = IClientFluidTypeExtensions.of(fluid);
            texture = visual.getStillTexture(stack);
            color = visual.getTintColor(stack);
        } else if (resource.kind() == CraftResource.Kind.CHEMICAL && ModList.get().isLoaded("mekanism")) {
            MekanismClientVisual.Data visual = MekanismClientVisual.resolve(resource);
            if (visual != null) { texture = visual.texture(); color = visual.color(); }
        }
        if (texture == null) return;
        var sprite = screen.getMinecraft().getTextureAtlas(TextureAtlas.LOCATION_BLOCKS).apply(texture);
        g.setColor((color >>> 16 & 255) / 255F, (color >>> 8 & 255) / 255F,
                (color & 255) / 255F, (color >>> 24 & 255) / 255F);
        g.blit(x, y, 0, 16, 16, sprite);
        g.setColor(1, 1, 1, 1);
    }

    private static String displayName(String wire) {
        CraftResource resource = CraftResource.parse(wire);
        return resource == null ? wire : resource.id().toString();
    }

    private static int smeltingTime(AbstractContainerScreen<?> screen, String wire) {
        ItemStack stack = icon(screen, wire);
        if (stack.isEmpty() || screen.getMinecraft().level == null) return 200;
        return screen.getMinecraft().level.getRecipeManager().getRecipeFor(
                        RecipeType.SMELTING, new SingleRecipeInput(stack), screen.getMinecraft().level)
                .map(holder -> Math.max(1, holder.value().getCookingTime())).orElse(200);
    }

    private static void place(String page, String target, int index) {
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.PlaceCarried(page, target, index));
    }

    private static void configure(String page, String action, String value, int number) {
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure(page, action, value, number));
    }

    private static void syncSmelting(boolean refill, boolean distribute, boolean send) {
        configure("smelting", "smelting", refill + "|" + distribute + "|" + send, 0);
    }

    private static int gridIndex(Bounds b, double mouseX, double mouseY,
                                 int top, int rows, int columns) {
        int col = ((int) mouseX - b.slotsX()) / GAP;
        int row = ((int) mouseY - top) / GAP;
        if (mouseX < b.slotsX() || mouseY < top || col < 0 || col >= columns || row < 0 || row >= rows) return -1;
        int x = b.slotsX() + col * GAP;
        int y = top + row * GAP;
        return hover(mouseX, mouseY, x, y, SLOT, SLOT) ? row * columns + col : -1;
    }

    private static void drawAmount(AbstractContainerScreen<?> screen, GuiGraphics g,
                                   long amount, int x, int y) {
        String text = compact(amount);
        var font=screen.getMinecraft().font;
        float scale=Math.min(1f,18f/Math.max(1,font.width(text)));
        g.pose().pushPose();g.pose().translate(x+17,y+17-font.lineHeight*scale,250);
        g.pose().scale(scale,scale,1);
        g.drawString(font,text,-font.width(text),0,0xFFFFFFFF,true);
        g.pose().popPose();
    }

    private static String compact(long amount) {
        String[] suffix = {"","K","M","B","T","Q","Qi"};
        double value=amount; int unit=0;
        while(value>=1000 && unit<suffix.length-1){value/=1000;unit++;}
        return unit==0?Long.toString(amount):String.format(java.util.Locale.ROOT,"%.1f%s",value,suffix[unit]);
    }

    private static void listSection(GuiGraphics g,int x,int y,int width,int height) {
        // Separate settings by space and a native pale rule, never a nested dark card.
        g.fill(x,y,x+width,y+1,AeUpgradeStyle.SLOT_EDGE);
    }

    private static void slot(GuiGraphics g, int x, int y) {
        AeUpgradeStyle.slot(g,x,y);
    }

    private static void toggle(GuiGraphics g,int x,int y,int width,int height,String label,boolean on) {
        AeUpgradeStyle.toggle(g,x,y,height,label,on,hover(pointerX,pointerY,x,y,width,height));
    }

    private static void smallButton(GuiGraphics g, int x, int y, int width, int height,
                                    String text, boolean active) {
        AeUpgradeStyle.button(g,x,y,width,height,hover(pointerX,pointerY,x,y,width,height));
        centered(g,text,x,y,width,height,AeUpgradeStyle.TEXT);
    }

    private static void centered(GuiGraphics g, String text, int x, int y,
                                 int width, int height, int color) {
        var font = net.minecraft.client.Minecraft.getInstance().font;
        if (font.width(text) > width - 4) text = font.plainSubstrByWidth(text, width - 4);
        g.drawString(font, text, x + (width - font.width(text)) / 2,
                y + (height - 8) / 2, color, false);
    }

    private static boolean hover(double mouseX, double mouseY,
                                 int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    public static void drawBackground(AbstractContainerScreen<?> screen, NativeSmeltingTerminal terminal, GuiGraphics g) { }

    public static int contentHeight(String page) {
        if("acceleration".equals(page))return 148;
        if("tools".equals(page))return 282;
        if (page==null || page.isBlank()) return 0;
        return (page.equals("smithing") || page.equals("stonecutting"))?140:page.equals("smelting")?SMELT_BODY_HEIGHT:page.equals("magnet")?344:page.equals("lighting")?186:page.equals("feeding")?186:100;
    }

    private static Bounds bounds(AbstractContainerScreen<?> screen, NativeSmeltingTerminal terminal, String page) {
        return new Bounds(14,48,204,contentHeight(page),page.equals("smelting")?SMELT_X:44);
    }

    /**
     * 既检查实际侧栏，也检查已迁移页名；等待回包、resize 和指南返回都不能退回旧抽屉。
     */
    private static boolean sidecarOpen(AbstractContainerScreen<?> screen) {
        // Current pages stay current even during resize, guide return, or an in-flight reply.
        String page=screen instanceof NativeSmeltingTerminal terminal ? terminal.recursivecraft$upgradePage() : "";
        return UpgradePanelNavigation.suppressLegacy(page, JoinedUpgradeSidecar.isOpenOn(screen) || FeedingUpgradePanel.isOpenOn(screen) || MagnetUpgradePanel.isOpenOn(screen) || LightingUpgradePanel.isOpenOn(screen)
                || ExperienceUpgradePanel.isOpenOn(screen) || AccelerationUpgradePanel.isOpenOn(screen)
                || FluidUpgradePanel.isOpenOn(screen) || PowerInfoPanel.isOpenOn(screen));
    }

    private record Bounds(int x, int y, int width, int height, int slotsX) {
        boolean contains(double mouseX, double mouseY) {
            return hover(mouseX, mouseY, x, y, width, height);
        }
    }
}
