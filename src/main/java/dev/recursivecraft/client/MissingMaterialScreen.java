package dev.recursivecraft.client;

import dev.recursivecraft.client.integration.jei.JeiBookmarkBridge;
import dev.recursivecraft.content.MaterialChecklistMarker;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.network.ProjectionPayloads;
import dev.recursivecraft.runtime.JeiSelectionPlanning;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = "recursivecraft", value = Dist.CLIENT)
public final class MissingMaterialScreen extends Screen {
    private static final int PANEL_W = 300;
    private static final int PANEL_H = 262;
    private static final int PAD = 7;
    private static final int ROW_H = 24;
    private static final int WELL_W = PANEL_W - PAD * 2;
    private static final int WELL_H = 172;
    private static final int WELL_Y = 66;
    private static final int ROWS = (WELL_H - 2) / ROW_H;
    /** 行内两颗按钮：AE 合成 / 规划。 */
    private static final int AE_BTN_W = 26;
    private static final int PLAN_BTN_W = 36;
    private static final int ROW_BTN_H = 16;
    /** 底部那颗主按钮（材料齐全才出现）。 */
    private static final int MAIN_BTN_W = 78;
    private static final int MAIN_BTN_H = 20;
    private static final int GROUP_BTN_W = 96;
    private static final int GROUP_BTN_X = PANEL_W - PAD - 24 - 5 - GROUP_BTN_W;

    private final MaterialChecklistMarker.Marker marker;
    private final ItemStack bookmark;
    private final Screen previous;
    private List<CraftlinePayloads.MaterialView> missing = List.of();
    /** 投影那条链路要的**全量**缺料表（应用投影时喂给 ghost 做材料着色）。 */
    private List<ProjectionPayloads.GapEntry> entries = List.of();
    private String status = Component.translatable("gui.recursivecraft.checklist.loading").getString();
    private boolean failed;
    private int scroll, left, top, ticks;

    private boolean canGroup() {
        return !missing.isEmpty() && missing.size() <= 128 && missing.stream().allMatch(row ->
                row.amount() > 0 && row.amount() <= JeiSelectionPlanning.MAX_GOAL_AMOUNT);
    }

