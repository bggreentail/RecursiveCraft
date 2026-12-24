package dev.recursivecraft.client;

import dev.recursivecraft.content.SelfIteratingSimChamberBlockEntity;
import dev.recursivecraft.content.SelfIteratingSimChamberMenu;
import dev.recursivecraft.network.SimChamberPayloads;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 自迭代模拟室（H1）控制台。
 *
 * <p>左侧 4×4 模型阵列（每格带状态色条与单轮进度），右侧是选中模型的详情：等级、数据进度、
 * 准确率、成本与三样预览物（矩阵 / 基础掉落 / 怪物预测）。**中键模型槽**切换选中（左键保留
 * 原版拿放物品），左下角是**自适应产出网格**（左键取物、滚轮滚动），矩阵槽在「自动补充矩阵」
 * 按钮右侧，底部右侧是接地的 FE / AE 竖向量槽。
 *
 * <p>所有文本走本模组自己的语言键；等级名不下发（那是 HNN 的本地化文本），这里只显示
 * 「等级 i/n」与准确率。
 */
public final class SelfIteratingSimChamberScreen
        extends FittedMachineScreen<SelfIteratingSimChamberMenu> {
    private static final int WIDTH = 340;
    private static final int HEIGHT = 324;
    private static final int TEXT = AeUi.TEXT;
    private static final int MUTED = AeUi.MUTED;
    private static final int BORDER = AeUi.BORDER;
    private static final int LIGHT = AeUi.HILITE;
    private static final int AMBER = AeUi.ACCENT;
    private static final int CYAN = 0xFF26C5DB;
    private static final int GREEN = 0xFF35B875;
    private static final int RED = 0xFFD84F58;
    /** 两张主卡片的顶 / 高（左：模型阵列，右：模型详情）。 */
    private static final int CARD_Y = 43;
    private static final int CARD_H = 147;
    /** 预览图标（矩阵 / 基础 / 预测）的横向步距与纵坐标。 */
    private static final int PREVIEW_STEP = 44;
    private static final int PREVIEW_Y = 116;
    /** 底部 FE / AE 竖向量槽的位置与尺寸（对齐 ME 自动种植站那套外观，底部接地到面板边框）。 */
    private static final int GAUGE_Y = 218;
    private static final int GAUGE_W = 20;
    private static final int GAUGE_H = 100;
    private static final int FE_GAUGE_X = 289;
    private static final int AE_GAUGE_X = 311;
    /** 左下角产出「自适应网格」的左上角与可视行数（先铺满 5 行再滚轮）。 */
    private static final int OUT_X = 18;
    private static final int OUT_Y = 200;
    private static final int OUT_ROWS = 5;
    /** 右上角「基本开关」按钮。 */
    private static final int POWER_X = WIDTH - 34;
    private static final int POWER_Y = 11;

    private List<SimChamberPayloads.SlotView> views = List.of();
    private List<ItemStack> outputs = List.of();
    private int outputScroll;
    private int lastRevision = -1;
    private Button runButton;
    private Button outputButton;
    private Button autoRefillButton;

    public SelfIteratingSimChamberScreen(
            SelfIteratingSimChamberMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = WIDTH;
        imageHeight = HEIGHT;
        titleLabelX = 35;
        titleLabelY = 12;
    }

    @Override
    protected void init() {
        super.init();
        // 「自动补充矩阵」按钮收窄到与下面那排按钮同宽（94），矩阵槽紧跟在它右侧（x=228）。
        autoRefillButton = addRenderableWidget(AeNativeButton.create(
                leftPos + 130, topPos + 148, 94, 18, autoRefillLabel(), button -> toggleAutoRefill()));
        runButton = addRenderableWidget(AeNativeButton.create(
                leftPos + 130, topPos + 168, 94, 18, runLabel(), button -> cycleRunMode()));
        outputButton = addRenderableWidget(AeNativeButton.create(
                leftPos + 228, topPos + 168, 102, 18, outputLabel(), button -> cycleOutputMode()));
        autoRefillButton.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                Component.translatable("gui.recursivecraft.sim_chamber.refill_hint")));
        requestState();
    }

    public void updateState(SimChamberPayloads.State state) {
        if (state.position() != menu.blockPos().asLong()) return;
        views = state.slots();
        outputs = state.outputs();
        outputScroll = Mth.clamp(outputScroll, 0,
                AdaptiveOutputGrid.maxScroll(outputs.size(), OUT_ROWS));
    }

    private void requestState() {
        PacketDistributor.sendToServer(
                new SimChamberPayloads.Request(menu.blockPos().asLong()),
                new CustomPacketPayload[0]);
    }

    private void cycleRunMode() {
        int next = (menu.data(1) + 1) % SelfIteratingSimChamberBlockEntity.RunMode.values().length;
        PacketDistributor.sendToServer(new SimChamberPayloads.Action(
                        menu.blockPos().asLong(),
                        SimChamberPayloads.Action.KIND_RUN_MODE, next),
                new CustomPacketPayload[0]);
    }

    private void cycleOutputMode() {
        int next = (menu.data(2) + 1)
                % SelfIteratingSimChamberBlockEntity.OutputMode.values().length;
        PacketDistributor.sendToServer(new SimChamberPayloads.Action(
                        menu.blockPos().asLong(),
                        SimChamberPayloads.Action.KIND_OUTPUT_MODE, next),
                new CustomPacketPayload[0]);
    }

    private void toggleAutoRefill() {
        PacketDistributor.sendToServer(new SimChamberPayloads.Action(
                        menu.blockPos().asLong(),
                        SimChamberPayloads.Action.KIND_AUTO_REFILL,
                        menu.data(48) != 0 ? 0 : 1),
                new CustomPacketPayload[0]);
    }

    /** 右上角基本开关：关掉后整台机器停机（不取料、不耗能、不推进）。 */
    private void togglePower() {
        PacketDistributor.sendToServer(new SimChamberPayloads.Action(
                        menu.blockPos().asLong(),
                        SimChamberPayloads.Action.KIND_ENABLED,
                        menu.data(49) != 0 ? 0 : 1),
                new CustomPacketPayload[0]);
    }

    private Component powerLabel() {
        return Component.translatable(menu.data(49) != 0
                ? "gui.recursivecraft.sim_chamber.power_on"
                : "gui.recursivecraft.sim_chamber.power_off");
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (runButton != null) runButton.setMessage(runLabel());
        if (outputButton != null) outputButton.setMessage(outputLabel());
        if (autoRefillButton != null) autoRefillButton.setMessage(autoRefillLabel());
        int revision = menu.data(14);
        if (revision != lastRevision) {
            lastRevision = revision;
            requestState();
        }
    }

    private Component autoRefillLabel() {
        return Component.translatable(menu.data(48) != 0
                ? "gui.recursivecraft.sim_chamber.auto_refill_on"
                : "gui.recursivecraft.sim_chamber.auto_refill_off");
    }

    private Component runLabel() {
        SelfIteratingSimChamberBlockEntity.RunMode[] values =
                SelfIteratingSimChamberBlockEntity.RunMode.values();
        int index = Mth.clamp(menu.data(1), 0, values.length - 1);
        return Component.translatable("gui.recursivecraft.sim_chamber.run_"
                + values[index].name().toLowerCase(Locale.ROOT));
    }

    private Component outputLabel() {
        SelfIteratingSimChamberBlockEntity.OutputMode[] values =
                SelfIteratingSimChamberBlockEntity.OutputMode.values();
        int index = Mth.clamp(menu.data(2), 0, values.length - 1);
        return Component.translatable("gui.recursivecraft.sim_chamber.output_"
                + values[index].name().toLowerCase(Locale.ROOT));
    }

    @Override
    protected void renderContent(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderContent(graphics, mouseX, mouseY, partialTick);
        GuiLayering.beginTooltip(graphics);
        renderTooltip(graphics, mouseX, mouseY);
        renderPreviewTooltip(graphics, mouseX, mouseY);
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
        card(graphics, x + 10, y + CARD_Y, 108, CARD_H);
        card(graphics, x + 124, y + CARD_Y, 206, CARD_H);
        renderHeaderIcon(graphics, x + 10, y + 9);
        renderPower(graphics,x,y,mouseX,mouseY);
        renderModelGrid(graphics, x, y);
        renderDetails(graphics, x, y);
        renderEnergy(graphics, x, y);
        renderFooter(graphics, x, y, mouseX, mouseY);
        renderInventory(graphics, x, y);
    }

    private void renderPower(GuiGraphics graphics,int x,int y,int mouseX,int mouseY){
        var label=powerLabel();
        graphics.drawString(font,label,x+POWER_X-8-font.width(label),y+POWER_Y+2,TEXT,false);
        AeUi.toggle(graphics,x+POWER_X,y+POWER_Y,menu.data(49)!=0,
                mouseX>=x+POWER_X&&mouseX<x+POWER_X+22&&mouseY>=y+POWER_Y&&mouseY<y+POWER_Y+12);
    }

    private void renderModelGrid(GuiGraphics graphics, int x, int y) {
        graphics.drawString(font, Component.translatable(
                        "gui.recursivecraft.sim_chamber.models", menu.data(4)),
                x + 18, y + 46, MUTED, false);
        int selected = menu.data(8);
        int step = SelfIteratingSimChamberMenu.modelStep();
        for (int slot = 0; slot < SelfIteratingSimChamberBlockEntity.MODEL_SLOTS; slot++) {
            int column = slot % SelfIteratingSimChamberBlockEntity.MODEL_COLUMNS;
            int row = slot / SelfIteratingSimChamberBlockEntity.MODEL_COLUMNS;
            int slotX = x + SelfIteratingSimChamberMenu.modelX() + column * step;
            int slotY = y + SelfIteratingSimChamberMenu.modelY() + row * step;
            slot(graphics, slotX, slotY);
            int state = menu.data(15 + slot);
            if (state != 0) {
                int color = state == 2 ? CYAN : state == 1 ? AMBER : GREEN;
                int progress = menu.data(31 + slot);
                int filled = progress > 0
                        ? Math.round(15F * Mth.clamp(progress / 1000F, 0F, 1F)) : 15;
                graphics.fill(slotX + 1, slotY + 16, slotX + 1 + filled, slotY + 17, color);
            }
            if (slot == selected) outline(graphics, slotX, slotY, AMBER);
        }
        graphics.drawString(font, Component.translatable(
                        "gui.recursivecraft.sim_chamber.rounds",
                        menu.data(7), menu.data(13)),
                x + 18, y + 161, MUTED, false);
    }

    /**
     * 选中模型的详情卡。
     *
     * <p>纵向排布（相对卡片顶）逐行留白，避免文字与预览图标重叠：
     * 标题 46 → 图标/名字 54 → 等级 68 → 数据 82 → 数据条 92 → 准确率|成本 104 →
     * 三样预览 114（标签 133）→ 按钮由 {@code init()} 落在 146 / 168。
     */
    private void renderDetails(GuiGraphics graphics, int x, int y) {
        graphics.drawString(font, Component.translatable(
                "gui.recursivecraft.sim_chamber.details"), x + 132, y + 46, MUTED, false);
        SimChamberPayloads.SlotView view = selectedView();
        if (view == null) {
            graphics.drawCenteredString(font, Component.translatable(
                    "gui.recursivecraft.sim_chamber.hint"), x + 227, y + 100, MUTED);
            return;
        }
        ItemStack model = menu.getSlot(menu.data(8)).getItem();
        slot(graphics, x + 130, y + 54);
        graphics.renderItem(model, x + 131, y + 55);
        String name = model.isEmpty() ? view.id() : model.getHoverName().getString();
        graphics.drawString(font, clipped(name, 168), x + 152, y + 56, TEXT, false);

        Component tier = Component.translatable("gui.recursivecraft.sim_chamber.tier",
                view.tierIndex(), view.tierCount());
        if (view.max()) {
            tier = tier.copy().append(" ").append(Component.translatable(
                    "gui.recursivecraft.sim_chamber.max_tier"));
        }
        graphics.drawString(font, tier, x + 152, y + 68, view.tierColor() | 0xFF000000, false);

        graphics.drawString(font, Component.translatable(
                        "gui.recursivecraft.sim_chamber.data",
                        view.data(), view.requiredData(), view.dataGained()),
                x + 132, y + 82, MUTED, false);
        float dataProgress = view.requiredData() <= 0 ? 0F
                : Mth.clamp(view.data() / (float) view.requiredData(), 0F, 1F);
        progressBar(graphics, x + 132, y + 92, 188, dataProgress);
        graphics.drawString(font, Component.translatable(
                        "gui.recursivecraft.sim_chamber.accuracy",
                        String.format(Locale.ROOT, "%.1f", view.accuracyPermille() / 10F)),
                x + 132, y + 104, TEXT, false);
        graphics.drawString(font, Component.translatable(
                        "gui.recursivecraft.sim_chamber.sim_cost", compact(view.simCost())),
                x + 236, y + 104, MUTED, false);

        ItemStack[] previews = { view.catalyst(), view.baseDrop(), view.prediction() };
        Component[] labels = {
                Component.translatable("gui.recursivecraft.sim_chamber.catalyst"),
                Component.translatable("gui.recursivecraft.sim_chamber.base_drop"),
                Component.translatable("gui.recursivecraft.sim_chamber.prediction") };
        for (int index = 0; index < previews.length; index++) {
            int iconX = x + 132 + index * PREVIEW_STEP;
            int iconY = y + PREVIEW_Y;
            slot(graphics, iconX, iconY);
            if (!previews[index].isEmpty()) {
                graphics.renderItem(previews[index], iconX + 1, iconY + 1);
            }
            graphics.drawString(font, labels[index], iconX, iconY + 19, MUTED, false);
        }
    }

    /**
     * 右下角的 FE / AE 双竖向量槽（与 ME 自动种植站的量槽同款外观）。
     *
     * <p>FE 槽 = 机器内部缓冲的存量比例；AE 槽 = **本刻需求里由 AE 承担的比例**
     * （{@code 本刻 AE 抽取 / 本刻总功率}），与种植站的口径一致 —— 一眼看出当前吃的是哪种能量。
     */
    private void renderEnergy(GuiGraphics graphics, int x, int y) {
        graphics.drawCenteredString(font, Component.literal("FE"),
                x + FE_GAUGE_X + GAUGE_W / 2, y + 206, TEXT);
        graphics.drawCenteredString(font, Component.literal("AE"),
                x + AE_GAUGE_X + GAUGE_W / 2, y + 206, TEXT);
        AeMeterStyle.gauge(graphics, x + FE_GAUGE_X, y + GAUGE_Y, GAUGE_W, GAUGE_H,
                menu.data(3) / 1000F, AeMeterStyle.ENERGY_FE);
        int demand = menu.data(6);
        float aeShare = demand <= 0 ? 0F : Mth.clamp(menu.data(47) / (float) demand, 0F, 1F);
        AeMeterStyle.gauge(graphics, x + AE_GAUGE_X, y + GAUGE_Y, GAUGE_W, GAUGE_H,
                aeShare, AeMeterStyle.ENERGY_AE);
    }

    private void renderFooter(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        // 矩阵槽：挪到「自动补充矩阵」按钮右侧，标签在其上方。
        graphics.drawString(font, Component.translatable("gui.recursivecraft.sim_chamber.catalyst_slot"),
                x + SelfIteratingSimChamberMenu.catalystX(), y + 137, MUTED, false);
        MachineSlots.single(graphics, x + SelfIteratingSimChamberMenu.catalystX(),
                y + SelfIteratingSimChamberMenu.catalystY());
        // 产出：左下自适应网格（有多少产物铺多少格，视 2 行，超出滚轮滚动）。
        graphics.drawString(font, Component.translatable(
                        "gui.recursivecraft.sim_chamber.outputs", outputs.size()),
                x + OUT_X, y + 190, MUTED, false);
            AdaptiveOutputGrid.render(graphics, font, x + OUT_X, y + OUT_Y, OUT_ROWS,
                    outputs, outputScroll, mouseX, mouseY);
        // 升级槽（2 格）。
        graphics.drawString(font, Component.translatable("gui.recursivecraft.sim_chamber.upgrades"),
                x + SelfIteratingSimChamberMenu.upgradeX(), y + 190, MUTED, false);
        MachineSlots.upgrades(graphics, x + SelfIteratingSimChamberMenu.upgradeX(), y + SelfIteratingSimChamberMenu.upgradeY(),
                SelfIteratingSimChamberBlockEntity.UPGRADE_SLOTS, 1, false);
        for (int index = 0; index < SelfIteratingSimChamberBlockEntity.UPGRADE_SLOTS; index++) {
            var upgrade = menu.getSlot(SelfIteratingSimChamberBlockEntity.MODEL_SLOTS + 1 + index);
            MachineSlots.upgradeMark(graphics, upgrade, x, y);
        }
    }

    @Override protected boolean ordinarySlot(net.minecraft.world.inventory.Slot slot) {
        return slot.index >= SelfIteratingSimChamberBlockEntity.MODEL_SLOTS;
    }

    private void renderInventory(GuiGraphics graphics, int x, int y) {
        graphics.drawString(font, Component.translatable("container.inventory"),
                x + SelfIteratingSimChamberMenu.playerX(), y + 233, TEXT, false);
        MachineSlots.player(graphics,x+SelfIteratingSimChamberMenu.playerX(),
                y+SelfIteratingSimChamberMenu.playerY(),y+SelfIteratingSimChamberMenu.hotbarY());
    }

    private void renderHeaderIcon(GuiGraphics graphics, int x, int y) {
        slot(graphics, x, y);
        graphics.renderItem(new ItemStack(menu.chamber().getBlockState().getBlock()), x + 1, y + 1);
    }

    private void renderPreviewTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        SimChamberPayloads.SlotView view = selectedView();
        if (view == null) return;
        ItemStack[] previews = { view.catalyst(), view.baseDrop(), view.prediction() };
        for (int index = 0; index < previews.length; index++) {
            int iconX = leftPos + 132 + index * PREVIEW_STEP;
            int iconY = topPos + PREVIEW_Y;
            if (mouseX >= iconX && mouseX < iconX + 16 && mouseY >= iconY && mouseY < iconY + 16
                    && !previews[index].isEmpty()) {
                GuiLayering.tooltip(graphics, font, previews[index], mouseX, mouseY);
                return;
            }
        }
    }

    private SimChamberPayloads.SlotView selectedView() {
        int selected = menu.data(8);
        if (selected < 0 || selected >= views.size()) return null;
        SimChamberPayloads.SlotView view = views.get(selected);
        return view.id().isEmpty() ? null : view;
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
        if (button == 2) {
            int slot = modelSlotAt(mouseX, mouseY);
            if (slot >= 0) {
                PacketDistributor.sendToServer(new SimChamberPayloads.Action(
                                menu.blockPos().asLong(),
                                SimChamberPayloads.Action.KIND_SELECT, slot),
                        new CustomPacketPayload[0]);
                return true;
            }
        }
        return super.clickContent(mouseX, mouseY, button);
    }

    @Override
    protected boolean scrollContent(double mouseX, double mouseY, double deltaX, double deltaY) {
        if (AdaptiveOutputGrid.inside(mouseX, mouseY, leftPos + OUT_X, topPos + OUT_Y, OUT_ROWS)) {
            outputScroll = Mth.clamp(outputScroll - (int) Math.signum(deltaY), 0,
                    AdaptiveOutputGrid.maxScroll(outputs.size(), OUT_ROWS));
            return true;
        }
        return super.scrollContent(mouseX, mouseY, deltaX, deltaY);
    }

    private void renderOutputTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        int index = AdaptiveOutputGrid.hitTest(leftPos + OUT_X, topPos + OUT_Y, OUT_ROWS,
                outputs, outputScroll, mouseX, mouseY);
        if (index >= 0) {
            GuiLayering.tooltip(graphics, font, outputs.get(index), mouseX, mouseY);
        }
    }

    private int modelSlotAt(double mouseX, double mouseY) {
        int step = SelfIteratingSimChamberMenu.modelStep();
        for (int slot = 0; slot < SelfIteratingSimChamberBlockEntity.MODEL_SLOTS; slot++) {
            int column = slot % SelfIteratingSimChamberBlockEntity.MODEL_COLUMNS;
            int row = slot / SelfIteratingSimChamberBlockEntity.MODEL_COLUMNS;
            int slotX = leftPos + SelfIteratingSimChamberMenu.modelX() + column * step;
            int slotY = topPos + SelfIteratingSimChamberMenu.modelY() + row * step;
            if (mouseX >= slotX && mouseX < slotX + 18 && mouseY >= slotY && mouseY < slotY + 18) {
                return slot;
            }
        }
        return -1;
    }

    private Component statusText() {
        SelfIteratingSimChamberBlockEntity.ChamberStatus[] values =
                SelfIteratingSimChamberBlockEntity.ChamberStatus.values();
        int index = Mth.clamp(menu.data(0), 0, values.length - 1);
        return Component.translatable("status.recursivecraft.sim_chamber."
                + values[index].name().toLowerCase(Locale.ROOT));
    }

    private int statusColor() {
        SelfIteratingSimChamberBlockEntity.ChamberStatus[] values =
                SelfIteratingSimChamberBlockEntity.ChamberStatus.values();
        int index = Mth.clamp(menu.data(0), 0, values.length - 1);
        return switch (values[index]) {
            case RUNNING -> GREEN;
            case IDLE, NO_MODEL -> MUTED;
            default -> RED;
        };
    }

    private String clipped(String value, int width) {
        return font.plainSubstrByWidth(value, width);
    }

    private static String compact(int value) {
        if (value >= 1_000_000) return String.format(Locale.ROOT, "%.1fM", value / 1_000_000F);
        if (value >= 1_000) return String.format(Locale.ROOT, "%.1fK", value / 1_000F);
        return Integer.toString(value);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, titleLabelX, titleLabelY, TEXT, false);
        graphics.drawString(font, statusText(), 150, titleLabelY, statusColor(), false);
    }

    private static void panel(GuiGraphics g, int x, int y, int w, int h) {
        AeUi.panel(g,x,y,w,h);
    }

    private static void card(GuiGraphics g, int x, int y, int w, int h) {
        AeUi.card(g,x,y,w,h);
    }

    private static void slot(GuiGraphics g, int x, int y) {
        AeUi.slotFrame(g,x,y,AeUi.PANEL);
    }

    private static void outline(GuiGraphics g, int x, int y, int color) {
        g.fill(x - 1, y - 1, x + 19, y, color);
        g.fill(x - 1, y + 18, x + 19, y + 19, color);
        g.fill(x - 1, y, x, y + 18, color);
        g.fill(x + 18, y, x + 19, y + 18, color);
    }

    private static void progressBar(GuiGraphics g, int x, int y, int w, float progress) {
        g.fill(x, y, x + w, y + 7, BORDER);
        g.fill(x + 1, y + 1, x + w - 1, y + 6, 0xFF777B8E);
        g.fill(x + 1, y + 1,
                x + 1 + Math.round((w - 2) * Mth.clamp(progress, 0F, 1F)), y + 6, AMBER);
    }
}
