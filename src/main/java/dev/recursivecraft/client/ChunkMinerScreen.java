package dev.recursivecraft.client;

import appeng.items.tools.GuideItem;
import dev.recursivecraft.content.ChunkMinerBlockEntity;
import dev.recursivecraft.content.ChunkMinerMenu;
import dev.recursivecraft.network.ChunkMinerPayloads;
import guideme.GuidesCommon;
import guideme.PageAnchor;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * AE 风格区块采矿机界面。范围网格由菜单的最大半径推导；名单和产出缓存由服务端下发，
 * 只绘制、不加入 Menu 槽位。规范名单通过物品栏或 JEI 添加虚拟标记，空手点击取消。
 */
public final class ChunkMinerScreen extends FittedMachineScreen<ChunkMinerMenu> {
    /* ===================== 面板尺寸（源像素）===================== */

    private static final int PANEL_WIDTH = 362;
    private static final int PANEL_HEIGHT = 350;
    /** 左书签：高 58 = 2px 面 + 24 按钮 + 2px + 24 按钮 + 2px 面 + 4px 底倒角。 */
    private static final int LEFT_TAB_W = 30, LEFT_TAB_H = 58;
    /** 右书签：高 46 = 2px 面 + 18×2 槽组 + 2px 面 + 4px 底倒角。 */
    private static final int RIGHT_TAB_W = 23, RIGHT_TAB_H = 48;
    /** 书签探出面板的宽度（剪影居中要用）：书签往面板里多压 2px 盖住面板边框。 */
    private static final int LEFT_TAB_OUT = LEFT_TAB_W - 2;
    private static final int RIGHT_TAB_OUT = RIGHT_TAB_W - 2;
    /** 整块剪影 = 左书签探出 + 面板 + 右书签探出 = 412（MC 在缩放 3 / 窗口 1240 时的极限逻辑宽）。 */
    private static final int SILHOUETTE = LEFT_TAB_OUT + PANEL_WIDTH + RIGHT_TAB_OUT;
    /**
     * 玩家物品栏在<b>面板之外</b>：下面留 6px 缝再起一块 166×80 的槽组（AE 机器的惯例）。
     *
     * <p>166 = 1 + 1 + 9×18 + 1 + 1，80 = 1 + 1 + 3×18 + 4 + 18 + 1 + 1。
     */
    private static final int INV_GAP = 6;
    private static final int INV_BLOCK_W = 166, INV_BLOCK_H = 80;
    private static final int INV_BLOCK_X = (PANEL_WIDTH - INV_BLOCK_W) / 2;
    private static final int INV_BLOCK_Y = PANEL_HEIGHT + INV_GAP;

    /* ===================== 版式（相对面板左上角）===================== */

    private static final int TITLE_Y = 8, TITLE_H = 32;
    private static final int LEFT_X = 8, LEFT_W = 162;
    private static final int RIGHT_X = 176, RIGHT_W = 178;
    /** 卡片内边距（设计稿 .card 的 5px / 6px）。 */
    private static final int PAD_TOP = 5, PAD_SIDE = 6;
    private static final int RANGE_HEAD_Y = 46;
    private static final int GRID_Y = 64;
    private static final int RANGE_INFO_Y = 232;
    private static final int HEIGHT_Y = 254, HEIGHT_H = 60;
    private static final int MONITOR_Y = 46, MONITOR_H = 120;
    private static final int FILTER_Y = 172, FILTER_H = 100;
    private static final int OUT_CARD_Y = 278, OUT_CARD_H = 64;
    private static final int ACTIONS_Y = 327;
    private static final int ACTION_W = 52, ACTION_H = 16;
    private static final int RUN_W = 64, RUN_H = 24;
    private static final int MODE_W = 68, MODE_H = 18;
    private static final int STEP_W = 25, STEP_H = 16, STEP_GAP = 1, STEP_LABEL_W = 43;
    // 与种植站共用标签在前、开关在后的布局。
    private static final String AUTO_FLUSH_LABEL = "自动回传";
    private static final int TOGGLE_H = 14;
    /** 开关的纵向位置：贴着卡片头那 12px 行居中（面板坐标 284）。 */
    private static final int TOGGLE_Y = OUT_CARD_Y + 6;

    /** AE 槽位节距：槽面 16 + 贴图自带的 1px 透明边。 */
    private static final int PITCH = 18;
    private static final int WELL_COLS = 9;
    private static final int WELL_W = WELL_COLS * PITCH + 2;
    /** 过滤框（一屏 9 列 × 4 行）与产出框（9 列 × 2 行）。 */
    private static final int FILTER_ROWS = 4;
    private static final int FILTER_WELL_Y = FILTER_Y + 24;
    private static final int FILTER_WELL_H = FILTER_ROWS * PITCH + 2;
    private static final int OUT_ROWS = 2;
    private static final int OUT_WELL_Y = OUT_CARD_Y + 21;
    private static final int OUT_WELL_H = OUT_ROWS * PITCH + 2;
    /** 卡片内容区（面板坐标）：卡 x/y + 1px 边框 + 内边距。 */
    private static final int LEFT_CONTENT_X = LEFT_X + 1 + PAD_SIDE;
    private static final int RIGHT_CONTENT_X = RIGHT_X + 1 + PAD_SIDE;
    private static final int RIGHT_CONTENT_Y = MONITOR_Y + 1 + PAD_TOP;
    /** 步进按钮的横向锚点（左列内容区）。 */
    private static final int STEP_ROW_X = LEFT_CONTENT_X;
    private static final int STEP_ROW_Y = HEIGHT_Y + 20;
    private static final int STEP_LABEL_CENTER =
            STEP_ROW_X + 2 * (STEP_W + STEP_GAP) + STEP_LABEL_W / 2;

    /* ===================== 状态 ===================== */

    /** 框选区块的第一个角（还没点第二个角时有效），{@code MIN_VALUE} = 没有待定角。 */
    private int firstCornerX = Integer.MIN_VALUE;
    private int firstCornerZ = Integer.MIN_VALUE;

    private Button runButton;
    private Button modeButton;
    /** 服务端下发的过滤列表（只读镜像）。 */
    private List<ItemStack> filterList = List.of();
    private int filterScroll;
    /** 服务端下发的产出缓存（只读镜像）。 */
    private List<ItemStack> outputList = List.of();
    private int outputScroll;

    /** 读数（走 {@link ChunkMinerPayloads.Readout}，因为 ContainerData 会被截成 short）。 */
    private int feStored, feCapacity, aeStored, aeCapacity, bufferedItems;
    private int probeTicker;

    private int cursorX = Integer.MIN_VALUE;
    private int cursorY = Integer.MIN_VALUE;


    @Override protected int leftRail() { return LEFT_TAB_OUT; }
    @Override protected int rightRail() { return RIGHT_TAB_OUT; }

    public ChunkMinerScreen(ChunkMinerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        // 只报**面板本体**的尺寸，左右书签靠左移 leftPos 来让出位置（见 init）：
        // leftPos 必须是面板原点 —— 菜单里那套槽位锚点是相对面板写的，槽位渲染用的是
        // {@code leftPos + slot.x}，这里要是报剪影宽再自己 +28，画出来的框就会比真槽位右移 28px。
        imageWidth = PANEL_WIDTH;
        imageHeight = INV_BLOCK_Y + INV_BLOCK_H;
        titleLabelX = 0;
        titleLabelY = 0;
    }

    /** 面板左沿的屏幕 X。 */
    private int panelX() {
        return leftPos;
    }

    private int panelY() {
        return topPos;
    }