    private MissingMaterialScreen(ItemStack stack, MaterialChecklistMarker.Marker marker,
                                  Screen previous) {
        super(Component.translatable(marker.kind().equals(MaterialChecklistMarker.PROJECTION)
                ? "gui.recursivecraft.checklist.title_projection"
                : "gui.recursivecraft.checklist.title_planning"));
        this.bookmark = stack.copy();
        this.marker = marker;
        this.previous = previous;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void middleClick(ScreenEvent.MouseButtonPressed.Pre event) {
        if (event.getButton() != 2 || event.getScreen() instanceof MissingMaterialScreen) return;
        ItemStack stack = JeiBookmarkBridge.bookmarkUnderMouse();
        if (stack == null || stack.isEmpty()) return;
        var marker = MaterialChecklistMarker.read(stack)
                .filter(value -> value.kind().equals(MaterialChecklistMarker.PLANNING)
                        || value.kind().equals(MaterialChecklistMarker.PROJECTION))
                .orElse(null);
        if (marker == null) return;
        event.setCanceled(true);
        Minecraft.getInstance().setScreen(new MissingMaterialScreen(stack, marker, event.getScreen()));
    }

    private boolean isProjection() {
        return marker.kind().equals(MaterialChecklistMarker.PROJECTION);
    }

    private boolean ready() {
        return missing.isEmpty() && !failed;
    }

    private void request() {
        if (isProjection()) {
            PacketDistributor.sendToServer(new ProjectionPayloads.RequestGap(marker.subject()));
            return;
        }
        var goals = MaterialChecklistMarker.readGoals(bookmark).entrySet().stream()
                .map(entry -> new CraftlinePayloads.MaterialView(entry.getKey(), entry.getValue()))
                .toList();
        PacketDistributor.sendToServer(new CraftlinePayloads.RequestPlanChecklist(
                marker.key(), marker.subject(), marker.count(), goals));
    }

    void refreshChecklist() {
        ticks = 0;
        request();
    }

    public void receive(CraftlinePayloads.PlanChecklist state) {
        if (isProjection() || !marker.key().equals(state.key())) return;
        missing = state.missing();
        failed = !state.error().isEmpty();
        status = failed ? Component.translatable(state.error()).getString()
                : missing.isEmpty()
                        ? Component.translatable("gui.recursivecraft.checklist.ready").getString()
                        : Component.translatable("gui.recursivecraft.checklist.missing_kinds",
                                missing.size(), total()).getString();
    }

    public void receive(ProjectionPayloads.Gap state) {
        if (!isProjection() || !marker.subject().equals(state.name())) return;
        entries = state.entries();
        missing = entries.stream().filter(entry -> entry.missing() > 0)
                .map(entry -> new CraftlinePayloads.MaterialView(entry.id(), entry.missing()))
                .toList();
        failed = false;
        status = missing.isEmpty()
                ? Component.translatable("gui.recursivecraft.checklist.ready").getString()
                : Component.translatable("gui.recursivecraft.checklist.missing_kinds",
                        missing.size(), total()).getString();
    }

    private long total() {
        return missing.stream().mapToLong(CraftlinePayloads.MaterialView::amount).sum();
    }

    @Override
    public void tick() {
        if (ticks++ % 100 == 0) request();
    }

    /* ── 坐标与命中（面板局部 → 屏幕坐标） ── */

    private int fx(int x) {
        return left + 1 + x;
    }

    private int fy(int y) {
        return top + 1 + y;
    }

    private boolean hit(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= fx(x) && mouseX < fx(x) + w && mouseY >= fy(y) && mouseY < fy(y) + h;
    }

    private int wellX() {
        return PAD;
    }

    private int rows() {
        return ROWS;
    }

    private int aeButtonX() {
        return wellX() + WELL_W - 8 - AE_BTN_W;
    }

    private int planButtonX() {
        return aeButtonX() - 4 - PLAN_BTN_W;
    }

    /* ── 交互 ── */

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        if (hit(mouseX, mouseY, GROUP_BTN_X, 9, GROUP_BTN_W, 20)) {
            if (canGroup()) {
                UpgradeClickSound.play();
                ChecklistReturnNavigation.begin(this);
                RecursiveCraftClient.planJeiSelection(missing.stream().map(row -> new CraftlinePayloads.ResourceAmount(
                        row.item(), row.amount())).toList());
            }
            return true;
        }
        if (hit(mouseX, mouseY, PANEL_W - PAD - 24, 7, 24, 24)) {
            UpgradeClickSound.play();
            onClose();
            return true;
        }
        if (ready() && hit(mouseX, mouseY, PANEL_W - PAD - MAIN_BTN_W, PANEL_H - PAD - MAIN_BTN_H,
                MAIN_BTN_W, MAIN_BTN_H)) {
            UpgradeClickSound.play();
            if (isProjection()) goToProjection();
            else goToPlanning();
            return true;
        }
        for (int row = 0; row < rows(); row++) {
            int index = scroll + row;
            if (index >= missing.size()) break;
            int y = WELL_Y + 3 + row * ROW_H;
            CraftlinePayloads.MaterialView value = missing.get(index);
            if (hit(mouseX, mouseY, aeButtonX(), y + 2, AE_BTN_W, ROW_BTN_H)) {
                UpgradeClickSound.play();
                craft(value, false);
                return true;
            }
            if (hit(mouseX, mouseY, planButtonX(), y + 2, PLAN_BTN_W, ROW_BTN_H)) {
                UpgradeClickSound.play();
                craft(value, true);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** 行内两颗按钮：AE = 直接下 AE 合成单，规划 = 打开规划器生成这缺口的递归树。 */
    private void craft(CraftlinePayloads.MaterialView row, boolean plan) {
        if (row.amount() <= 0) return;
        ChecklistReturnNavigation.begin(this);
        if (plan) RecursiveCraftClient.expectModTerminalOpen();
        if (isProjection()) {
            PacketDistributor.sendToServer(new ProjectionPayloads.RequestMissingMaterial(
                    row.item(), row.amount(), !plan));
            return;
        }
        TerminalFeaturesClient.send("checklist", plan ? "tree" : "ae",
                row.item(), Math.toIntExact(Math.min(row.amount(), Integer.MAX_VALUE)));
    }

    /**
     * 「前往投影」：材料齐了就直接进投影模式 —— 读本地蓝图（和小帮手同一份 + 同一套读取器），
     * 把缺料表整份交给 {@link ProjectionClientState}（它要用库存数给方块着色），然后关面板回世界摆位置。
     */
    private void goToProjection() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        var schematic = dev.recursivecraft.schematic.SchematicReader.readAny(
                net.neoforged.fml.loading.FMLPaths.GAMEDIR.get()
                        .resolve("schematics").resolve(marker.subject()),
                mc.level.registryAccess());
        if (schematic == null) {
            OperationFeedback.show(Component.translatable(
                    "error.recursivecraft.projection_missing_file"), true);
            return;
        }
        ProjectionClientState.setGhost(schematic, marker.subject(), 0, false, false, entries);
        ProjectionClientState.useSpatialMatrix(false);
        // ★ 这里**不能**走 onClose()：那会把 AE 终端再开回来，把刚举起来的投影顶掉
        mc.setScreen(null);
        if (mc.player != null) {
            mc.player.displayClientMessage(Component.translatable(
                    "message.recursivecraft.projection_ready", marker.subject()), true);
        }
    }

    /**
     * 「前往合成」：打开模组终端并**直接生成对应规划**。走的就是行内「规划」那颗按钮的服务端入口
     * （{@code checklist/tree} → {@code TerminalService.previewAtAnchor}），目标 = 书签的 target × count。
     */
    private void goToPlanning() {
        ChecklistReturnNavigation.begin(this);
        RecursiveCraftClient.expectModTerminalOpen();
        TerminalFeaturesClient.send("checklist", "tree", marker.subject(),
                (int) Math.clamp(marker.count(), 1L, Integer.MAX_VALUE));
    }

    /* ── 绘制 ── */

    @Override
    protected void init() {
        int panelHeight = Math.min(PANEL_H, height - 16);
        left = (width - PANEL_W) / 2;
        top = (height - panelHeight) / 2;
        scroll = Math.clamp(scroll, 0, Math.max(0, missing.size() - rows()));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, 0xA8000000);
        AeUi.panel(g, left, top, PANEL_W, PANEL_H);

        // ① 标题行：书签图标 + 标题 + 类别徽标 + 右上「返回」
        g.renderItem(bookmark, fx(PAD), fy(8));
        g.drawString(font, title, fx(PAD + 22), fy(10), AeUi.TEXT, false);
        String kind = Component.translatable(isProjection()
                ? "gui.recursivecraft.checklist.kind_projection"
                : "gui.recursivecraft.checklist.kind_planning").getString();
        g.drawString(font, kind, fx(PAD + 22) + font.width(title) + 6, fy(10), AeUi.FAINT, false);
        boolean groupEnabled = canGroup();
        boolean groupHovered = groupEnabled && hit(mouseX, mouseY, GROUP_BTN_X, 9, GROUP_BTN_W, 20);
        AeUi.button(g, fx(GROUP_BTN_X), fy(9), GROUP_BTN_W, 20, groupHovered, groupEnabled);
        String groupLabel = "创建统一合成";
        g.drawString(font, groupLabel, fx(GROUP_BTN_X + (GROUP_BTN_W - font.width(groupLabel)) / 2),
                fy(9 + (20 - font.lineHeight) / 2 - (groupHovered ? 0 : 1)), AeUi.buttonText(groupHovered, groupEnabled), true);
        AeUi.iconButton(g, fx(PANEL_W - PAD - 24), fy(7), 96, 16,
                hit(mouseX, mouseY, PANEL_W - PAD - 24, 7, 24, 24));
        g.fill(fx(PAD), fy(35), fx(PANEL_W - PAD), fy(35) + 1, AeUi.HILITE);

        // ② 目标 + 状态（色点：齐全绿 / 缺料红 / 读失败红）
        String subject = isProjection()
                ? Component.translatable("gui.recursivecraft.checklist.blueprint",
                        marker.subject()).getString()
                : Component.translatable("gui.recursivecraft.checklist.target",
                        CraftlineTerminalScreen.resourceName(marker.subject()).getString(),
                        marker.count()).getString();
        g.drawString(font, font.plainSubstrByWidth(subject, PANEL_W - PAD * 2 - 20),
                fx(PAD + 8), fy(42), AeUi.TEXT, false);
        g.fill(fx(PAD), fy(56), fx(PAD) + 7, fy(56) + 7, AeUi.EDGE);
        g.fill(fx(PAD) + 1, fy(56) + 1, fx(PAD) + 6, fy(56) + 6,
                ready() ? AeUi.GREEN : (missing.isEmpty() && !failed ? AeUi.FAINT : AeUi.RED));
        g.drawString(font, font.plainSubstrByWidth(status, PANEL_W - PAD * 2 - 20),
                fx(PAD + 12), fy(55), ready() ? AeUi.TEXT : AeUi.MUTED, false);

        // ③ 清单井：行 = 图标 + 名称 + 缺 N + 两颗行内按钮
        int wx = wellX();
        TerminalUiPaint.recess(g, fx(wx), fy(WELL_Y), WELL_W, WELL_H);
        AeUi.wellScrollbar(g, fx(wx), fy(WELL_Y), WELL_W, WELL_H, rows(), scroll, missing.size());
        if (missing.isEmpty()) {
            Component empty = Component.translatable(ready()
                    ? "gui.recursivecraft.checklist.empty_ready"
                    : "gui.recursivecraft.checklist.loading");
            g.drawString(font, empty, fx(wx + 8), fy(WELL_Y + WELL_H / 2 - 4), AeUi.MUTED, false);
        }
        for (int row = 0; row < rows(); row++) {
            int index = scroll + row;
            if (index >= missing.size()) break;
            CraftlinePayloads.MaterialView value = missing.get(index);
            int y = WELL_Y + 3 + row * ROW_H;
            TerminalUiPaint.insetRow(g,fx(wx+3),fy(y-1),WELL_W-6,ROW_H-2,false,false);
            AeUi.slotFrame(g, fx(wx + 3), fy(y), AeUi.PANEL);
            CraftlineTerminalScreen.renderMaterialIcon(g, value.item(), fx(wx + 4), fy(y + 1));
            String label = CraftlineTerminalScreen.resourceName(value.item()).getString();
            String amount = "缺 " + CraftlineTerminalScreen.materialAmount(value.item(), value.amount());
            int missingLeft = fx(planButtonX() - 6) - font.width(amount);
            int nameWidth = Math.max(20, missingLeft - 4 - fx(wx + 25));
            g.drawString(font, font.plainSubstrByWidth(label, nameWidth),
                    fx(wx + 25), fy(y + 5), AeUi.TEXT, false);
            g.drawString(font, amount, missingLeft, fy(y + 5), AeUi.RED, false);
            boolean aeHover = hit(mouseX, mouseY, aeButtonX(), y + 2, AE_BTN_W, ROW_BTN_H);
            boolean planHover = hit(mouseX, mouseY, planButtonX(), y + 2, PLAN_BTN_W, ROW_BTN_H);
            AeUi.button(g, fx(aeButtonX()), fy(y + 2), AE_BTN_W, ROW_BTN_H, aeHover);
            AeUi.button(g, fx(planButtonX()), fy(y + 2), PLAN_BTN_W, ROW_BTN_H, planHover);
            String aeLabel = Component.translatable("gui.recursivecraft.checklist.row_ae").getString();
            String planLabel = Component.translatable("gui.recursivecraft.checklist.row_plan").getString();
            g.drawString(font, aeLabel,
                    fx(aeButtonX()) + (AE_BTN_W - font.width(aeLabel)) / 2, fy(y + 2 + (ROW_BTN_H - font.lineHeight) / 2 - (aeHover ? 0 : 1)),
                    AeUi.buttonText(aeHover, true), true);
            g.drawString(font, planLabel,
                    fx(planButtonX()) + (PLAN_BTN_W - font.width(planLabel)) / 2, fy(y + 2 + (ROW_BTN_H - font.lineHeight) / 2 - (planHover ? 0 : 1)),
                    AeUi.buttonText(planHover, true), true);
        }

        // ④ 底栏：左边那条只读提示 + 材料齐全时右下那颗主按钮
        g.drawString(font, Component.translatable("gui.recursivecraft.checklist.hint"),
                fx(PAD), fy(PANEL_H - 17), AeUi.FAINT, false);
        if (ready()) {
            boolean hover = hit(mouseX, mouseY, PANEL_W - PAD - MAIN_BTN_W,
                    PANEL_H - PAD - MAIN_BTN_H, MAIN_BTN_W, MAIN_BTN_H);
            AeUi.button(g, fx(PANEL_W - PAD - MAIN_BTN_W), fy(PANEL_H - PAD - MAIN_BTN_H),
                    MAIN_BTN_W, MAIN_BTN_H, hover);
            String label = Component.translatable(isProjection()
                    ? "gui.recursivecraft.checklist.go_projection"
                    : "gui.recursivecraft.checklist.go_planning").getString();
            g.drawString(font, label,
                    fx(PANEL_W - PAD - MAIN_BTN_W) + (MAIN_BTN_W - font.width(label)) / 2,
                    fy(PANEL_H - PAD - MAIN_BTN_H + (MAIN_BTN_H - font.lineHeight) / 2 - (hover ? 0 : 1)), AeUi.buttonText(hover, true), true);
        }
        super.render(g, mouseX, mouseY, partial);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        int next = Math.clamp(scroll - (int) Math.signum(vertical), 0,
                Math.max(0, missing.size() - rows()));
        if (next != scroll) {
            scroll = next;
            UpgradeClickSound.play();
        }
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** 返回 = 收起清单并把 AE 终端开回来（原来那条口径不变）；「前往投影」不走这里。 */
    @Override
    public void onClose() {
        ChecklistReturnNavigation.clearIfOrigin(this);
        minecraft.setScreen(null);
        PacketDistributor.sendToServer(new CraftlinePayloads.OpenAeTerminal());
    }

    @Override
    public void renderBackground(GuiGraphics g, int x, int y, float partial) {
    }

    /** 只读留下：小帮手那边也用它记「从哪来」（将来做返回上一屏时要用）。 */
    @SuppressWarnings("unused")
    private Screen previousScreen() {
        return previous;
    }
}
