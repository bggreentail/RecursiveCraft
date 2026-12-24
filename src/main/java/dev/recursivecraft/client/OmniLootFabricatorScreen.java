package dev.recursivecraft.client;

import dev.recursivecraft.content.OmniLootFabricatorBlockEntity;
import dev.recursivecraft.content.OmniLootFabricatorMenu;
import dev.recursivecraft.network.OmniLootFabricatorPayloads;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 多合一战利品制造器（I1）控制台。
 *
 * <p>左侧是「可生产战利品」列表：由 AE 网络里现有的怪物预测推导出的「生物 × 战利品」行
 * （列表本身就是筛选口径 —— 左上角的网络指示灯亮了才可能有行），点击勾选加入生产队列
 * （可多选）；右侧是生产队列与每项的单轮进度（**右键删除单项**）；左下角是**自适应产出网格**
 * （有多少产物铺多少格，左键取物、滚轮滚动），右侧是 2 个升级槽，右下角是接地的 FE / AE
 * 双竖向量槽。通道细节不再暴露给玩家 —— 机器自己在 4 条通道上并行推进队列。
 */
public final class OmniLootFabricatorScreen
        extends FittedMachineScreen<OmniLootFabricatorMenu> {
    private static final int WIDTH = 340;
    private static final int HEIGHT = 324;
    private static final int TEXT = AeUi.TEXT;
    private static final int MUTED = AeUi.MUTED;
    private static final int BORDER = AeUi.BORDER;
    private static final int LIGHT = AeUi.HILITE;
    private static final int AMBER = AeUi.ACCENT;
    private static final int DARK_AMBER = AeUi.HOVER_TEXT;
    private static final int CYAN = 0xFF26C5DB;
    private static final int GREEN = 0xFF35B875;
    private static final int RED = 0xFFD84F58;
    private static final int SLATE = 0xFF9AA0B4;

    private static final int LIST_X = 17;
    private static final int LIST_Y = 76;
    private static final int LIST_W = 162;
    private static final int LIST_ROWS = 5;
    private static final int ROW_STEP = 19;
    private static final int QUEUE_X = 200;
    private static final int QUEUE_Y = 62;
    private static final int QUEUE_ROWS = 4;
    private static final int QUEUE_STEP = 17;
    /** 左下角产出「自适应网格」的左上角与可视行数（与自迭代模拟室同款：先铺满 5 行再滚轮）。 */
    private static final int OUT_X = 18;
    private static final int OUT_Y = 200;
    private static final int OUT_ROWS = 5;
    /** 右下角 FE / AE 竖向量槽（对齐自迭代模拟室，底部接地到面板边框）。 */
    private static final int GAUGE_Y = 218;
    private static final int GAUGE_W = 20;
    private static final int GAUGE_H = 100;
    private static final int FE_GAUGE_X = 289;
    private static final int AE_GAUGE_X = 311;
    /** 右上角「基本开关」按钮（宽高与下面那排按钮同款）。 */
    private static final int POWER_X = WIDTH - 34;
    private static final int POWER_Y = 11;

    private List<OmniLootFabricatorPayloads.RowView> rows = List.of();
    private List<OmniLootFabricatorPayloads.QueueView> queue = List.of();
    private List<ItemStack> outputs = List.of();
    private int lastRevision = -1;
    private int scroll;
    private int queueScroll;
    private int outputScroll;
    private Button runButton;
    private Button outputButton;
    private EditBox searchBox;

    public OmniLootFabricatorScreen(
            OmniLootFabricatorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = WIDTH;
        imageHeight = HEIGHT;
        titleLabelX = 35;
        titleLabelY = 12;
    }

    @Override
    protected void init() {
        super.init();
        var hint=Component.translatable("gui.recursivecraft.omni_fab.search_hint");
        searchBox = new EditBox(font, leftPos + LIST_X, topPos + LIST_Y - 21, LIST_W, 16,
                Component.translatable("gui.recursivecraft.omni_fab.search")){
            @Override public void renderWidget(GuiGraphics graphics,int mouseX,int mouseY,float partial){
                String value=getValue();boolean empty=value.isEmpty();
                String shown=empty?hint.getString():value;
                while(font.width(shown)>width-8&&shown.length()>1)shown=shown.substring(1);
                int textY=getY()+(height-8)/2;
                graphics.drawString(font,shown,getX()+4,textY,
                        AeUi.HILITE,false);
                if(isFocused()&&!empty&&(net.minecraft.Util.getMillis()/300L)%2L==0L){
                    int caret=getX()+4+font.width(shown);
                    graphics.fill(caret,textY-1,caret+1,textY+9,AeUi.HILITE);
                }
            }
        };
        searchBox.setHint(hint);
        searchBox.setBordered(false);
        searchBox.setResponder(ignored -> scroll = 0);
        addRenderableWidget(searchBox);
        runButton = addRenderableWidget(AeNativeButton.create(
                leftPos + 196, topPos + 134, 130, 17, runLabel(), button -> cycleRunMode()));
        outputButton = addRenderableWidget(AeNativeButton.create(
                leftPos + 196, topPos + 154, 130, 17, outputLabel(), button -> cycleOutputMode()));
        requestState();
    }

    public void updateState(OmniLootFabricatorPayloads.State state) {
        if (state.position() != menu.blockPos().asLong()) return;
        rows = state.rows();
        queue = state.queue();
        outputs = state.outputs();
        scroll = Mth.clamp(scroll, 0, Math.max(0, filteredRows().size() - LIST_ROWS));
        queueScroll = Mth.clamp(queueScroll, 0, Math.max(0, queue.size() - QUEUE_ROWS));
        outputScroll = Mth.clamp(outputScroll, 0,
                AdaptiveOutputGrid.maxScroll(outputs.size(), OUT_ROWS));
    }

    private void requestState() {
        PacketDistributor.sendToServer(
                new OmniLootFabricatorPayloads.Request(menu.blockPos().asLong()),
                new CustomPacketPayload[0]);
    }

    private void cycleRunMode() {
        int next = (menu.data(1) + 1) % OmniLootFabricatorBlockEntity.RunMode.values().length;
        PacketDistributor.sendToServer(new OmniLootFabricatorPayloads.Action(
                        menu.blockPos().asLong(),
                        OmniLootFabricatorPayloads.Action.KIND_RUN_MODE, next),
                new CustomPacketPayload[0]);
    }

    private void cycleOutputMode() {
        int next = (menu.data(2) + 1) % OmniLootFabricatorBlockEntity.OutputMode.values().length;
        PacketDistributor.sendToServer(new OmniLootFabricatorPayloads.Action(
                        menu.blockPos().asLong(),
                        OmniLootFabricatorPayloads.Action.KIND_OUTPUT_MODE, next),
                new CustomPacketPayload[0]);
    }

    /** 右上角基本开关：关掉后整台机器停机（不取料、不耗能、不推进）。 */
    private void togglePower() {
        PacketDistributor.sendToServer(new OmniLootFabricatorPayloads.Action(
                        menu.blockPos().asLong(),
                        OmniLootFabricatorPayloads.Action.KIND_ENABLED,
                        menu.data(20) != 0 ? 0 : 1),
                new CustomPacketPayload[0]);
    }

    private Component powerLabel() {
        return Component.translatable(menu.data(20) != 0
                ? "gui.recursivecraft.omni_fab.power_on"
                : "gui.recursivecraft.omni_fab.power_off");
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (runButton != null) runButton.setMessage(runLabel());
        if (outputButton != null) outputButton.setMessage(outputLabel());
        int revision = menu.data(17);
        if (revision != lastRevision) {
            lastRevision = revision;
            requestState();
        }
    }

    private Component runLabel() {
        OmniLootFabricatorBlockEntity.RunMode[] values =
                OmniLootFabricatorBlockEntity.RunMode.values();
        int index = Mth.clamp(menu.data(1), 0, values.length - 1);
        return Component.translatable("gui.recursivecraft.omni_fab.run_"
                + values[index].name().toLowerCase(Locale.ROOT));
    }

    private Component outputLabel() {
        OmniLootFabricatorBlockEntity.OutputMode[] values =
                OmniLootFabricatorBlockEntity.OutputMode.values();
        int index = Mth.clamp(menu.data(2), 0, values.length - 1);
        return Component.translatable("gui.recursivecraft.omni_fab.output_"
                + values[index].name().toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (searchBox != null && searchBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                searchBox.setFocused(false);
                setFocused(null);
                return true;
            }
            searchBox.keyPressed(keyCode, scanCode, modifiers);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (searchBox != null && searchBox.isFocused()) {
            searchBox.charTyped(codePoint, modifiers);
            return true;
        }
        return super.charTyped(codePoint, modifiers);
    }

    @Override
    protected void renderContent(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderContent(graphics, mouseX, mouseY, partialTick);
        GuiLayering.beginTooltip(graphics);
        renderTooltip(graphics, mouseX, mouseY);
        renderRowTooltip(graphics, mouseX, mouseY);
        renderOutputTooltip(graphics, mouseX, mouseY);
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
        AeUi.panel(graphics, x, y, WIDTH, HEIGHT);
        graphics.fill(x + 10, y + 34, x + WIDTH - 10, y + 36, LIGHT);
        card(graphics, x + 10, y + 43, 176, 128);
        card(graphics, x + 192, y + 43, 138, 128);
        renderHeaderIcon(graphics, x + 10, y + 9);
        renderPower(graphics,x,y,mouseX,mouseY);
        renderSearchProfile(graphics,x,y);
        renderLibrary(graphics, x, y);
        renderQueue(graphics, x, y);
        renderOutputs(graphics, x, y, mouseX, mouseY);
        renderUpgrades(graphics, x, y);
        renderGauges(graphics, x, y);
        renderInventory(graphics, x, y);
    }

    private void renderSearchProfile(GuiGraphics graphics,int x,int y){
        int top=y+LIST_Y-21;
        graphics.fill(x+LIST_X,top,x+LIST_X+LIST_W,top+16,AeUi.HILITE);
        graphics.fill(x+LIST_X+1,top+1,x+LIST_X+LIST_W-1,top+15,AeUi.SHADOW);
        graphics.fill(x+LIST_X+3,top+3,x+LIST_X+LIST_W-3,top+13,
                searchBox!=null&&searchBox.isFocused()?AeUi.FOCUS:AeUi.FACE);
    }

    private void renderPower(GuiGraphics graphics,int x,int y,int mouseX,int mouseY){
        var label=powerLabel();
        graphics.drawString(font,label,x+POWER_X-8-font.width(label),y+POWER_Y+2,TEXT,false);
        AeUi.toggle(graphics,x+POWER_X,y+POWER_Y,menu.data(20)!=0,
                mouseX>=x+POWER_X&&mouseX<x+POWER_X+22&&mouseY>=y+POWER_Y&&mouseY<y+POWER_Y+12);
    }

    private void renderLibrary(GuiGraphics graphics, int x, int y) {
        graphics.drawString(font, Component.translatable(
                        "gui.recursivecraft.omni_fab.library", rows.size()),
                x + 18, y + 46, TEXT, false);
        divider(graphics, x + 18, y + 72, 160);
        List<OmniLootFabricatorPayloads.RowView> visible = filteredRows();
        if (visible.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable(
                            rows.isEmpty() ? "gui.recursivecraft.omni_fab.empty"
                                    : "gui.recursivecraft.omni_fab.no_result"),
                    x + 98, y + 118, MUTED);
            return;
        }
        int end = Math.min(visible.size(), scroll + LIST_ROWS);
        for (int index = scroll; index < end; index++) {
            OmniLootFabricatorPayloads.RowView row = visible.get(index);
            int rowY = y + LIST_Y + (index - scroll) * ROW_STEP;
            graphics.fill(x + LIST_X, rowY, x + LIST_X + LIST_W, rowY + 18,
                    row.selected() ? AeUi.ACCENT
                            : (index - scroll) % 2 == 0 ? AeUi.CARD : AeUi.PANEL);
            graphics.fill(x + LIST_X, rowY, x + LIST_X + 3, rowY + 18,
                    row.selected() ? AMBER : BORDER);
            int checkboxX = x + LIST_X + 3;
            int checkboxY = rowY + 4;
            graphics.fill(checkboxX, checkboxY, checkboxX + 10, checkboxY + 10, BORDER);
            graphics.fill(checkboxX + 1, checkboxY + 1, checkboxX + 9, checkboxY + 9,
                    row.selected() ? AMBER : AeUi.SUNK);
            graphics.renderItem(row.icon(), x + LIST_X + 17, rowY + 1);
            String available = Component.translatable("gui.recursivecraft.omni_fab.available",
                    compact(row.available())).getString();
            int textX = x + LIST_X + 37;
            int textRight = x + LIST_X + LIST_W - 3;
            // Reserve a measured quantity column and a visible six-pixel gap.
            available = clipped(available, textRight - textX - 6);
            int quantityX = textRight - font.width(available);
            graphics.drawString(font, clipped(row.drop().getHoverName().getString(), Math.max(0, quantityX - textX - 6)),
                    textX, rowY + 2, row.selected() ? 0xFF6D4100 : TEXT, false);
            graphics.drawString(font, clipped(row.modelName(), textRight - textX),
                    textX, rowY + 10, row.selected() ? DARK_AMBER : MUTED, false);
            graphics.drawString(font, available, quantityX, rowY + 2,
                    row.available() > 0 ? CYAN : RED, false);
        }
    }

    /**
     * 队列：勾选项按顺序排列，正在被通道加工的项在名字下方画一条单轮进度条。
     *
     * <p>通道号不再显示（通道细节不对玩家暴露），方块标记只区分「在跑 / 排队」。
     */
    private void renderQueue(GuiGraphics graphics, int x, int y) {
        graphics.drawString(font, Component.translatable(
                        "gui.recursivecraft.omni_fab.queue", queue.size()),
                x + QUEUE_X, y + 46, TEXT, false);
        divider(graphics, x + QUEUE_X, y + 57, 126);
        if (queue.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable(
                    "gui.recursivecraft.omni_fab.queue_empty"), x + 259, y + 92, MUTED);
        }
        int end = Math.min(queue.size(), queueScroll + QUEUE_ROWS);
        boolean batch = batchMode();
        for (int index = queueScroll; index < end; index++) {
            OmniLootFabricatorPayloads.QueueView entry = queue.get(index);
            int rowY = y + QUEUE_Y + (index - queueScroll) * QUEUE_STEP;
            int lane = entry.lane();
            int chipX = x + QUEUE_X;
            boolean active = lane >= 0 || batch;
            graphics.fill(chipX, rowY + 2, chipX + 10, rowY + 14, active ? AMBER : SLATE);
            graphics.renderItem(entry.drop(), x + QUEUE_X + 14, rowY);
            graphics.drawString(font, clipped(entry.drop().getHoverName().getString(), 92),
                    x + QUEUE_X + 34, rowY + 4, active ? TEXT : MUTED, false);
            // 「全部产出」没有通道概念：整条队列共用同一根整批进度条（挂在 0 号通道数据上）。
            int barLane = batch ? (lane >= 0 ? lane : 0) : lane;
            if (barLane >= 0 && barLane < OmniLootFabricatorBlockEntity.LANES) {
                float progress = Mth.clamp(menu.data(9 + barLane) / 1000F, 0F, 1F);
                int barX = chipX + 14;
                int barY = rowY + 15;
                int barW = 112;
                graphics.fill(barX, barY, barX + barW, barY + 2, 0xFFB9BDC9);
                graphics.fill(barX, barY, barX + Math.round(barW * progress), barY + 2, AMBER);
            }
        }
    }

    /** 当前是不是「全部产出」整批档（服务端把整批进度挂在 0 号通道数据上）。 */
    private boolean batchMode() {
        return menu.data(1) == OmniLootFabricatorBlockEntity.RunMode.ALL_OUTPUT.ordinal();
    }

    /** 左下角：产出「自适应网格」（有多少产物铺多少格，视 2 行，超出滚轮滚动；左键取物）。 */
    private void renderOutputs(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        graphics.drawString(font, Component.translatable(
                        "gui.recursivecraft.omni_fab.cache", outputs.size()),
                x + OUT_X, y + 188, MUTED, false);
            AdaptiveOutputGrid.render(graphics, font, x + OUT_X, y + OUT_Y, OUT_ROWS,
                    outputs, outputScroll, mouseX, mouseY);
    }

    /** 升级槽（2 格）。 */
    private void renderUpgrades(GuiGraphics graphics, int x, int y) {
        graphics.drawString(font, Component.translatable("gui.recursivecraft.omni_fab.upgrades"),
                x + OmniLootFabricatorMenu.upgradeX(), y + 188, MUTED, false);
        MachineSlots.upgrades(graphics, x + OmniLootFabricatorMenu.upgradeX(), y + OmniLootFabricatorMenu.upgradeY(),
                OmniLootFabricatorBlockEntity.UPGRADE_SLOTS, 1, false);
        for (int index = 0; index < OmniLootFabricatorBlockEntity.UPGRADE_SLOTS; index++) {
            var upgrade = menu.getSlot(index);
            MachineSlots.upgradeMark(graphics, upgrade, x, y);
        }
    }

    /**
     * 右下角 FE / AE 双竖向量槽（与自迭代模拟室同款外观，底部接地到面板边框）。
     *
     * <p>FE 槽 = 机器内部缓冲的存量比例；AE 槽 = **本刻需求里由 AE 承担的比例**。
     */
    private void renderGauges(GuiGraphics graphics, int x, int y) {
        graphics.drawCenteredString(font, Component.literal("FE"),
                x + FE_GAUGE_X + GAUGE_W / 2, y + 206, TEXT);
        graphics.drawCenteredString(font, Component.literal("AE"),
                x + AE_GAUGE_X + GAUGE_W / 2, y + 206, TEXT);
        AeMeterStyle.gauge(graphics, x + FE_GAUGE_X, y + GAUGE_Y, GAUGE_W, GAUGE_H,
                menu.data(3) / 1000F, AeMeterStyle.ENERGY_FE);
        int demand = menu.data(6);
        float aeShare = demand <= 0 ? 0F : Mth.clamp(menu.data(19) / (float) demand, 0F, 1F);
        AeMeterStyle.gauge(graphics, x + AE_GAUGE_X, y + GAUGE_Y, GAUGE_W, GAUGE_H,
                aeShare, AeMeterStyle.ENERGY_AE);
    }

    private void renderInventory(GuiGraphics graphics, int x, int y) {
        graphics.drawString(font, Component.translatable("container.inventory"),
                x + OmniLootFabricatorMenu.playerX(), y + 233, TEXT, false);
        MachineSlots.player(graphics,x+OmniLootFabricatorMenu.playerX(),
                y+OmniLootFabricatorMenu.playerY(),y+OmniLootFabricatorMenu.hotbarY());
    }

    private void renderHeaderIcon(GuiGraphics graphics, int x, int y) {
        slot(graphics, x, y);
        graphics.renderItem(new ItemStack(menu.fabricator().getBlockState().getBlock()),
                x + 1, y + 1);
    }

    private void renderRowTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (mouseX < leftPos + LIST_X || mouseX >= leftPos + LIST_X + LIST_W
                || mouseY < topPos + LIST_Y || mouseY >= topPos + LIST_Y + LIST_ROWS * ROW_STEP) {
            return;
        }
        int slotIndex = ((int) mouseY - (topPos + LIST_Y)) / ROW_STEP;
        List<OmniLootFabricatorPayloads.RowView> visible = filteredRows();
        int index = scroll + slotIndex;
        if (index < 0 || index >= visible.size()) return;
        OmniLootFabricatorPayloads.RowView row = visible.get(index);
        if (row.icon().isEmpty()) return;
        GuiLayering.tooltip(graphics, font, row.icon(), mouseX, mouseY);
    }

    private void renderOutputTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        int index = AdaptiveOutputGrid.hitTest(leftPos + OUT_X, topPos + OUT_Y, OUT_ROWS,
                outputs, outputScroll, mouseX, mouseY);
        if (index >= 0) {
            GuiLayering.tooltip(graphics, font, outputs.get(index), mouseX, mouseY);
        }
    }

    @Override
    protected boolean clickContent(double mouseX, double mouseY, int button) {
        if (button == 0 && grabTrack(mouseX, mouseY, leftPos + OUT_X + AdaptiveOutputGrid.WIDTH - 3,
                topPos + OUT_Y + 1, AdaptiveOutputGrid.height(OUT_ROWS) - 2, OUT_ROWS,
                AdaptiveOutputGrid.rows(outputs.size()), outputScroll,
                n -> outputScroll = Math.min(n, AdaptiveOutputGrid.maxScroll(outputs.size(), OUT_ROWS)))) return true;
        if(button==0&&mouseX>=leftPos+POWER_X&&mouseX<leftPos+POWER_X+22
                &&mouseY>=topPos+POWER_Y&&mouseY<topPos+POWER_Y+12){
            UpgradeClickSound.play();togglePower();return true;
        }
        if (button == 0 && mouseX >= leftPos + LIST_X
                && mouseX < leftPos + LIST_X + LIST_W
                && mouseY >= topPos + LIST_Y
                && mouseY < topPos + LIST_Y + LIST_ROWS * ROW_STEP) {
            int slotIndex = ((int) mouseY - (topPos + LIST_Y)) / ROW_STEP;
            List<OmniLootFabricatorPayloads.RowView> visible = filteredRows();
            int index = scroll + slotIndex;
            if (index >= 0 && index < visible.size()) {
                OmniLootFabricatorPayloads.RowView row = visible.get(index);
                PacketDistributor.sendToServer(new OmniLootFabricatorPayloads.Toggle(
                                menu.blockPos().asLong(), row.modelId(), row.dropIndex()),
                        new CustomPacketPayload[0]);
                return true;
            }
        }
        // Output-only virtual slots: left/right pick up, explicit Shift quick-moves.
        int takeMode = dev.recursivecraft.runtime.MachineOutputTransfer.mode(button, hasShiftDown());
        if (takeMode >= 0) {
            int index = AdaptiveOutputGrid.hitTest(leftPos + OUT_X, topPos + OUT_Y, OUT_ROWS,
                    outputs, outputScroll, mouseX, mouseY);
            if (index >= 0) {
                PacketDistributor.sendToServer(new dev.recursivecraft.network.MachineOutputTakePayload(
                        menu.blockPos().asLong(), menu.containerId, index, takeMode, outputs.get(index).copy()));
                return true;
            }
        }
        // 右键点队列项 → 删除该项。
        if (button == 1) {
            int index = queueIndexAt(mouseX, mouseY);
            if (index >= 0) {
                PacketDistributor.sendToServer(new OmniLootFabricatorPayloads.Action(
                                menu.blockPos().asLong(),
                                OmniLootFabricatorPayloads.Action.KIND_REMOVE_JOB, index),
                        new CustomPacketPayload[0]);
                return true;
            }
        }
        return super.clickContent(mouseX, mouseY, button);
    }

    /** 命中队列里的第几项（相对 queue 列表），没命中返回 -1。 */
    private int queueIndexAt(double mouseX, double mouseY) {
        if (mouseX < leftPos + QUEUE_X || mouseX >= leftPos + QUEUE_X + 126
                || mouseY < topPos + QUEUE_Y
                || mouseY >= topPos + QUEUE_Y + QUEUE_ROWS * QUEUE_STEP) {
            return -1;
        }
        int row = ((int) mouseY - (topPos + QUEUE_Y)) / QUEUE_STEP;
        int index = queueScroll + row;
        return index >= 0 && index < queue.size() ? index : -1;
    }

    @Override
    protected boolean scrollContent(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (mouseX >= leftPos + 10 && mouseX < leftPos + 186
                && mouseY >= topPos + 43 && mouseY < topPos + 171) {
            scroll = Mth.clamp(scroll - (int) Math.signum(deltaY),
                    0, Math.max(0, filteredRows().size() - LIST_ROWS));
            return true;
        }
        if (mouseX >= leftPos + 192 && mouseX < leftPos + 330
                && mouseY >= topPos + 43 && mouseY < topPos + 171) {
            queueScroll = Mth.clamp(queueScroll - (int) Math.signum(deltaY),
                    0, Math.max(0, queue.size() - QUEUE_ROWS));
            return true;
        }
        if (AdaptiveOutputGrid.inside(mouseX, mouseY, leftPos + OUT_X, topPos + OUT_Y, OUT_ROWS)) {
            outputScroll = Mth.clamp(outputScroll - (int) Math.signum(deltaY), 0,
                    AdaptiveOutputGrid.maxScroll(outputs.size(), OUT_ROWS));
            return true;
        }
        return super.scrollContent(mouseX, mouseY, deltaX, deltaY);
    }

    private List<OmniLootFabricatorPayloads.RowView> filteredRows() {
        String query = searchBox == null ? "" : searchBox.getValue();
        if (query.isBlank()) return rows;
        return rows.stream().filter(row -> PinyinSearch.matches(
                row.drop().getHoverName().getString(),
                row.modelName() + " " + row.modelId(), query)).toList();
    }

    private Component statusText() {
        OmniLootFabricatorBlockEntity.FabricatorStatus[] values =
                OmniLootFabricatorBlockEntity.FabricatorStatus.values();
        int index = Mth.clamp(menu.data(0), 0, values.length - 1);
        return Component.translatable("status.recursivecraft.omni_fab."
                + values[index].name().toLowerCase(Locale.ROOT));
    }

    private int statusColor() {
        OmniLootFabricatorBlockEntity.FabricatorStatus[] values =
                OmniLootFabricatorBlockEntity.FabricatorStatus.values();
        int index = Mth.clamp(menu.data(0), 0, values.length - 1);
        return switch (values[index]) {
            case RUNNING -> GREEN;
            case IDLE, EMPTY_QUEUE -> MUTED;
            default -> RED;
        };
    }

    private String clipped(String value, int width) {
        return font.plainSubstrByWidth(value, width);
    }

    private static String compact(long value) {
        if (value >= 1_000_000) return String.format(Locale.ROOT, "%.1fM", value / 1_000_000F);
        if (value >= 1_000) return String.format(Locale.ROOT, "%.1fK", value / 1_000F);
        return Long.toString(value);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, TEXT, false);
        graphics.drawString(font, statusText(), 124, titleLabelY + 9, statusColor(), false);
        // 左上角联网指示灯：列表就是按这个网络里的怪物预测筛出来的。
        boolean online = menu.data(18) > 0;
        graphics.drawString(font, Component.translatable(online
                        ? "gui.recursivecraft.omni_fab.network_linked"
                        : "gui.recursivecraft.omni_fab.network_offline"),
                titleLabelX, titleLabelY + 9, online ? GREEN : RED, false);
    }

    private static void panel(GuiGraphics g, int x, int y, int w, int h) {
        AeUi.panel(g,x,y,w,h);
    }

    private static void card(GuiGraphics g, int x, int y, int w, int h) {
        AeUi.card(g,x,y,w,h);
    }

    private static void divider(GuiGraphics g, int x, int y, int w) {
        g.fill(x, y, x + w, y + 1, AeUi.DIM);
        g.fill(x, y + 1, x + w, y + 2, LIGHT);
    }

    private static void slot(GuiGraphics g, int x, int y) {
        AeUi.slotFrame(g,x,y,AeUi.PANEL);
    }
}
