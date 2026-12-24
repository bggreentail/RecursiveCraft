package dev.recursivecraft.client;

import dev.recursivecraft.content.AutoFarmBlockEntity;
import dev.recursivecraft.content.AutoFarmMenu;
import dev.recursivecraft.content.FarmOutputLayout;
import appeng.items.tools.GuideItem;
import guideme.GuidesCommon;
import guideme.PageAnchor;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * ME 自动种植站的界面（AE2 原生资源版，设计稿 V10 落地）。
 *
 * <p><b>像素全部程序绘制，且取色/结构照抄 AE2 本体</b>：面板与按钮的倒角、槽位底图、
 * 量槽分段都按 {@code appliedenergistics2-19.2.17.jar} 逐像素复刻（调色板与坑点见 skill
 * {@code ae2-native-ui-assets} §1/§11）。面板本来就只有四条纯色线、槽位就是「16px 面 +
 * 顶行一条 #9A9FB4」，用 {@code fill} 精确画出来反而不会碰到 {@code border-image} 在
 * 非整数缩放下被插值、取整错位的问题。
 *
 * <p><b>版式锚点在 {@link AutoFarmMenu}</b>：槽位坐标只有那一份真值，本类只画装饰。
 * 以前屏幕里再抄一份，一改版式两边就错位。
 *
 * <p>输出区右上角自动回传开关由服务端保存；横向量槽下方的自适应输出区使用真实容器槽位。
 * 左侧设置入口打开保种容器，帮助入口打开原生指南。重置批次仍由 AUI 页面提供。
 */
public final class AutoFarmScreen extends FittedMachineScreen<AutoFarmMenu> {
    /* ===================== 面板尺寸 ===================== */

    /**
     * 面板本体尺寸。<b>整块剪影还要加上左右两根凸出的侧栏</b>，合计必须塞进 MC 的 GUI 逻辑宽度
     * —— 实测在 GUI 缩放 3、窗口物理宽 1240 时，逻辑宽度正好 412，此前面板就占了满宽，
     * 侧栏整条被切到屏幕外（槽位点不到、看着像「界面歪到一边」）。所以面板收到 362，
     * 两侧侧栏共探出 49，剪影 411，留 1px 余量。
     *
     * <p>高度 339 是「踏步剪影」的总高：主体到 {@link #STEP_Y} 收口，下面只剩物品栏那一列。
     */
    private static final int PANEL_WIDTH = 362;
    private static final int PANEL_HEIGHT = 339;
    /**
     * 踏步线：主体（全宽）到此收口，只有物品栏那一段继续往下。
     *
     * <p>左右两栏最后一张卡都收在 y=230，这里留 8px（与左右 8px 外边距同宽），
     * 再往下就是被裁掉的那两块空白原来的位置 —— 现在那里是面板剪影之外。
     */
    private static final int STEP_Y = 238;
    /** 下段（物品栏）在面板内的横向范围：174 宽，与 9 格槽位 + 两侧各 3px 面对齐。 */
    private static final int TAB_X0 = 94;
    private static final int TAB_X1 = 268;

    /* ===================== 调色板（AE2 原生实测值）===================== */

    private static final int EDGE = 0xFF413F54;
    private static final int PANEL = 0xFFCBCCD4;
    private static final int SUNK = 0xFFADB0C4;
    private static final int FACE = 0xFF9A9FB4;
    private static final int SHADOW = 0xFF696D88;
    private static final int HILITE = 0xFFF2F2F2;
    private static final int DIM = 0xFF878FA5;
    /** AE2 按钮高亮色：按钮悬停面、生长中进度条、开关开态内槽都用它。 */
    private static final int ACCENT = 0xFF9CD3FF;
    private static final int SG_EDGE = 0xFF878FA5;
    private static final int BAR_TRACK = 0xFF7B7F94;
    private static final int TEXT = 0xFF383A50;
    private static final int MUTED = 0xFF6B7085;
    private static final int FAINT = 0xFF8A8EA2;
    private static final int GREEN = 0xFF35B875;
    private static final int RED = 0xFFD84F58;
    private static final int METER_BAR = 0xFF575A70;
    private static final int METER_EDGE = 0xFFECECF5;
    private static final int TEXT_ACCENT = 0xFF2C6E93;
    private static final int FE_LABEL = 0xFFA5680A;
    private static final int AE_LABEL = 0xFF6E33A0;
    private static final int WATER_LABEL = 0xFF1F6CB0;

    /* ===================== 版式 ===================== */