    /** 面板左沿的屏幕 X（夹具断言「画的框」与「真槽位」在同一坐标系，必须等于 {@code getGuiLeft()}）。 */
    public int panelLeft() {
        return getGuiLeft();
    }

    /** 面板上沿的屏幕 Y。 */
    public int panelTop() {
        return getGuiTop();
    }

    @Override
    protected void init() {
        super.init();
        int x = panelX();
        int y = panelY();

        runButton = addRenderableWidget(new AeTextButton(
                x + RIGHT_X + RIGHT_W - 8 - RUN_W, y + TITLE_Y + (TITLE_H - RUN_H) / 2,
                RUN_W, RUN_H, this::runLabel, button -> sendButton(110)));

        // 左书签：齿轮开设置页、问号开 AE2 原生指南（GuideME）。
        int tabButtonX = x - LEFT_TAB_OUT + (LEFT_TAB_W - 24) / 2;
        addRenderableWidget(new AeIconTabButton(tabButtonX, y + 4,
                Component.translatable("gui.recursivecraft.chunk_miner.settings"), 32, 64,
                button -> openSettings()));
        addRenderableWidget(new AeIconTabButton(tabButtonX, y + 30,
                Component.translatable("gui.recursivecraft.chunk_miner.help"), 176, 0,
                button -> openGuide()));

        // 高度范围：左右各两颗步进（−10 / −1 ／ +1 / +10），读数夹在正中间。
        addStepButtons(x + STEP_ROW_X, y + STEP_ROW_Y, 100);
        addStepButtons(x + STEP_ROW_X, y + STEP_ROW_Y + 18, 104);

        // 面板底部那一行：边界 / 全息 / 重置。设计稿里它是三个文字读数，
        // 落地必须能点 —— 三颗窄按钮并排，状态写在标签里（规范 07：文字按钮不带图标）。
        addRenderableWidget(new AeTextButton(x + LEFT_X, y + ACTIONS_Y, ACTION_W, ACTION_H,
                this::previewLabel, button -> sendButton(112)));
        addRenderableWidget(new AeTextButton(x + LEFT_X + ACTION_W + 2, y + ACTIONS_Y,
                ACTION_W, ACTION_H, this::hologramLabel, button -> sendButton(114)));
        addRenderableWidget(new AeTextButton(x + LEFT_X + 2 * (ACTION_W + 2), y + ACTIONS_Y,
                ACTION_W, ACTION_H,
                () -> Component.translatable("gui.recursivecraft.chunk_miner.reset"),
                button -> sendButton(111)));

        // 模式切换只修改黑白名单语义，不改变名单内容。
        modeButton = addRenderableWidget(new AeTextButton(
                x + RIGHT_X + RIGHT_W - 1 - PAD_SIDE - MODE_W,
                y + FILTER_Y + 1 + PAD_TOP + (12 - MODE_H) / 2,
                MODE_W, MODE_H, this::modeLabel, button -> sendButton(113)));
        // 过滤列表与产出缓存都是服务端权威的只读状态（没有槽位），开界面时拉一次。
        PacketDistributor.sendToServer(new ChunkMinerPayloads.Request(menu.minerPos().asLong()));
    }

    /** 步进按钮：−10 / −1 ｜ 读数 ｜ +1 / +10。 */
    private void addStepButtons(int x, int y, int firstId) {
        String[] labels = {"-10", "-1", "+1", "+10"};
        int[] offsets = {0, STEP_W + STEP_GAP, 2 * (STEP_W + STEP_GAP) + STEP_LABEL_W,
                3 * (STEP_W + STEP_GAP) + STEP_LABEL_W};
        for (int index = 0; index < labels.length; index++) {
            final int id = firstId + index;
            final Component label = Component.literal(labels[index]);
            addRenderableWidget(new AeTextButton(x + offsets[index], y, STEP_W, STEP_H,
                    () -> label, button -> sendButton(id)));
        }
    }

    private void openSettings() {
        if (minecraft != null) {
            minecraft.setScreen(new AePlaceholderScreen(this,
                    Component.translatable("block.recursivecraft.chunk_miner")));
        }
    }

    /** 问号走 AE2 原生指南（GuideME），页面 ID {@code recursivecraft:chunk_miner}。 */
    private void openGuide() {
        if (minecraft == null || minecraft.player == null) return;
        GuidesCommon.openGuide(minecraft.player, GuideItem.GUIDE_ID,
                PageAnchor.page(ResourceLocation.fromNamespaceAndPath(
                        "recursivecraft", "chunk_miner")));
    }