    /**
     * 标题栏 = 面板上沿亮线（第 1 行）以下到左右两栏卡片（{@link #BODY_Y}）之间那条面。
     *
     * <p>标成 2 而不是 8：标题栏里所有东西都按这块面居中，写 8 的话「启动」按钮会整体
     * 压到下半截 —— 上面留 7px 面、下面只剩 1px 就顶到卡片边框上，看着就是没有留白。
     */
    private static final int TITLE_Y = 2;
    private static final int TITLE_H = 32;
    private static final int BODY_Y = 34;
    private static final int LEFT_X = 8;
    private static final int LEFT_W = 146;
    private static final int RIGHT_X = 160;
    private static final int RIGHT_W = 194;
    private static final int CARD_A_H = 149;
    private static final int CARD_B_Y = 191;
    private static final int CARD_B_H = 39;
    private static final int CARD_C_H = 53;
    private static final int CARD_D_Y = 95;
    private static final int CARD_D_H = 135;
    private static final int PAD = 6;
    private static final int INV_LABEL_Y = 242;
    /**
     * 侧栏要盖住面板边框那 2px（外圈暗线 + 内圈亮线），所以都往面板里多探进 2px。
     *
     * <p>两根侧栏的高度按下沿留白定：内容与外框之间、内容与内容之间都是 2px 面，
     * 再往下才是 4px 的底部倒角（亮线 + 灰带 2 + 暗框）。此前左栏下沿留了 4px 面
     * —— 上 2 / 中 2 / 下 4，看着就是「底下空一块」，跟 AE 原生那根侧栏对不上。
     */
    private static final int LEFT_TAB_W = 30;
    /** 高 60：2px 面 + 24px 按钮 + 2px + 24px 按钮 + 2px 面 + 4px 倒角。 */
    private static final int LEFT_TAB_H = 84;
    private static final int RIGHT_TAB_W = 23;
    /** 高 46：2px 面 + 18px 槽组白框 + 2px 面 + 4px 倒角（与左栏同一套留白）。 */
    private static final int RIGHT_TAB_H = 48;
    /** 左/右侧栏探出面板的宽度（剪影居中要用）。 */
    private static final int LEFT_TAB_OUT = LEFT_TAB_W - 2;
    private static final int RIGHT_TAB_OUT = RIGHT_TAB_W - 2;
    private static final int GAUGE_W = 42;
    private static final int TANK_W = 50;
    private static final int GAUGE_H = 96;
    private static final int RUN_BUTTON_W = 48;
    private static final int HEADER_CONTROL_Y = TITLE_Y + (TITLE_H - 24) / 2 + 2;
    /** 物品栏槽组：三行 + 快捷栏框在同一个框里（AE 原生背包区就是这么框的）。 */
    private static final int INV_GROUP_X = AutoFarmMenu.INVENTORY_X - 1;
    private static final int INV_GROUP_Y = AutoFarmMenu.INVENTORY_Y - 1;
    private static final int INV_GROUP_W = 9 * AutoFarmMenu.SLOT_PITCH;
    private static final int INV_GROUP_H =
            AutoFarmMenu.HOTBAR_Y + 17 - INV_GROUP_Y;

    private static final int SEED_COUNT = AutoFarmBlockEntity.SEED_SLOTS;

    public AutoFarmScreen(AutoFarmMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = PANEL_WIDTH;
        imageHeight = PANEL_HEIGHT;
        titleLabelX = 0;
        titleLabelY = 0;
    }

    @Override protected int leftRail() { return LEFT_TAB_OUT; }
    @Override protected int rightRail() { return RIGHT_TAB_OUT; }

    @Override
    protected void init() {
        // 整块剪影一起居中。MC 只会按 imageWidth 居中面板本体，两根凸出的侧栏就会探出窗口
        // 被切掉（右边那根尤其致命：升级槽会点不到）。
        super.init();
        // 启停动作与输出区开关均使用真实菜单发包。
        addRenderableWidget(new RunButton(
                leftPos + RIGHT_X + RIGHT_W - RUN_BUTTON_W,
                topPos + HEADER_CONTROL_Y,
                RUN_BUTTON_W, 24, button -> sendButton(100)));
        int exportWidth = font.width(Component.translatable("gui.recursivecraft.auto_farm.auto_export")) + 8 + 23;
        addRenderableWidget(new AutoExportButton(
                leftPos + FarmOutputLayout.EXPORT_RIGHT - exportWidth,
                topPos + FarmOutputLayout.EXPORT_Y, exportWidth));
        // 侧栏那两颗：齿轮开设置页（内容待定，先给一张空面板），问号开 AE2 原生指南的机器条目。
        int tabButtonX = leftPos - LEFT_TAB_OUT + (LEFT_TAB_W - 24) / 2;
        addRenderableWidget(new TabIconButton(tabButtonX, topPos + 4,              // 上面留 2px 面
                Component.translatable("gui.recursivecraft.auto_farm.settings"), 32, 64,
                button -> openSettings()));
        addRenderableWidget(new TabIconButton(tabButtonX, topPos + 30,            // 两颗之间也是 2px
                Component.translatable("gui.recursivecraft.auto_farm.help"), 176, 0,
                button -> openGuide()));
        resetUntil = 0;
        resetButton = addRenderableWidget(ProjectionUi.create(tabButtonX, topPos + 57, 24, 20,
                Component.translatable("gui.recursivecraft.auto_farm.reset_short"), b -> {
                    long now = net.minecraft.Util.getMillis();
                    if (resetUntil > now) {
                        sendButton(101);
                        resetUntil = 0;
                        b.setMessage(Component.translatable("gui.recursivecraft.auto_farm.reset_short"));
                    } else {
                        resetUntil = now + 3000;
                        b.setMessage(Component.literal("?"));
                    }
                }));
        resetButton.setTooltip(Tooltip.create(Component.translatable("gui.recursivecraft.auto_farm.reset_hint")));
    }

    private long resetUntil;
    private Button resetButton;
    @Override protected void containerTick() {
        super.containerTick();
        if (resetUntil != 0 && net.minecraft.Util.getMillis() >= resetUntil) {
            resetUntil = 0;
            resetButton.setMessage(Component.translatable("gui.recursivecraft.auto_farm.reset_short"));
        }
    }

    /** Server opens the real retention container; inventory gestures remain native. */
    private void openSettings() {
        if (minecraft != null) {
            sendButton(102);
        }
    }

    /**
     * 问号走 AE2 原生指南（GuideME），不是自画的帮助框。
     *
     * <p>指南页就是 {@code assets/recursivecraft/ae2guide/auto_farm.md}，页面 ID 为
     * {@code recursivecraft:auto_farm}；页面正文与排版由 AE2 的指南渲染器负责，
     * 所以「?」看到的就是和 AE2 自己那些机器条目一模一样的文章样式。
     */
    private void openGuide() {
        if (minecraft == null || minecraft.player == null) return;
        GuidesCommon.openGuide(minecraft.player, GuideItem.GUIDE_ID,
                PageAnchor.page(ResourceLocation.fromNamespaceAndPath(
                        "recursivecraft", "auto_farm")));
    }

    private void sendButton(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    private boolean running() {
        return menu.data(0) != 0;
    }

    @Override
    protected void renderOverlay(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        GuiLayering.beginTooltip(graphics);
        renderTooltip(graphics, mouseX, mouseY);
        GuiLayering.endTooltip(graphics);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBg(graphics, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;

        panelFrame(graphics, x, y);
        // 侧栏先画：它们压在面板边框上，接缝那一侧要用面板色补条盖掉面板自己的边
        AeUi.sideTab(graphics, x - LEFT_TAB_OUT, y, LEFT_TAB_W, LEFT_TAB_H, true);

        renderTitleBar(graphics, x, y);
        renderBedCard(graphics, x, y, mouseX, mouseY);
        renderCacheCard(graphics, x, y);
        renderRunCard(graphics, x, y);
        renderPowerCard(graphics, x, y);
        renderOutputCard(graphics,x,y);
        renderUpgradeTab(graphics, x, y);
        renderInventory(graphics, x, y);
    }

    /* ===================== 标题栏 ===================== */

    private void renderAutoExportToggle(GuiGraphics graphics, int x, int y, boolean hover) {
        Component label = Component.translatable("gui.recursivecraft.auto_farm.auto_export");
        // 与输出区标题共用基线；开关墨迹中心与文字中心相同。
        graphics.drawString(font, label, x, y + 6, TEXT, false);
        AeUi.toggle(graphics, x + font.width(label) + 8, y + 4, menu.automaticExport(), hover);
    }

    private void renderTitleBar(GuiGraphics graphics, int x, int y) {
        int textY = y + TITLE_Y + (TITLE_H - 8) / 2;
        Component title = Component.translatable("block.recursivecraft.auto_farm");
        graphics.drawString(font, title, x + LEFT_X, textY, TEXT, false);

        boolean online = menu.data(AutoFarmMenu.NETWORK_ONLINE) != 0;
        Component net = Component.translatable(online
                ? "gui.recursivecraft.auto_farm.net_ok"
                : menu.data(1) == AutoFarmBlockEntity.FarmStatus.UNBOUND.ordinal()
                        ? "gui.recursivecraft.auto_farm.net_off" : "gui.recursivecraft.auto_farm.net_offline");
        int netColor = online ? GREEN : RED;
        int badgeX = x + LEFT_X + font.width(title) + 8;
        graphics.fill(badgeX, textY + 1, badgeX + 5, textY + 6, netColor);
        graphics.drawString(font, net, badgeX + 8, textY, netColor, false);
    }

    /* ===================== 左栏：栽培床 + 植株基底 ===================== */

    private void renderBedCard(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        AeUi.card(graphics, x + LEFT_X, y + BODY_Y, LEFT_W, CARD_A_H);
        int left = x + LEFT_X + PAD + 1;
        int right = x + LEFT_X + LEFT_W - PAD - 1;
        int headY = y + BODY_Y + PAD + 3;

        graphics.drawString(font, Component.translatable("gui.recursivecraft.auto_farm.beds"),
                left, headY, TEXT, false);
        Component count = Component.translatable("gui.recursivecraft.auto_farm.beds_count",
                menu.data(17), SEED_COUNT);
        graphics.drawString(font, count, right - font.width(count), headY, DIM, false);

        int gridX = x + AutoFarmMenu.SEED_X;
        int gridY = y + AutoFarmMenu.SEED_Y;
        slotGroup(graphics, gridX - 1, gridY - 1, 4, 4, true);
        for (int slot = 0; slot < SEED_COUNT; slot++) {
            int sx = gridX + (slot % 4) * AutoFarmMenu.SLOT_PITCH;
            int sy = gridY + (slot / 4) * AutoFarmMenu.SLOT_PITCH;
            int support = menu.data(36 + slot);
            slotBackground(graphics, sx, sy);
            bedProgress(graphics, sx, sy, support, menu.data(20 + slot));
            if (support < 0 && mouseX >= sx - 1 && mouseX < sx + 17
                    && mouseY >= sy - 1 && mouseY < sy + 17) {
                GuiLayering.tooltip(graphics, font, bedIssue(slot, support), mouseX, mouseY);
            }
        }

        renderLegend(graphics, left + 78, gridY);

        int subHeadY = headY + 14 + 2 + 76 + 8;
        graphics.drawString(font, Component.translatable(
                        "gui.recursivecraft.auto_farm.substrate_slots",
                        AutoFarmBlockEntity.CONDITION_SLOTS),
                left, subHeadY, TEXT, false);
        int groupX = x + AutoFarmMenu.CONDITION_X - 1;
        int groupY = y + AutoFarmMenu.CONDITION_Y - 1;
        MachineSlots.grid(graphics, groupX + 1, groupY + 1, AutoFarmBlockEntity.CONDITION_SLOTS, 1);
        graphics.drawString(font,
                Component.translatable("gui.recursivecraft.auto_farm.substrate_free"),
                groupX + AutoFarmBlockEntity.CONDITION_SLOTS * AutoFarmMenu.SLOT_PITCH + 10,
                groupY + 7, FAINT, false);
        if (mouseX >= groupX && mouseX < groupX + AutoFarmBlockEntity.CONDITION_SLOTS * 18
                && mouseY >= groupY && mouseY < groupY + 22) {
            GuiLayering.tooltip(graphics, font,
                    Component.translatable("gui.recursivecraft.auto_farm.condition_tooltip"),
                    mouseX, mouseY);
        }
    }

    /** 床位图例：四条「色块 + 文案 + 数量」，竖排在床位组右侧。 */
    private void renderLegend(GuiGraphics graphics, int left, int top) {
        int ready = 0;
        int growing = 0;
        int empty = 0;
        int fault = 0;
        for (int slot = 0; slot < SEED_COUNT; slot++) {
            int support = menu.data(36 + slot);
            if (support < 0) fault++;
            else if (support == 0) empty++;
            else if (menu.data(20 + slot) >= 100) ready++;
            else growing++;
        }
        int y = top + (76 - 4 * 12) / 2;
        legendRow(graphics, left, y, GREEN, "legend_ready", ready);
        legendRow(graphics, left, y + 12, ACCENT, "legend_growing", growing);
        legendRow(graphics, left, y + 24, DIM, "legend_empty", empty);
        legendRow(graphics, left, y + 36, RED, "legend_fault", fault);
    }

    private void legendRow(GuiGraphics graphics, int left, int y, int swatch,
                           String key, int value) {
        graphics.fill(left, y + 1, left + 9, y + 10, swatch);
        graphics.fill(left, y + 1, left + 9, y + 2, SHADOW);
        Component label = Component.translatable("gui.recursivecraft.auto_farm." + key);
        graphics.drawString(font, label, left + 12, y, TEXT, false);
        graphics.drawString(font, Integer.toString(value),
                left + 12 + font.width(label) + 3, y, DIM, false);
    }

    private void renderCacheCard(GuiGraphics graphics, int x, int y) {
        AeUi.card(graphics, x + LEFT_X, y + CARD_B_Y, LEFT_W, CARD_B_H);
        int left = x + LEFT_X + PAD + 1;
        int right = x + LEFT_X + LEFT_W - PAD - 1;
        int rowY = y + CARD_B_Y + PAD + 3;
        graphics.drawString(font, Component.translatable("gui.recursivecraft.auto_farm.cache"),
                left, rowY, MUTED, false);
        Component amount = Component.translatable("gui.recursivecraft.auto_farm.cache_amount",
                menu.data(11), AutoFarmBlockEntity.MAX_BUFFER_STACKS);
        graphics.drawString(font, amount, right - font.width(amount), rowY, TEXT, false);
        renderBar(graphics, left, rowY + 15, right - left,
                menu.data(11) / (float) AutoFarmBlockEntity.MAX_BUFFER_STACKS, ACCENT);
    }

    /* ===================== 右栏：运行状态 + 能量与水源 ===================== */

    private void renderRunCard(GuiGraphics graphics, int x, int y) {
        AeUi.card(graphics, x + RIGHT_X, y + BODY_Y, RIGHT_W, CARD_C_H);
        int left = x + RIGHT_X + PAD + 1;
        int right = x + RIGHT_X + RIGHT_W - PAD - 1;
        int rowY = y + BODY_Y + PAD + 3;

        graphics.fill(left, rowY + 1, left + 7, rowY + 8, statusColor());
        Component percent = Component.literal(cyclePercent() + "%");
        Component cycle = Component.translatable("gui.recursivecraft.auto_farm.cycle_label");
        // 状态文案最长的那几条（缺水 / 等待条件）比一行还宽，超出部分裁掉，
        // 否则会顶到右边的「循环 xx%」上。
        Component status = statusText();
        int statusRoom = right - (left + 12) - 8 - font.width(cycle) - 4 - font.width(percent);
        if (font.width(status) > statusRoom) {
            status = Component.literal(font.plainSubstrByWidth(status.getString(), statusRoom));
        }
        graphics.drawString(font, status, left + 12, rowY, TEXT, false);
        graphics.drawString(font, percent, right - font.width(percent), rowY, TEXT_ACCENT, false);
        graphics.drawString(font, cycle,
                right - font.width(percent) - 4 - font.width(cycle), rowY, MUTED, false);

        renderBar(graphics, left, rowY + 18, right - left, cyclePercent() / 100F, ACCENT);

        int row2 = rowY + 27;
        Component harvestsLabel =
                Component.translatable("gui.recursivecraft.auto_farm.harvests_label");
        graphics.drawString(font, harvestsLabel, left, row2, MUTED, false);
        graphics.drawString(font, Component.literal(compact(menu.data(9))),
                left + font.width(harvestsLabel) + 4, row2, TEXT, false);
        Component periodLabel = Component.translatable("gui.recursivecraft.auto_farm.period_label");
        Component period = Component.translatable("gui.recursivecraft.auto_farm.period_unit",
                menu.data(19) / 20);
        graphics.drawString(font, period, right - font.width(period), row2, TEXT, false);
        graphics.drawString(font, periodLabel,
                right - font.width(period) - 4 - font.width(periodLabel), row2, MUTED, false);
    }

    private void renderPowerCard(GuiGraphics graphics, int x, int y) {
        AeUi.card(graphics,x+FarmOutputLayout.POWER_X,y+FarmOutputLayout.POWER_Y,
                FarmOutputLayout.POWER_W,FarmOutputLayout.POWER_H);
        meterRow(graphics,x,y,0,Component.literal("FE"),4,5,AeMeterStyle.ENERGY_FE,FE_LABEL);
        meterRow(graphics,x,y,1,Component.literal("AE"),8,16,AeMeterStyle.ENERGY_AE,AE_LABEL);
        meterRow(graphics,x,y,2,Component.translatable("gui.recursivecraft.auto_farm.water"),2,3,AeMeterStyle.FLUID_WATER,WATER_LABEL);
    }

    private void meterRow(GuiGraphics g,int x,int y,int row,Component label,int value,int capacity,int color,int labelColor){
        int left=x+RIGHT_X+PAD+1,right=x+RIGHT_X+RIGHT_W-PAD-1,top=y+FarmOutputLayout.POWER_Y+9+row*16;
        g.drawString(font,label,left,top,labelColor,false);
        AeMeterStyle.hBar(g,left+48,top+1,right-left-94,7,
                menu.data(value)/(float)Math.max(1,menu.data(capacity)),color);
        String amount=compact(menu.data(value));
        g.drawString(font,amount,right-font.width(amount),top,TEXT,false);
    }

    private void renderOutputCard(GuiGraphics g,int x,int y){
        AeUi.card(g,x+RIGHT_X,y+FarmOutputLayout.OUTPUT_Y,RIGHT_W,FarmOutputLayout.OUTPUT_H);
        g.drawString(font,Component.translatable("gui.recursivecraft.auto_farm.output_title"),
                x+FarmOutputLayout.WELL_X,y+FarmOutputLayout.OUTPUT_Y+9,TEXT,false);
        int wx=x+FarmOutputLayout.WELL_X,wy=y+FarmOutputLayout.WELL_Y;
        AeUi.wellFrame(g,wx,wy,FarmOutputLayout.WELL_W,FarmOutputLayout.WELL_H);
        int cells=0;
        for(int i=0;i<FarmOutputLayout.CELLS;i++)if(!menu.outputStack(i).isEmpty())cells=i+1;
        if(cells>0){
            int cols=Math.min(FarmOutputLayout.COLS,cells),rows=FarmOutputLayout.totalRows(cells);
            g.fill(wx+1,wy+1,wx+1+cols*18,wy+1+rows*18,AeUi.HILITE);
            g.fill(wx+2,wy+2,wx+cols*18,wy+rows*18,AeUi.PANEL);
            for(int i=0;i<cells;i++)if(!menu.outputStack(i).isEmpty())
                AeUi.slotFace(g,x+FarmOutputLayout.slotX(i),y+FarmOutputLayout.slotY(i));
        }
        AeUi.wellScrollbar(g,wx,wy,FarmOutputLayout.WELL_W+4,FarmOutputLayout.WELL_H,
                FarmOutputLayout.ROWS,menu.outputScroll(),FarmOutputLayout.totalRows(menu.outputCount()));
    }

    @Override protected void renderSlotContents(GuiGraphics g,ItemStack stack,Slot slot,String countString){
        if(!menu.isOutputSlot(slot)){super.renderSlotContents(g,stack,slot,countString);return;}
        // Preserve native item rendering, cooldown and durability; position only
        // the quantity within the 16x16 face specified by the adaptive-slot rules.
        super.renderSlotContents(g,stack,slot,"");
        if(!stack.isEmpty()&&(stack.getCount()!=1||countString!=null)){
            String count=countString==null?Integer.toString(stack.getCount()):countString;
            g.pose().pushPose();g.pose().translate(0,0,200);
            g.drawString(font,count,slot.x+14-font.width(count),slot.y+7,0xFFFFFFFF,true);
            g.pose().popPose();
        }
    }
    @Override protected boolean ordinarySlot(Slot slot) {
        return slot.index >= AutoFarmBlockEntity.SEED_SLOTS && !menu.isOutputSlot(slot);
    }
    @Override protected void renderSlotHighlight(GuiGraphics g,Slot slot,int mouseX,int mouseY,float partial){
        if(!menu.isOutputSlot(slot)){super.renderSlotHighlight(g,slot,mouseX,mouseY,partial);return;}
        int x=slot.x-1,y=slot.y-1;
        g.fill(x,y,x+18,y+1,AeUi.ACCENT);g.fill(x,y+17,x+18,y+18,AeUi.ACCENT);
        g.fill(x,y,x+1,y+18,AeUi.ACCENT);g.fill(x+17,y,x+18,y+18,AeUi.ACCENT);
    }

    @Override protected boolean clickContent(double x, double y, int button) {
        if (button == 0 && grabTrack(x, y, leftPos + FarmOutputLayout.WELL_X + FarmOutputLayout.WELL_W + 1,
                topPos + FarmOutputLayout.WELL_Y + 1, FarmOutputLayout.WELL_H - 2, FarmOutputLayout.ROWS,
                FarmOutputLayout.totalRows(menu.outputCount()), menu.outputScroll(),
                n -> sendButton(AutoFarmMenu.SCROLL_TO + n))) return true;
        return super.clickContent(x, y, button);
    }

    @Override protected boolean scrollContent(double mouseX,double mouseY,double scrollX,double scrollY){
        if(FarmOutputLayout.contains(mouseX-leftPos,mouseY-topPos)){
            if(scrollY!=0)sendButton(scrollY>0?200:201);
            return true;
        }
        return super.scrollContent(mouseX,mouseY,scrollX,scrollY);
    }

    /* ===================== 右侧栏：升级模块 ===================== */

    private void renderUpgradeTab(GuiGraphics graphics, int x, int y) {
        MachineSlots.upgrades(graphics, x + AutoFarmMenu.UPGRADE_X, y + AutoFarmMenu.UPGRADE_Y,
                1, AutoFarmBlockEntity.UPGRADE_SLOTS, true);
        for (int slot=0;slot<AutoFarmBlockEntity.UPGRADE_SLOTS;slot++)
            MachineSlots.upgradeMark(graphics,menu.getSlot(AutoFarmBlockEntity.SEED_SLOTS
                    +AutoFarmBlockEntity.CONDITION_SLOTS+slot),x,y);
    }

    private void renderInventory(GuiGraphics graphics, int x, int y) {
        graphics.drawString(font, Component.translatable("container.inventory"),
                x + AutoFarmMenu.INVENTORY_X, y + INV_LABEL_Y, MUTED, false);
        MachineSlots.player(graphics,x+AutoFarmMenu.INVENTORY_X,y+AutoFarmMenu.INVENTORY_Y,y+AutoFarmMenu.HOTBAR_Y);
    }

    /* ===================== 文案 ===================== */

    private Component statusText() {
        AutoFarmBlockEntity.FarmStatus[] values = AutoFarmBlockEntity.FarmStatus.values();
        int index = Mth.clamp(menu.data(1), 0, values.length - 1);
        return Component.translatable("status.recursivecraft.auto_farm."
                + values[index].name().toLowerCase(Locale.ROOT));
    }

    private int statusColor() {
        int status = Mth.clamp(menu.data(1), 0, AutoFarmBlockEntity.FarmStatus.values().length - 1);
        return status == AutoFarmBlockEntity.FarmStatus.RUNNING.ordinal() ? GREEN
                : status == AutoFarmBlockEntity.FarmStatus.IDLE.ordinal() ? DIM : RED;
    }

    private int cyclePercent() {
        int maximum = 0;
        for (int slot = 0; slot < SEED_COUNT; slot++) maximum = Math.max(maximum, menu.data(20 + slot));
        return Mth.clamp(maximum, 0, 100);
    }

    /** 床位异常时悬停给出的原因（沿用原有文案键）。 */
    private Component bedIssue(int slot, int support) {
        if (support == -1) {
            return Component.translatable("gui.recursivecraft.auto_farm.seed_unsupported");
        }
        Component seedName = menu.getSlot(slot).getItem().getHoverName();
        Component requirement = menu.conditionRequirement(slot);
        return Component.translatable(support == -2
                        ? "gui.recursivecraft.auto_farm.condition_detail_missing"
                        : "gui.recursivecraft.auto_farm.condition_detail_mismatch",
                seedName, requirement);
    }

    private static String compact(int value) {
        if (value >= 1_000_000) return String.format(Locale.ROOT, "%.1fM", value / 1_000_000F);
        if (value >= 1_000) return String.format(Locale.ROOT, "%.1fK", value / 1_000F);
        return Integer.toString(value);
    }

    /* ===================== 绘制原语 ===================== */

    /**
     * 面板：上宽下窄的踏步剪影 —— 1px 暗框 + 内亮线，每一条下沿都收
     * 「亮线 1px + 灰带 2px + 暗框 1px」。
     *
     * <p>主体（全宽）在 {@link #STEP_Y} 收口，下面只有物品栏那一列
     * （{@link #TAB_X0}..{@link #TAB_X1}）继续向下：左下、右下那两块什么都没有的空白
     * 被直接裁掉。裁完新露出来的三条边（主体左下沿、右下沿、下段底面）必须跟原生面板
     * 底边一样收口，平切会立刻显得像贴纸。踏步内直角处把下段那条竖亮线一直画到主体
     * 下沿那一行，让两条亮线在角上接成 L，不留 1px 缺口。
     */
    private void panelFrame(GuiGraphics g, int x, int y) {
        int right = x + PANEL_WIDTH;
        int bottom = y + PANEL_HEIGHT;
        int step = y + STEP_Y;
        int tabL = x + TAB_X0;
        int tabR = x + TAB_X1;

        // 面：主体（全宽）+ 下段（物品栏那一列）
        g.fill(x, y, right, step, PANEL);
        g.fill(tabL, step, tabR, bottom, PANEL);

        // 上沿 + 主体左右外沿（亮线到主体下沿倒角为止）
        g.fill(x, y, right, y + 1, EDGE);
        g.fill(x + 1, y + 1, right - 1, y + 2, HILITE);
        g.fill(x, y, x + 1, step, EDGE);
        g.fill(right - 1, y, right, step, EDGE);
        g.fill(x + 1, y + 1, x + 2, step - 4, HILITE);
        g.fill(right - 2, y + 1, right - 1, step - 4, HILITE);

        // 主体下沿：被裁掉的那两块空白原来的位置，左右两段各自收口。
        // 亮线/灰带比暗框多探 1px 到踏步那一列，角上正好和下段的竖亮线接成 L。
        g.fill(x + 1, step - 4, tabL + 1, step - 3, HILITE);
        g.fill(x + 1, step - 3, tabL + 1, step - 1, SG_EDGE);
        g.fill(x, step - 1, tabL + 1, step, EDGE);
        g.fill(tabR - 1, step - 4, right - 1, step - 3, HILITE);
        g.fill(tabR - 1, step - 3, right - 1, step - 1, SG_EDGE);
        g.fill(tabR - 1, step - 1, right, step, EDGE);

        // 下段两条竖边：暗框在外侧、亮线贴里侧，亮线追到主体下沿那一行去接角
        g.fill(tabL, step - 1, tabL + 1, bottom, EDGE);
        g.fill(tabR - 1, step - 1, tabR, bottom, EDGE);
        g.fill(tabL + 1, step - 4, tabL + 2, bottom - 4, HILITE);
        g.fill(tabR - 2, step - 4, tabR - 1, bottom - 4, HILITE);

        // 下段底面：亮线 1px + 灰带 2px + 暗框 1px
        g.fill(tabL + 1, bottom - 4, tabR - 1, bottom - 3, HILITE);
        g.fill(tabL + 1, bottom - 3, tabR - 1, bottom - 1, SG_EDGE);
        g.fill(tabL, bottom - 1, tabR, bottom, EDGE);
    }

    /**
     * 插槽组：18px 节距紧挨排布 —— 贴图自带的 1px 透明边合起来，正好就是槽面之间那 2px 缝。
     * 白框压在透明边上（所以用「只描最外一圈」的画法），外面留 1px 面板色，最外才是 1px 暗框。
     *
     * @param framed 侧栏里的那一列传 false：参考图里它只有白框，暗框由侧栏本身承担
     */
    private static void slotGroup(GuiGraphics g, int x, int y, int columns, int rows, boolean framed) {
        slotGroupPx(g, x, y, columns * AutoFarmMenu.SLOT_PITCH,
                rows * AutoFarmMenu.SLOT_PITCH, framed);
    }

    /**
     * 同上的像素尺寸版本：给「三行背包 + 快捷栏框在一个框里」用 —— 中间那 6px 间隔
     * 也是槽组的一部分，所以不能拆成两个框各描一次边。
     */
    private static void slotGroupPx(GuiGraphics g, int x, int y, int width, int height,
                                    boolean framed) {
        if (framed) {
            g.fill(x - 1, y - 1, x + width + 1, y + height + 1, SG_EDGE);
            g.fill(x, y, x + width, y + height, PANEL);
        }
        g.fill(x, y, x + width, y + 1, HILITE);
        g.fill(x, y + height - 1, x + width, y + height, HILITE);
        g.fill(x, y, x + 1, y + height, HILITE);
        g.fill(x + width - 1, y, x + width, y + height, HILITE);
    }

    /** Shared recessed slot frame around the item's 16 px position. */
    private static void slotBackground(GuiGraphics g, int x, int y) {
        AeUi.slotFrame(g, x - 1, y - 1, AeUi.PANEL);
    }

    /** 床位生长条：贴在槽面底部（原生同款做法，不要挂到格子下沿）。 */
    private static void bedProgress(GuiGraphics g, int x, int y, int support, int progress) {
        if (support == 0) return;
        g.fill(x + 2, y + 12, x + 16, y + 15, BAR_TRACK);
        int filled = support < 0 ? 14
                : Math.max(2, Math.round(14 * Mth.clamp(progress, 0, 100) / 100F));
        int color = support < 0 ? RED : progress >= 100 ? GREEN : ACCENT;
        g.fill(x + 2, y + 12, x + 2 + filled, y + 15, color);
    }

    /** 横向进度条：内凹槽 + 亮色填充（循环条与缓存条共用）。 */
    private static void renderBar(GuiGraphics g, int x, int y, int width, float ratio, int color) {
        g.fill(x, y, x + width, y + 4, METER_EDGE);
        g.fill(x, y, x + width - 1, y + 3, METER_BAR);
        int filled = Math.round((width - 2) * Mth.clamp(ratio, 0F, 1F));
        g.fill(x + 1, y + 1, x + 1 + filled, y + 3, color);
    }

    /**
     * 侧栏那两颗图标按钮。必须是真按钮：直接 {@code fill} 画出来的装饰既没有悬停高亮、
     * 也吃不到点击（踩过）。
     */
    private final class TabIconButton extends Button {
        private final int iconU;
        private final int iconV;

        private TabIconButton(int x, int y, Component name, int iconU, int iconV, OnPress onPress) {
            super(x, y, 24, 24, name, onPress, DEFAULT_NARRATION);
            this.iconU = iconU;
            this.iconV = iconV;
            setTooltip(Tooltip.create(name));
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            AeUi.button(graphics, getX(), getY(), width, height, active && isHovered());
            // 图标对着「灰面」居中，不是对着 24×24 的按钮盒子：盒子上面只有 框+亮线（2px），
            // 下面是 亮线+暗台阶+框（5px），盒中心比面中心低 1.5px。按 规范 07 的灰面中心真值 的做法把内容
            // 往上抬 2px（= padding-bottom 4px），横向还是居中。
            AeUi.icon(graphics, getX() + 4, getY() + 2, iconU, iconV);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // 标题与背包标题都在 renderBg 里按设计稿位置画，不复用原版的标签层
    }

    private final class AutoExportButton extends Button {
        private AutoExportButton(int x, int y, int width) {
            super(x, y, width, FarmOutputLayout.EXPORT_H, Component.translatable("gui.recursivecraft.auto_farm.auto_export"),
                    button -> sendButton(103), DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            setTooltip(Tooltip.create(Component.translatable(menu.automaticExport()
                    ? "gui.recursivecraft.auto_farm.auto_export_on"
                    : "gui.recursivecraft.auto_farm.auto_export_off")));
            renderAutoExportToggle(graphics, getX(), getY(), active && isHovered());
        }
    }

    /** 标题栏右侧那颗真按钮：运行 / 暂停。 */
    private final class RunButton extends Button {
        private RunButton(int x, int y, int width, int height, OnPress onPress) {
            super(x, y, width, height, Component.empty(), onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            // 只看悬停，不看焦点：点过一次之后组件会一直持有键盘焦点，
            // 用 isHoveredOrFocused() 会让高亮态常驻不褪。
            boolean hover = active && isHovered();
            AeUi.button(graphics, getX(), getY(), width, height, hover);
            Component label = Component.translatable(running()
                    ? "gui.recursivecraft.auto_farm.pause"
                    : "gui.recursivecraft.auto_farm.start");
            // 文字对着「灰面」居中：上边只有 框+亮线（2px），下边是 亮线+台阶+框（5px），
            // 盒中心比面中心低 1.5px，所以往上抬 2px（规范 07 的灰面中心真值）。
            // 颜色走三态（悬停时面转 #9CD3FF，白字压上去读不清，AE2 自己会换成 #517497）。
            graphics.drawString(font, label,
                    getX() + (width - font.width(label)) / 2,
                    getY() + (height - 8) / 2 - 2, AeUi.buttonText(hover, active), false);
        }
    }
}