    private void sendButton(int id) {
        if (minecraft != null && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id);
        }
    }

    @Override
    public void removed() {
        ChunkMinerRangeRenderer.clear(menu.minerPos());
        super.removed();
    }

    /* ===================== 服务端下发 ===================== */

    /** 服务端下发过滤列表时刷新本地镜像。 */
    public void updateFilterState(ChunkMinerPayloads.FilterState state) {
        if (state.position() != menu.minerPos().asLong()) return;
        List<ItemStack> items = new ArrayList<>(state.items().size());
        for (String raw : state.items()) {
            ItemStack stack = resolveStack(raw);
            if (!stack.isEmpty()) items.add(stack);
        }
        filterList = List.copyOf(items);
        filterScroll = Mth.clamp(filterScroll, 0, maxFilterScroll());
    }

    /** 服务端下发读数（能量 + 产出缓存）。 */
    public void updateReadout(ChunkMinerPayloads.Readout readout) {
        if (readout.position() != menu.minerPos().asLong()) return;
        feStored = Math.max(0, readout.feStored());
        feCapacity = Math.max(0, readout.feCapacity());
        aeStored = Math.max(0, readout.aeStored());
        aeCapacity = Math.max(0, readout.aeCapacity());
        bufferedItems = Math.max(0, readout.bufferedItems());
        List<ItemStack> items = new ArrayList<>(readout.buffer().size());
        for (String raw : readout.buffer()) {
            ItemStack stack = resolveStack(raw);
            if (!stack.isEmpty()) items.add(stack);
        }
        outputList = List.copyOf(items);
        outputScroll = Mth.clamp(outputScroll, 0, maxOutputScroll());
    }

    /** 读数里的一条：{@code id} 或 {@code id=数量}（产出缓存的写法同自动种植站）。 */
    private static ItemStack resolveStack(String raw) {
        if (raw == null || raw.isBlank()) return ItemStack.EMPTY;
        String id = raw;
        int count = 1;
        int split = raw.indexOf('=');
        if (split > 0) {
            id = raw.substring(0, split);
            try {
                count = Math.max(1, Integer.parseInt(raw.substring(split + 1)));
            } catch (NumberFormatException ignored) {
                count = 1;
            }
        }
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null) return ItemStack.EMPTY;
        Item item = BuiltInRegistries.ITEM.get(location);
        return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item, count);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (runButton != null) runButton.setMessage(runLabel());
        if (modeButton != null) modeButton.setMessage(modeLabel());
        // 产出缓存与能量是活的：每 10 刻（2 Hz）拉一帧读数。关掉界面就不再发，自然停流。
        if (++probeTicker >= 10) {
            probeTicker = 0;
            PacketDistributor.sendToServer(new ChunkMinerPayloads.Probe(menu.minerPos().asLong()));
        }
    }

    /* ===================== 文案 ===================== */

    private Component runLabel() {
        return Component.translatable(menu.data(6) != 0
                ? "gui.recursivecraft.chunk_miner.pause"
                : "gui.recursivecraft.chunk_miner.start");
    }

    private Component modeLabel() {
        return Component.translatable(menu.data(25) == 0
                ? "gui.recursivecraft.chunk_miner.filter.blacklist"
                : "gui.recursivecraft.chunk_miner.filter.whitelist");
    }

    private Component previewLabel() {
        return Component.translatable(menu.data(17) != 0
                ? "gui.recursivecraft.chunk_miner.preview_short_on"
                : "gui.recursivecraft.chunk_miner.preview_short_off");
    }

    private Component hologramLabel() {
        return Component.translatable(menu.data(33) != 0
                ? "gui.recursivecraft.chunk_miner.hologram_short_on"
                : "gui.recursivecraft.chunk_miner.hologram_short_off");
    }

    private Component statusText() {
        ChunkMinerBlockEntity.MinerStatus[] values = ChunkMinerBlockEntity.MinerStatus.values();
        int index = Mth.clamp(menu.data(7), 0, values.length - 1);
        return Component.translatable("status.recursivecraft.chunk_miner."
                + values[index].name().toLowerCase(Locale.ROOT));
    }

    private int statusColor() {
        int status = Mth.clamp(menu.data(7), 0, ChunkMinerBlockEntity.MinerStatus.values().length - 1);
        return status == ChunkMinerBlockEntity.MinerStatus.RUNNING.ordinal() ? AeUi.GREEN
                : status == ChunkMinerBlockEntity.MinerStatus.COMPLETE.ordinal() ? AeUi.ACCENT
                : status == ChunkMinerBlockEntity.MinerStatus.IDLE.ordinal() ? AeUi.MUTED : AeUi.RED;
    }

    private Component clipped(Component component, int width) {
        return Component.literal(font.plainSubstrByWidth(component.getString(), width));
    }

    /* ===================== 混排文字：ASCII 段压到共底线 ===================== */

    /**
     * 画一行「汉字 + 数字」混排文字。
     *
     * <p>MC 默认字体的 ASCII 字形只有 7px 高、和 8px 高的汉字**顶端对齐**，于是数字看上去
     * 悬在汉字基线之上（「开采 12,480」这种最明显）。设计稿里两者是**共底线**的，所以这里把
     * ASCII 那几段单独下移 1px。纯 ASCII 或纯汉字的行不动 —— 那样只会把别的界面已有的对齐搞乱。
     */
    private void drawLine(GuiGraphics graphics, Component text, int x, int y, int color) {
        drawLine(graphics, text.getString(), x, y, color, false);
    }

    /** 同上，直接用字符串。 */
    private void drawLine(GuiGraphics graphics, String text, int x, int y, int color) {
        drawLine(graphics, text, x, y, color, false);
    }

    /** 强制下移版：紧挨着汉字标签的**纯数字**读数（右侧计数、量槽数值）也要跟着对齐。 */
    private void drawNumber(GuiGraphics graphics, String text, int x, int y, int color) {
        drawLine(graphics, text, x, y, color, true);
    }

    private void drawLine(GuiGraphics graphics, String text, int x, int y, int color,
                          boolean forceShift) {
        if (text.isEmpty()) return;
        boolean mixed = forceShift;
        if (!mixed) {
            for (int index = 0; index < text.length(); index++) {
                if (text.charAt(index) >= 0x80) {
                    mixed = true;
                    break;
                }
            }
        }
        if (!mixed) {
            graphics.drawString(font, text, x, y, color, false);
            return;
        }
        int cursor = x;
        int start = 0;
        boolean ascii = text.charAt(0) < 0x80;
        for (int index = 1; index <= text.length(); index++) {
            boolean next = index < text.length() && text.charAt(index) < 0x80;
            if (index == text.length() || next != ascii) {
                String run = text.substring(start, index);
                graphics.drawString(font, run, cursor, y + (ascii ? 1 : 0), color, false);
                cursor += font.width(run);
                start = index;
                ascii = next;
            }
        }
    }

    private static String compact(int value) {
        if (value >= 1_000_000) return String.format(Locale.ROOT, "%.1fM", value / 1_000_000F);
        if (value >= 1_000) return String.format(Locale.ROOT, "%.1fK", value / 1_000F);
        return Integer.toString(value);
    }

    private static String grouped(int value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    /** 游标的世界 X（方块坐标）：机器所在区块 + 相对区块号，再取区块内偏移。 */
    private int worldX() {
        return (((menu.minerPos().getX() >> 4) + menu.data(10)) << 4)
                + Mth.clamp(menu.data(12), 0, 15);
    }

    /** 游标的世界 Z。 */
    private int worldZ() {
        return (((menu.minerPos().getZ() >> 4) + menu.data(11)) << 4)
                + Mth.clamp(menu.data(13), 0, 15);
    }

    /* ===================== 渲染 ===================== */

    @Override
    protected void renderContent(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        cursorX = mouseX;
        cursorY = mouseY;

        super.renderContent(graphics, mouseX, mouseY, partialTick);
    }
    @Override protected void renderOverlay(GuiGraphics graphics, int sx, int sy, float partialTick) {
        int mouseX=(int)local(sx), mouseY=(int)local(sy);
        GuiLayering.beginTooltip(graphics);
        // 过滤框 / 产出框都不是槽位，AbstractContainerScreen 不会给它们出 tooltip。
        if (hoveredSlot == null) {
            ItemStack hovered = hoveredWellStack(mouseX, mouseY);
            if (!hovered.isEmpty()) {
                GuiLayering.tooltip(graphics, font, List.of(
                        hovered.getHoverName(), hoveredWellHint(mouseX, mouseY)), sx, sy);
            }
        }
        renderTooltip(graphics, sx, sy);
        GuiLayering.endTooltip(graphics);
    }

    /** 当前鼠标下的框内物品（过滤框 / 产出框），没有就返回空。 */
    private ItemStack hoveredWellStack(double mouseX, double mouseY) {
        int wellX = panelX() + RIGHT_CONTENT_X;

        int index = wellCellAt(mouseX, mouseY, wellX, panelY() + FILTER_WELL_Y,
                WELL_W, FILTER_WELL_H, FILTER_ROWS, filterList, filterScroll);
        if (index >= 0) return filterList.get(index);
        index = wellCellAt(mouseX, mouseY, wellX, panelY() + OUT_WELL_Y,
                WELL_W, OUT_WELL_H, OUT_ROWS, outputList, outputScroll);
        return index >= 0 ? outputList.get(index) : ItemStack.EMPTY;
    }

    /** 框内那一格的说明行：过滤框是「左键取消标记」，产出框是数值说明。 */
    private Component hoveredWellHint(double mouseX, double mouseY) {

        int wellX = panelX() + RIGHT_CONTENT_X;
        boolean filterCell = wellCellAt(mouseX, mouseY, wellX, panelY() + FILTER_WELL_Y,
                WELL_W, FILTER_WELL_H, FILTER_ROWS, filterList, filterScroll) >= 0;
        if (filterCell) {
            // 手上拿着方块 = 这一下是「放入」；空手才是「取消标记」。
            return Component.translatable(carryingBlock()
                    ? "gui.recursivecraft.chunk_miner.filter.drop_hint"
                    : "gui.recursivecraft.chunk_miner.filter.click_to_remove");
        }
        return Component.translatable("gui.recursivecraft.chunk_miner.output_take");
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBg(graphics, partialTick, mouseX, mouseY);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = panelX();
        int y = panelY();
        AeUi.panel(graphics, x, y, PANEL_WIDTH, PANEL_HEIGHT);
        // 书签先画：它们压在面板边框上，接缝那一侧要用面板色补条盖掉面板自己的边。
        AeUi.sideTab(graphics, x - LEFT_TAB_OUT, y, LEFT_TAB_W, LEFT_TAB_H, true);
        renderTitleBar(graphics, x, y);
        renderRangePanel(graphics, x, y, mouseX, mouseY);
        renderHeightCard(graphics, x, y);
        renderMonitorCard(graphics, x, y);
        renderFilterCard(graphics, x, y, mouseX, mouseY);
        renderOutputCard(graphics, x, y, mouseX, mouseY);
        renderUpgradeSlots(graphics, x, y);
        renderInventory(graphics, x, y, mouseX, mouseY);
    }

    private void renderTitleBar(GuiGraphics graphics, int x, int y) {
        int textY = y + TITLE_Y + (TITLE_H - 8) / 2;
        Component title = Component.translatable("block.recursivecraft.chunk_miner");
        drawLine(graphics, title, x + LEFT_X, textY, AeUi.TEXT);

        // 「网络离线，已自动暂停」也算离线：只有真的还连着网络才点绿灯。
        int statusIndex = Mth.clamp(menu.data(7), 0, ChunkMinerBlockEntity.MinerStatus.values().length - 1);
        ChunkMinerBlockEntity.MinerStatus status =
                ChunkMinerBlockEntity.MinerStatus.values()[statusIndex];
        boolean online = status != ChunkMinerBlockEntity.MinerStatus.UNBOUND
                && status != ChunkMinerBlockEntity.MinerStatus.PAUSED_NETWORK;
        Component net = Component.translatable(online
                ? "gui.recursivecraft.network_connected"
                : "gui.recursivecraft.network_unbound");
        int netColor = online ? AeUi.GREEN : AeUi.RED;
        int badgeX = x + LEFT_X + font.width(title) + 8;
        graphics.fill(badgeX, textY + 1, badgeX + 5, textY + 6, netColor);
        drawLine(graphics, net, badgeX + 8, textY, netColor);

        // 状态写在网络徽标后面，宽度只剩到「暂停」按钮左边 —— 超了就用字体裁，别压到按钮上。
        int statusX = badgeX + 8 + font.width(net) + 8;
        int statusLimit = x + RIGHT_X + RIGHT_W - 8 - RUN_W - 8 - statusX;
        if (statusLimit > 24) {
            drawLine(graphics, clipped(statusText(), statusLimit), statusX, textY, statusColor());
        }
    }

    /* ===================== 左栏：区块范围 ===================== */

    private void renderRangePanel(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        int headY = y + RANGE_HEAD_Y + 2;
        Component head = Component.translatable("gui.recursivecraft.chunk_miner.range");
        drawLine(graphics, head, x + LEFT_X, headY, AeUi.TEXT);
        int rangeWidth = menu.data(1) - menu.data(0) + 1;
        int rangeDepth = menu.data(3) - menu.data(2) + 1;
        Component current = Component.translatable(
                "gui.recursivecraft.chunk_miner.range_current", rangeWidth, rangeDepth);
        drawLine(graphics, current,
                x + LEFT_X + LEFT_W - font.width(current), headY, AeUi.FAINT);
        Component hint = Component.translatable("gui.recursivecraft.chunk_miner.range_hint");
        int hintX = x + LEFT_X + font.width(head) + 8;
        int hintLimit = x + LEFT_X + LEFT_W - font.width(current) - 8 - hintX;
        if (font.width(hint) <= hintLimit) {
            drawLine(graphics, hint, hintX, headY, AeUi.FAINT);
        }
        renderRangeGrid(graphics, x + LEFT_X, y + GRID_Y, mouseX, mouseY);

        int columns = menu.data(16);
        int height = Math.max(1, menu.data(5) - menu.data(4) + 1);
        Component target = Component.translatable("gui.recursivecraft.chunk_miner.target",
                grouped(columns), grouped(columns * height), grouped(menu.data(32)));
        drawLine(graphics, clipped(target, LEFT_W), x + LEFT_X, y + RANGE_INFO_Y, AeUi.MUTED);
    }

    /**
     * 9×9 区块格：选中区用 1px 高亮描边 + 底色提亮，两个角各一个 3×3 小方块，
     * 机器自己那格带一个 6×6 标记。网格边长与反解全部跟着 {@link ChunkMinerMenu#rangeSpan()} 走。
     */
    private void renderRangeGrid(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        int radius = ChunkMinerMenu.maxRangeRadius();
        int span = ChunkMinerMenu.rangeSpan();
        int minX = menu.data(0), maxX = menu.data(1);
        int minZ = menu.data(2), maxZ = menu.data(3);
        int hoverChunkX = (int) Math.floor((mouseX - x) / (double) PITCH);
        int hoverChunkZ = (int) Math.floor((mouseY - y) / (double) PITCH);
        boolean hoverInside = mouseX >= x && mouseY >= y
                && hoverChunkX >= 0 && hoverChunkX < span
                && hoverChunkZ >= 0 && hoverChunkZ < span;
        for (int gz = 0; gz < span; gz++) {
            for (int gx = 0; gx < span; gx++) {
                int chunkX = gx - radius;
                int chunkZ = gz - radius;
                boolean selected = chunkX >= minX && chunkX <= maxX
                        && chunkZ >= minZ && chunkZ <= maxZ;
                boolean hovered = hoverInside && hoverChunkX == gx && hoverChunkZ == gz;
                int cellX = x + gx * PITCH;
                int cellY = y + gz * PITCH;
                // 槽面结构照 AE 原生：16×16 面 + 顶行一条 #9A9FB4（规范 01 的槽组剖面）。
                slotFace(graphics, cellX + 1, cellY + 1,
                        selected ? 0xFFC6CAD6 : AeUi.SUNK);
                if (hovered) {
                    graphics.fill(cellX + 1, cellY + 1, cellX + 17, cellY + 2, AeUi.ACCENT);
                }
                if (chunkX == 0 && chunkZ == 0) {
                    graphics.fill(cellX + 5, cellY + 5, cellX + 13, cellY + 13, AeUi.HILITE);
                    graphics.fill(cellX + 6, cellY + 6, cellX + 12, cellY + 12, AeUi.EDGE);
                }
            }
        }
        int left = x + (minX + radius) * PITCH;
        int top = y + (minZ + radius) * PITCH;
        int right = x + (maxX + radius + 1) * PITCH;
        int bottom = y + (maxZ + radius + 1) * PITCH;
        outline(graphics, left, top, right - left, bottom - top, AeUi.ACCENT);
        cornerMark(graphics, left, top);
        cornerMark(graphics, right - PITCH, bottom - PITCH);
        if (firstCornerX != Integer.MIN_VALUE) {
            outline(graphics, x + (firstCornerX + radius) * PITCH,
                    y + (firstCornerZ + radius) * PITCH, PITCH, PITCH, AeUi.ACCENT);
        }
    }

    private static void cornerMark(GuiGraphics graphics, int cellX, int cellY) {
        graphics.fill(cellX + PITCH - 5, cellY + 2, cellX + PITCH - 2, cellY + 5, AeUi.ACCENT);
    }

    /* ===================== 左栏：高度范围 ===================== */

    private void renderHeightCard(GuiGraphics graphics, int x, int y) {
        AeUi.card(graphics, x + LEFT_X, y + HEIGHT_Y, LEFT_W, HEIGHT_H);
        int headY = y + HEIGHT_Y + 1 + PAD_TOP + 2;
        drawLine(graphics, Component.translatable("gui.recursivecraft.chunk_miner.height"),
                x + LEFT_CONTENT_X, headY, AeUi.TEXT);
        Component legend = Component.translatable("gui.recursivecraft.chunk_miner.height_legend");
        drawLine(graphics, legend,
                x + LEFT_X + LEFT_W - 1 - PAD_SIDE - font.width(legend), headY, AeUi.FAINT);
        // 两行读数夹在中间那 43px 里（左右各两颗步进按钮由 widget 层画）。
        stepLabel(graphics, x + STEP_LABEL_CENTER, y + STEP_ROW_Y,
                Component.translatable("gui.recursivecraft.chunk_miner.min_y_short"), menu.data(4));
        stepLabel(graphics, x + STEP_LABEL_CENTER, y + STEP_ROW_Y + 18,
                Component.translatable("gui.recursivecraft.chunk_miner.max_y_short"), menu.data(5));
    }

    /** 「最低 64」：标签 MUTED + 数值 TEXT，整组居中。 */
    private void stepLabel(GuiGraphics graphics, int centerX, int y, Component label, int value) {
        Component number = Component.literal(Integer.toString(value));
        int width = font.width(label) + 4 + font.width(number);
        int textX = centerX - width / 2;
        int textY = y + (STEP_H - 8) / 2 - 1;
        drawLine(graphics, label, textX, textY, AeUi.MUTED);
        drawNumber(graphics, number.getString(), textX + font.width(label) + 4, textY, AeUi.TEXT);
    }

    /* ===================== 右栏：运行监控 ===================== */

    private void renderMonitorCard(GuiGraphics graphics, int x, int y) {
        AeUi.card(graphics, x + RIGHT_X, y + MONITOR_Y, RIGHT_W, MONITOR_H);
        int left = x + RIGHT_CONTENT_X;
        int right = x + RIGHT_X + RIGHT_W - 1 - PAD_SIDE;
        int top = y + RIGHT_CONTENT_Y;
        int width = right - left;

        drawLine(graphics, Component.translatable("gui.recursivecraft.chunk_miner.monitor"),
                left, top + 2, AeUi.TEXT);
        int total = Math.max(1, menu.data(16));
        int done = menu.data(15);
        float progress = Mth.clamp(done / (float) total, 0F, 1F);
        Component columnProgress = Component.translatable(
                "gui.recursivecraft.chunk_miner.column_progress", Math.round(progress * 100F));
        drawLine(graphics, columnProgress, right - font.width(columnProgress), top + 2, AeUi.FAINT);
        // 列进度条：内凹槽 + 亮蓝填充（设计稿 .bar 的剖面）。
        int barY = top + 14;
        graphics.fill(left, barY, right, barY + 6, AeUi.EDGE);
        graphics.fill(left + 1, barY + 1, right - 1, barY + 5, AeUi.SHADOW);
        int filled = Math.round((width - 4) * progress);
        if (filled > 0) graphics.fill(left + 2, barY + 2, left + 2 + filled, barY + 4, AeUi.ACCENT);

        int row = top + 24;
        Component cursorLabel = Component.translatable("gui.recursivecraft.chunk_miner.cursor");
        drawLine(graphics, cursorLabel, left, row, AeUi.MUTED);
        Component columns = Component.literal(grouped(done) + " / " + grouped(total));
        int positionX = left + font.width(cursorLabel) + 4;
        // 世界坐标可能是六位数，先按「右边那对数要占多少」把位置读数裁掉，别让两段叠在一起。
        int positionSpace = right - font.width(columns) - 6 - positionX;
        drawNumber(graphics,
                clipped(Component.literal(worldX() + ", " + menu.data(14) + ", " + worldZ()),
                        Math.max(0, positionSpace)).getString(),
                positionX, row, AeUi.TEXT);
        drawNumber(graphics, columns.getString(), right - font.width(columns), row, AeUi.MUTED);

        row += 15;
        row = meterRow(graphics, left, row, width, "FE", feStored, feCapacity,
                compact(feStored), AeMeterStyle.ENERGY_FE);
        row = meterRow(graphics, left, row, width, "AE", aeStored, aeCapacity,
                compact(aeStored), AeMeterStyle.ENERGY_AE);

        drawLine(graphics, Component.translatable("gui.recursivecraft.chunk_miner.supply"),
                left, row, AeUi.MUTED);
        drawLine(graphics, supplyText(), left + 38, row, AeUi.TEXT);

        row += 15;
        statRow(graphics, left, right, row,
                "gui.recursivecraft.chunk_miner.mined", menu.data(26),
                "gui.recursivecraft.chunk_miner.filtered", menu.data(31));
        row += 14;
        statRow(graphics, left, right, row,
                "gui.recursivecraft.chunk_miner.skipped", menu.data(32),
                "gui.recursivecraft.chunk_miner.cached", bufferedItems);
    }

    /**
     * 一行两组「标签 + 数值」：按实际字宽顺排，最后那个数值裁到卡片右沿。
     *
     * <p>不能把数值摆在写死的列上 —— 世界坐标、六位数计数一撑开就会和右边的标签叠字。
     */
    private void statRow(GuiGraphics graphics, int left, int right, int y,
                         String labelKey, int value, String secondKey, int secondValue) {
        int x = left;
        Component label = Component.translatable(labelKey);
        drawLine(graphics, label, x, y, AeUi.MUTED);
        x += font.width(label) + 4;
        Component number = Component.literal(grouped(value));
        drawNumber(graphics, number.getString(), x, y, AeUi.TEXT);
        x += font.width(number) + 5;
        drawLine(graphics, "·", x, y, AeUi.FAINT);
        x += font.width("·") + 5;
        Component second = Component.translatable(secondKey);
        drawLine(graphics, second, x, y, AeUi.MUTED);
        x += font.width(second) + 4;
        drawNumber(graphics, clipped(Component.literal(grouped(secondValue)), right - x).getString(),
                x, y, AeUi.TEXT);
    }

    /** 一行量槽：「标签 + 横条 + 数值」，返回下一行的 Y。 */
    private int meterRow(GuiGraphics graphics, int left, int row, int width,
                         String label, int stored, int capacity, String value, int color) {
        drawLine(graphics, label, left, row, AeUi.MUTED);
        int valueWidth = font.width(value);
        int barX = left + 20;
        int barRight = left + width - valueWidth - 5;
        if (barRight - barX > 8) {
            AeMeterStyle.hBar(graphics, barX, row + 1, barRight - barX, 7,
                    capacity > 0 ? stored / (float) capacity : 0F, color);
        }
        drawNumber(graphics, value, left + width - valueWidth, row, AeUi.TEXT);
        return row + 15;
    }

    /** 「供能」那一格：混合 320+180 这种紧凑读数。 */
    private Component supplyText() {
        ChunkMinerBlockEntity.EnergySource[] values = ChunkMinerBlockEntity.EnergySource.values();
        ChunkMinerBlockEntity.EnergySource source = values[
                Mth.clamp(menu.data(18), 0, values.length - 1)];
        return switch (source) {
            case FE -> Component.translatable("gui.recursivecraft.chunk_miner.supply_fe",
                    menu.data(19));
            case AE -> Component.translatable("gui.recursivecraft.chunk_miner.supply_ae",
                    menu.data(20));
            case HYBRID -> Component.translatable("gui.recursivecraft.chunk_miner.supply_hybrid",
                    menu.data(19), menu.data(20));
            case NONE -> Component.translatable("gui.recursivecraft.chunk_miner.supply_none");
        };
    }

    /* ===================== 右栏：方块过滤 ===================== */

    private void renderFilterCard(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        AeUi.card(graphics, x + RIGHT_X, y + FILTER_Y, RIGHT_W, FILTER_H);
        int left = x + RIGHT_CONTENT_X;
        int headY = y + FILTER_Y + 1 + PAD_TOP + 2;
        drawLine(graphics, Component.translatable("gui.recursivecraft.chunk_miner.filters"),
                left, headY, AeUi.TEXT);
        int wellTop = y + FILTER_WELL_Y;
        renderWell(graphics, left, wellTop, WELL_W, FILTER_WELL_H, FILTER_ROWS,
                filterList, filterScroll, AeUi.RED);
        if (filterList.isEmpty()) {
            Component empty = Component.translatable(
                    "gui.recursivecraft.chunk_miner.filter.empty_hint");
            drawLine(graphics, clipped(empty, WELL_W - 10), left + 5, wellTop + 6, AeUi.FAINT);
        }
    }

    /* ===================== 右栏：待回传产物 ===================== */

    private void renderOutputCard(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        AeUi.card(graphics, x + RIGHT_X, y + OUT_CARD_Y, RIGHT_W, OUT_CARD_H);
        int left = x + RIGHT_CONTENT_X;
        int headY = y + OUT_CARD_Y + 1 + PAD_TOP + 2;
        Component title = Component.translatable("gui.recursivecraft.chunk_miner.pending_output");
        drawLine(graphics, title, left, headY, AeUi.TEXT);
        // 组数改紧凑写法：右上角让给自动回传开关（开关 + 标签 63px 起）。
        Component count = Component.translatable(
                "gui.recursivecraft.chunk_miner.buffered_groups_short", grouped(menu.data(27)));
        drawLine(graphics, count, left + font.width(title) + 6, headY, AeUi.FAINT);
        int labelX = autoFlushToggleX();
        graphics.drawString(font, AUTO_FLUSH_LABEL, labelX, autoFlushToggleY() + 3, AeUi.TEXT, false);
        AeUi.toggle(graphics, labelX + font.width(AUTO_FLUSH_LABEL) + 8, autoFlushToggleY() + 1,
                menu.data(34) != 0, autoFlushToggleHit(mouseX, mouseY));
        renderWell(graphics, left, y + OUT_WELL_Y, WELL_W, OUT_WELL_H, OUT_ROWS,
                outputList, outputScroll, AeUi.ACCENT);
    }

    /** AE 标准开关的占位宽度：轨道 + 缝 + 标签。 */
    private int autoFlushToggleWidth() {
        return 23 + 8 + font.width(AUTO_FLUSH_LABEL);
    }

    private int autoFlushToggleX() {
        return panelX() + RIGHT_X + RIGHT_W - 1 - PAD_SIDE - autoFlushToggleWidth();
    }

    private int autoFlushToggleY() {
        return panelY() + TOGGLE_Y;
    }

    private boolean autoFlushToggleHit(double mouseX, double mouseY) {
        int tx = autoFlushToggleX();
        int ty = autoFlushToggleY();
        return mouseX >= tx && mouseX < tx + autoFlushToggleWidth()
                && mouseY >= ty && mouseY < ty + TOGGLE_H;
    }

    /* ===================== 自适应框（规范 01 的自适应框）===================== */

    /**
     * 自适应框：空的时候只有一个框底（一颗格子都不画），有内容才长格 ——
     * 白框只罩住**真正用到的那几列 / 行**；超过一屏时框内右侧长出 2px 滚动条。
     *
     * @param interactive true = 过滤框（悬停给红圈，左键点掉）；false = 产出框（纯读数）
     */
    private void renderWell(GuiGraphics graphics, int x, int y, int width, int height,
                            int rows, List<ItemStack> items, int scrollRow, int hoverRing) {
        wellFrame(graphics, x, y, width, height);
        if (items.isEmpty()) return;
        int totalRows = rowCount(items.size());
        int usedRows = Math.min(rows, totalRows - scrollRow);
        int usedCols = Math.min(WELL_COLS, items.size() - scrollRow * WELL_COLS);
        if (usedRows <= 0 || usedCols <= 0) return;
        // 白框贴「真正用到的那几列 / 行」，不是整框宽度：它是 18n × 18m 那块的外圈 1px，
        // 正好压在格子贴图自带的透明边上（规范 01 的自适应框）。
        int blockW = usedCols * PITCH;
        int blockH = usedRows * PITCH;
        graphics.fill(x + 1, y + 1, x + 1 + blockW, y + 1 + blockH, AeUi.HILITE);
        graphics.fill(x + 2, y + 2, x + blockW, y + blockH, AeUi.PANEL);
        for (int rowIndex = 0; rowIndex < usedRows; rowIndex++) {
            int columnsThisRow = Math.min(usedCols,
                    items.size() - (scrollRow + rowIndex) * WELL_COLS);
            for (int column = 0; column < columnsThisRow; column++) {
                int index = (scrollRow + rowIndex) * WELL_COLS + column;
                // 格盒 18×18 贴 x+1 / y+1（白框那一圈压在它的透明边上），槽面在盒内 +1。
                int boxX = x + 1 + column * PITCH;
                int boxY = y + 1 + rowIndex * PITCH;
                boolean hovered = hoverRing != 0 && cursorX >= boxX && cursorX < boxX + PITCH
                        && cursorY >= boxY && cursorY < boxY + PITCH;
                slotFace(graphics, boxX + 1, boxY + 1, AeUi.SUNK);
                ItemStack stack = items.get(index);
                graphics.renderItem(stack, boxX + 1, boxY + 1);
                graphics.renderItemDecorations(font, stack, boxX + 1, boxY + 1);
                if (hovered) outline(graphics, boxX, boxY, PITCH, PITCH, hoverRing);
            }
        }
        scrollbar(graphics, x, y, width, height, rows, scrollRow, totalRows);
    }

    /** 框的外圈：1px 暗线 + 面板色底（空态就只有这一圈）。 */
    private static void wellFrame(GuiGraphics graphics, int x, int y, int width, int height) {
        graphics.fill(x, y, x + width, y + height, AeUi.EDGE);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, AeUi.PANEL);
    }

    /** 框内右侧那条 2px 滚动条（不占格子）。 */
    private static void scrollbar(GuiGraphics graphics, int x, int y, int width, int height,
                                  int rows, int scrollRow, int totalRows) {
        if (totalRows <= rows) return;
        int trackX = x + width + 1;
        int trackHeight = height - 2;
        int thumbHeight = Math.max(8, trackHeight * rows / totalRows);
        int maxScroll = Math.max(1, totalRows - rows);
        int thumbY = y + 1 + (trackHeight - thumbHeight) * scrollRow / maxScroll;
        graphics.fill(trackX, y + 1, trackX + 2, y + height - 1, AeUi.FACE);
        graphics.fill(trackX, thumbY, trackX + 2, thumbY + thumbHeight, AeUi.SHADOW);
    }

    /** 框里某一格的下标（不在框内返回 −1）。 */
    private static int wellCellAt(double mouseX, double mouseY, int x, int y, int width, int height,
                                  int rows, List<ItemStack> items, int scrollRow) {
        if (mouseX < x + 1 || mouseY < y + 1) return -1;
        if (mouseX >= x + width - 1 || mouseY >= y + height - 1) return -1;
        int column = (int) ((mouseX - (x + 1)) / PITCH);
        int row = (int) ((mouseY - (y + 1)) / PITCH);
        if (column < 0 || column >= WELL_COLS || row < 0 || row >= rows) return -1;
        int index = (scrollRow + row) * WELL_COLS + column;
        return index >= 0 && index < items.size() ? index : -1;
    }

    private static int rowCount(int items) {
        return items <= 0 ? 0 : (items + WELL_COLS - 1) / WELL_COLS;
    }

    private int maxFilterScroll() {
        return Math.max(0, rowCount(filterList.size()) - FILTER_ROWS);
    }

    private int maxOutputScroll() {
        return Math.max(0, rowCount(outputList.size()) - OUT_ROWS);
    }

    /* ===================== 槽位与物品栏 ===================== */

    private void renderUpgradeSlots(GuiGraphics graphics, int x, int y) {
        MachineSlots.upgrades(graphics, x + ChunkMinerMenu.UPGRADE_X, y + ChunkMinerMenu.UPGRADE_Y,
                1, ChunkMinerBlockEntity.UPGRADE_SLOTS, true);
        for (int slot=0;slot<ChunkMinerBlockEntity.UPGRADE_SLOTS;slot++)
            MachineSlots.upgradeMark(graphics,menu.getSlot(slot),x,y);
    }

    private void renderInventory(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        // 面板之外那块：AE 槽组剖面（暗框 1 + 面板 1 + 白框 1），背包三行与快捷栏各自围框。
        int blockX = x + INV_BLOCK_X;
        int blockY = y + INV_BLOCK_Y;
        graphics.fill(blockX, blockY, blockX + INV_BLOCK_W, blockY + INV_BLOCK_H, AeUi.EDGE);
        graphics.fill(blockX + 1, blockY + 1, blockX + INV_BLOCK_W - 1,
                blockY + INV_BLOCK_H - 1, AeUi.PANEL);
        MachineSlots.player(graphics,x+ChunkMinerMenu.INVENTORY_X,y+ChunkMinerMenu.INVENTORY_Y,y+ChunkMinerMenu.HOTBAR_Y);
        // 光标停在「能当过滤项的方块」上时，在槽组右上角打出「+标记」（设计稿 §三-①）。
        if (markableStack(mouseX, mouseY) != null) {
            renderMarkTag(graphics, blockX, blockY);
        }
    }

    private void renderMarkTag(GuiGraphics graphics, int blockX, int blockY) {
        Component tag = Component.translatable("gui.recursivecraft.chunk_miner.mark");
        int width = font.width(tag);
        int tagX = blockX + INV_BLOCK_W - 4 - width;
        int tagY = blockY + 4;
        graphics.fill(tagX - 3, tagY - 2, tagX + width + 2, tagY + 10, AeUi.SHADOW);
        graphics.fill(tagX - 3, tagY - 2, tagX + width + 2, tagY - 1, AeUi.HILITE);
        graphics.drawString(font, tag, tagX, tagY, 0xFFFFFFFF, false);
    }

    /** 手上拿着的物品能不能当过滤项（能变成方块）。 */
    private boolean carryingBlock() {
        ItemStack carried = menu.getCarried();
        return !carried.isEmpty() && Block.byItem(carried.getItem()) != Blocks.AIR;
    }

    /**
     * 鼠标手势 → 输出槽取物模式，**照原版槽位**：
     *
     * <pre>
     * 左键            → 整组上光标
     * 右键            → 一半上光标
     * Shift + 左/右键 → 快捷转移（原版不看左右键，两个键等价）
     * </pre>
     *
     * <p>public 是给烟测夹具断言用的（夹具造不出"按住 Shift"的键盘状态，但映射本身可以测）。
     */
    public static ChunkMinerPayloads.TakeMode takeMode(int button, boolean shift) {
        if (shift) return ChunkMinerPayloads.TakeMode.QUICK_MOVE;
        return button == 1 ? ChunkMinerPayloads.TakeMode.PICKUP_HALF
                : ChunkMinerPayloads.TakeMode.PICKUP;
    }

    /**
     * 光标下那个物品栏槽位里能不能当过滤项的方块（只用来打「+标记」提示，不接管点击）。
     *
     * <p>点击本身完全交给原版：左键拿起、右键拿一半、Shift 快速移动 —— 标记走「拿起 → 点过滤框」，
     * 与 JEI 幽灵槽一个思路，但用的是 MC 原生的鼠标逻辑。
     */
    private ItemStack markableStack(double mouseX, double mouseY) {
        if (!menu.getCarried().isEmpty()) return null;
        Slot slot = slotAt(mouseX, mouseY);
        if (slot == null || !(slot.container instanceof Inventory)) return null;
        ItemStack stack = slot.getItem();
        if (stack.isEmpty() || Block.byItem(stack.getItem()) == Blocks.AIR) return null;
        return stack;
    }

    /**
     * 按点击坐标找槽位。
     *
     * <p>不能用 {@code getSlotUnderMouse()} —— 它读的是**上一帧**渲染时记下的悬停槽位，
     * 鼠标瞬移（或夹具直接调 {@code mouseClicked}）时会取到别的那一格，于是「点物品栏加标记」
     * 会错挂到刚划过的那一格上。命中区与 {@code AbstractContainerScreen} 一致：槽位那 16×16 槽面。
     */
    private Slot slotAt(double mouseX, double mouseY) {
        for (Slot slot : menu.slots) {
            if (!slot.isActive()) continue;
            if (mouseX >= leftPos + slot.x && mouseX < leftPos + slot.x + 16
                    && mouseY >= topPos + slot.y && mouseY < topPos + slot.y + 16) {
                return slot;
            }
        }
        return null;
    }

    /** AE 槽组框：暗框 1 + 面板 1 + 白框 1（规范 01 的槽组剖面）。 */
    private static void slotGroup(GuiGraphics graphics, int x, int y, int columns, int rows,
                                  boolean framed) {
        slotGroupPx(graphics, x, y, columns * PITCH, rows * PITCH, framed);
    }

    private static void slotGroupPx(GuiGraphics graphics, int x, int y, int width, int height,
                                    boolean framed) {
        if (framed) {
            graphics.fill(x - 1, y - 1, x + width + 1, y + height + 1, AeUi.SG_EDGE);
            graphics.fill(x, y, x + width, y + height, AeUi.PANEL);
        }
        graphics.fill(x, y, x + width, y + 1, AeUi.HILITE);
        graphics.fill(x, y + height - 1, x + width, y + height, AeUi.HILITE);
        graphics.fill(x, y, x + 1, y + height, AeUi.HILITE);
        graphics.fill(x + width - 1, y, x + width, y + height, AeUi.HILITE);
    }

    /** Shared recessed slot frame around the item's 16 px position. */
    private static void slotFace(GuiGraphics graphics, int x, int y, int face) {
        AeUi.slotFrame(graphics, x - 1, y - 1, AeUi.PANEL);
        if (face != AeUi.SUNK) graphics.fill(x + 2, y + 2, x + 14, y + 14, face);
    }

    private static void outline(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    /* ===================== 过滤名单操作 ===================== */

    /** 把一个方块交给服务端入列（服务端复核权限、距离、是否可作过滤、去重）。 */
    private void addFilter(ItemStack stack) {
        if (stack.isEmpty()) return;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) return;
        PacketDistributor.sendToServer(new ChunkMinerPayloads.AddFilter(
                menu.minerPos().asLong(), id.toString()));
    }

    private void removeFilter(ItemStack stack) {
        if (stack.isEmpty()) return;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (id == null) return;
        PacketDistributor.sendToServer(new ChunkMinerPayloads.RemoveFilter(
                menu.minerPos().asLong(), id.toString()));
    }

    /* ===================== JEI 拖放（GhostIngredient）===================== */

    /** JEI 拖放的目标区：过滤框那一块（屏幕坐标）。界面没初始化时返回 {@code null}。 */
    public net.minecraft.client.renderer.Rect2i filterDropArea() {
        return screenArea(
                panelX() + RIGHT_CONTENT_X, panelY() + FILTER_WELL_Y, WELL_W, FILTER_WELL_H);
    }

    /** 「自动回传」开关的命中区（屏幕坐标）。开关是纯绘制的，点击路由由屏幕自己接管。 */
    public net.minecraft.client.renderer.Rect2i autoFlushArea() {
        return screenArea(
                autoFlushToggleX(), autoFlushToggleY(), autoFlushToggleWidth(), TOGGLE_H);
    }

    /** JEI 往框里松手：方块就入列（服务端复核），别的物品原样忽略。 */
    public void dropFilterIngredient(ItemStack stack) {
        if (stack.isEmpty() || Block.byItem(stack.getItem()) == Blocks.AIR) return;
        addFilter(stack);
    }

    /* ===================== 交互 ===================== */

    @Override
    protected boolean clickContent(double mouseX, double mouseY, int button) {
        if (button == 0) {
            int trackX = panelX() + RIGHT_CONTENT_X + WELL_W + 1;
            if (grabTrack(mouseX, mouseY, trackX, panelY() + FILTER_WELL_Y + 1, FILTER_WELL_H - 2,
                    FILTER_ROWS, rowCount(filterList.size()), filterScroll, n -> filterScroll = Math.min(n, maxFilterScroll()))
                || grabTrack(mouseX, mouseY, trackX, panelY() + OUT_WELL_Y + 1, OUT_WELL_H - 2,
                    OUT_ROWS, rowCount(outputList.size()), outputScroll, n -> outputScroll = Math.min(n, maxOutputScroll()))) return true;
        }
        if (button == 0 || button == 1) {
            int pending = wellCellAt(mouseX, mouseY, panelX() + RIGHT_CONTENT_X, panelY() + OUT_WELL_Y,
                    WELL_W, OUT_WELL_H, OUT_ROWS, outputList, outputScroll);
            if (pending >= 0) {
                PacketDistributor.sendToServer(new ChunkMinerPayloads.TakeOutput(
                        menu.minerPos().asLong(), pending, takeMode(button, hasShiftDown())));
                return true;
            }
        }
        if (button == 0) {
            // ② 过滤框：左键点框里的方块 = 取消标记。
            //    手上拿着方块时改成「加入」：这就是 MC 原生的鼠标逻辑 —— 点物品栏把物品拿起来，
            //    再点过滤框放进去；标记是虚拟的，所以服务端会把手上那件**还回背包**（不消耗）。
            int wellX = panelX() + RIGHT_CONTENT_X;
            int cell = wellCellAt(mouseX, mouseY, wellX, panelY() + FILTER_WELL_Y,
                    WELL_W, FILTER_WELL_H, FILTER_ROWS, filterList, filterScroll);
            if (cell >= 0) {
                if (carryingBlock()) {
                    addFilter(menu.getCarried());
                } else {
                    removeFilter(filterList.get(cell));
                }
                return true;
            }
            // 拿着东西点「过滤框的空白处」也算投递（框里还没这一项时没有格子可点）。
            if (carryingBlock() && insideWell(mouseX, mouseY, wellX, panelY() + FILTER_WELL_Y,
                    WELL_W, FILTER_WELL_H)) {
                addFilter(menu.getCarried());
                return true;
            }
            // ③ 自动回传开关（纯绘制的开关，命中测试在这里做）。
            if (autoFlushToggleHit(mouseX, mouseY)) {
                // 纯绘制的开关不会自己响：原版按钮（以及蜜蜂机器那边的 toggleSend）点一下都有咔哒声
                UpgradeClickSound.play();
                sendButton(115);
                return true;
            }
            // ⑤ 区块范围：依次点两个角。
            if (clickGrid(mouseX, mouseY)) return true;
        }
        return super.clickContent(mouseX, mouseY, button);
    }

    private boolean clickGrid(double mouseX, double mouseY) {
        int gridX = panelX() + LEFT_X;
        int gridY = panelY() + GRID_Y;
        int span = ChunkMinerMenu.rangeSpan();
        int size = span * PITCH;
        if (mouseX < gridX || mouseX >= gridX + size
                || mouseY < gridY || mouseY >= gridY + size) {
            return false;
        }
        int radius = ChunkMinerMenu.maxRangeRadius();
        int chunkX = (int) ((mouseX - gridX) / PITCH) - radius;
        int chunkZ = (int) ((mouseY - gridY) / PITCH) - radius;
        if (firstCornerX == Integer.MIN_VALUE) {
            firstCornerX = chunkX;
            firstCornerZ = chunkZ;
        } else {
            sendButton(ChunkMinerMenu.packRange(
                    Math.min(firstCornerX, chunkX), Math.max(firstCornerX, chunkX),
                    Math.min(firstCornerZ, chunkZ), Math.max(firstCornerZ, chunkZ)));
            firstCornerX = Integer.MIN_VALUE;
            firstCornerZ = Integer.MIN_VALUE;
        }
        return true;
    }

    @Override
    protected boolean scrollContent(double mouseX, double mouseY, double scrollX, double scrollY) {
        int delta = -(int) Math.signum(scrollY);
        if (delta != 0) {
            int wellX = panelX() + RIGHT_CONTENT_X;
            if (insideWell(mouseX, mouseY, wellX, panelY() + FILTER_WELL_Y,
                    WELL_W, FILTER_WELL_H)) {
                filterScroll = Mth.clamp(filterScroll + delta, 0, maxFilterScroll());
                return true;
            }
            if (insideWell(mouseX, mouseY, wellX, panelY() + OUT_WELL_Y, WELL_W, OUT_WELL_H)) {
                outputScroll = Mth.clamp(outputScroll + delta, 0, maxOutputScroll());
                return true;
            }
        }
        return super.scrollContent(mouseX, mouseY, scrollX, scrollY);
    }

    private static boolean insideWell(double mouseX, double mouseY, int x, int y,
                                      int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        // 标题与背包标题都在 renderBg 里按设计稿位置画，不复用原版的标签层。
    }

    /* ===================== 组件 ===================== */

    /**
     * AE2 原生三段式按钮：文字对着**灰面**居中（盒子上边只有 框 + 亮线 2px，下边是
     * 亮线 + 暗台阶 + 框 5px，盒中心比面中心低 1.5px → 往上抬 2px，规范 07 的灰面中心真值）。
     */
    private final class AeTextButton extends Button {
        private final java.util.function.Supplier<Component> label;

        private AeTextButton(int x, int y, int width, int height,
                             java.util.function.Supplier<Component> label, OnPress onPress) {
            super(x, y, width, height, label.get(), onPress, DEFAULT_NARRATION);
            this.label = label;
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            // 只看悬停，不看焦点：点过一次之后组件会一直持有键盘焦点，高亮态会常驻不褪。
            boolean hover = active && isHovered();
            AeUi.button(graphics, getX(), getY(), width, height, hover);
            String drawn = font.plainSubstrByWidth(label.get().getString(), Math.max(1, width - 6));
            graphics.drawString(font, drawn,
                    getX() + (width - font.width(drawn)) / 2,
                    getY() + (height - 8) / 2 - 2, AeUi.buttonText(hover, active), true);
        }
    }

    /** 左书签那两颗图标按钮：图标取自 AE2 图集，含义交给 tooltip。 */
    private final class AeIconTabButton extends Button {
        private final int iconU;
        private final int iconV;

        private AeIconTabButton(int x, int y, Component name, int iconU, int iconV, OnPress onPress) {
            super(x, y, 24, 24, name, onPress, DEFAULT_NARRATION);
            this.iconU = iconU;
            this.iconV = iconV;
            setTooltip(Tooltip.create(name));
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            AeUi.button(graphics, getX(), getY(), width, height, active && isHovered());
            AeUi.icon(graphics, getX() + 4, getY() + 2, iconU, iconV);
        }
    }

}
