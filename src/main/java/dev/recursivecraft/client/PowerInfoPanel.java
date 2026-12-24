package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.PowerInfoPayloads;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT)
public final class PowerInfoPanel {
    static final int PANEL_W = 232;
    static final int PANEL_H = 324;
    private static final int PAD = 8;
    private static final int CONTENT_W = PANEL_W - PAD * 2;
    private static final int TITLE_ICON_Y = 10, TITLE_Y = 12, DIVIDER_Y = 33;
    private static final int SEARCH_Y = 40, SEARCH_H = 16;
    private static final int SECTION_Y = 66, SECTION_H = 16;
    private static final int SUMMARY_Y = 86;
    private static final int CHART_Y = 138, CHART_H = 52;
    private static final int TOOLS_Y = 196, BTN_H = 18;
    private static final int LIST_Y = 220, ROW_H = 16, ROWS = 6;
    private static final int HISTORY = 60;

    private static Session current;
    /** 夹具用：面板收到过多少次按键（用来区分"路由没到"和"文本框不吃键"）。 */
    private static int keyEvents;
    /** 标记（跨面板开关常驻，客户端本地表现）：坐标 → 角色（0 发电 / 1 耗电）。 */
    private static final LinkedHashMap<Long, Integer> MARKS = new LinkedHashMap<>();
    private static ResourceLocation markDimension;

    private PowerInfoPanel() {
    }

    /** 排序方式：功率降序 → 功率升序 → 名称，循环切换（标记的机器永远置顶）。 */
    public enum SortMode {
        POWER_DESC("gui.recursivecraft.power_info.sort.power_desc"),
        POWER_ASC("gui.recursivecraft.power_info.sort.power_asc"),
        NAME("gui.recursivecraft.power_info.sort.name");

        final String key;

        SortMode(String key) {
            this.key = key;
        }

        SortMode next() {
            SortMode[] values = values();
            return values[(ordinal() + 1) % values.length];
        }
    }

    public enum Filter {
        ALL("gui.recursivecraft.power_info.filter.all"),
        GENERATOR("gui.recursivecraft.power_info.filter.generator"),
        CONSUMER("gui.recursivecraft.power_info.filter.consumer");

        final String key;

        Filter(String key) {
            this.key = key;
        }

        Filter next() {
            Filter[] values = values();
            return values[(ordinal() + 1) % values.length];
        }
    }

    /** 工具栏那颗 INFO 按钮的入口：开着就关，关着就开。 */
    public static void toggle(Screen screen) {
        if (isOpenOn(screen)) {
            closeOn(screen);
            return;
        }
        if (!(screen instanceof AbstractContainerScreen<?> container)) return;
        NetworkLinkerUpgradeClient.preparePanel(screen,"info");
        if (current == null || current.screen != container) current = new Session(container);
        current.open = true;
        current.hideUpgradeSlots();
        syncReserve(current);
        PacketDistributor.sendToServer(new PowerInfoPayloads.Toggle(true));
    }

    public static boolean isOpenOn(Screen screen) {
        return current != null && current.open && current.screen == screen;
    }

    public static void closeOn(Screen screen) {
        if (!isOpenOn(screen)) return;
        current.open = false;
        current.search.setFocused(false);
        current.restoreUpgradeSlots();
        syncReserve(current);
        PacketDistributor.sendToServer(new PowerInfoPayloads.Toggle(false));
    }

    /** 服务端回包。 */
    public static void receive(PowerInfoPayloads.Snapshot snapshot) {
        if (current == null || !current.open) return;
        if (Minecraft.getInstance().screen != current.screen) return;
        current.accept(snapshot);
    }

    /** 世界发光要画的坐标：<b>面板关掉也照样画</b>（标记常驻）。 */
    static Set<Long> markedPositions() {
        return MARKS.keySet();
    }

    /** 这一台是发电（0）还是耗电（1）：世界描边用它上色。 */
    static int markKind(long key) {
        Integer kind = MARKS.get(key);
        return kind == null ? 1 : kind;
    }

    /** 换维度 / 换世界时，旧坐标的标记没有意义，直接清掉。 */
    static void pruneMarks(Minecraft minecraft) {
        ResourceLocation dimension = minecraft.level == null ? null
                : minecraft.level.dimension().location();
        if (dimension == null) {
            if (!MARKS.isEmpty()) MARKS.clear();
            markDimension = null;
            return;
        }
        if (!dimension.equals(markDimension) && !MARKS.isEmpty()) MARKS.clear();
        markDimension = dimension;
    }

    // ---------------------------------------------------------- 夹具接口（真点真断言用）

    public static int testRowCount(Screen screen) {
        return isOpenOn(screen) ? current.visibleRows().size() : -1;
    }

    public static SortMode testSort(Screen screen) {
        return isOpenOn(screen) ? current.sort : null;
    }

    public static Filter testFilter(Screen screen) {
        return isOpenOn(screen) ? current.filter : null;
    }

    public static Rect2i testFilterRect(Screen screen) {
        if (!isOpenOn(screen)) return null;
        return current.shell.rect(PAD, TOOLS_Y, current.filterButtonWidth(), BTN_H);
    }

    public static String testSearchValue(Screen screen) {
        return isOpenOn(screen) ? current.search.getValue() : "";
    }

    public static boolean testSearchFocused(Screen screen) {
        return isOpenOn(screen) && current.search.isFocused();
    }

    public static int testKeyEvents(Screen screen) {
        return keyEvents;
    }

    public static int testMarkedCount(Screen screen) {
        return MARKS.size();
    }
    public static boolean testDemandReceived(Screen screen) {
        return isOpenOn(screen) && current.predicted>0 && current.prediction>0
            && current.rows.stream().anyMatch(r->r.kind()==1 && r.prediction()>0 && Double.isFinite(r.rate())
                && current.detailLines(r).stream().anyMatch(line->line.contains("FE/t")));
    }

    public static boolean testAeReceived(Screen screen) {
        return isOpenOn(screen) && current.rows.stream().anyMatch(r->r.unit().equals("AE") && r.rate()>0
            && r.fePerUnit()>0 && current.detailLines(r).stream().anyMatch(line->line.contains("AE/t")))
            && Math.abs(current.consumption-current.rows.stream().filter(r->r.kind()==1 && Double.isFinite(r.rate())).mapToDouble(PowerInfoPayloads.Row::rate).sum())<.001;
    }
    public static long testSelected(Screen screen) {
        return isOpenOn(screen) ? current.selected : 0L;
    }

    public static Rect2i testRowRect(Screen screen, int index) {
        if (!isOpenOn(screen)) return null;
        return current.shell.rect(PAD, LIST_Y + index * ROW_H, CONTENT_W, ROW_H);
    }

    public static Rect2i testSortRect(Screen screen) {
        if (!isOpenOn(screen)) return null;
        return current.shell.rect(PAD + current.filterButtonWidth() + 4, TOOLS_Y,
                current.sortButtonWidth(), BTN_H);
    }

    public static Rect2i testSearchRect(Screen screen) {
        if (!isOpenOn(screen)) return null;
        return current.shell.rect(PAD, SEARCH_Y, CONTENT_W, SEARCH_H);
    }

    private static void syncReserve(Session session) {
        if (session.reserved == session.open) return;
        session.reserved = session.open;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.screen != session.screen) return;
        session.screen.resize(minecraft, session.screen.width, session.screen.height);
    }

    public static int reserveWidth(AbstractContainerScreen<?> screen) {
        if (!isOpenOn(screen)) return 0;
        return AccelerationPanelLayout.reserve(screen.width, screen.getXSize(), screen.getYSize(),
                current.leftOverhang, PANEL_W, PANEL_H) - current.leftOverhang;
    }

    public static Rect2i panelArea(Screen screen) {
        if (!isOpenOn(screen)) return null;
        current.layout();
        int top = current.top + (int) Math.floor((1 + AccelerationPanelLayout.RETURN_Y) * current.scale);
        return new Rect2i(current.left - 19, top, current.width + 19, current.top + current.height - top);
    }

    public static void afterInit(Screen screen) {
        if (isOpenOn(screen)) current.hideUpgradeSlots();
    }

    public static boolean handleClick(Screen screen, double x, double y, int button) {
        if (!isOpenOn(screen)) return false;
        return current.mousePressed(x, y, button);
    }

    public static boolean handleScroll(Screen screen, double x, double y, double delta) {
        if (!isOpenOn(screen)) return false;
        return current.mouseScrolled(x, y, delta);
    }

    public static boolean handleKey(Screen screen, int key, int scanCode, int modifiers) {
        if (!isOpenOn(screen)) return false;
        keyEvents++;
        if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) {
            closeOn(screen);
            return true;
        }
        if (current.search.isFocused()) {
            String before = current.search.getValue();
            boolean consumed = current.search.keyPressed(key, scanCode, modifiers);
            if (Boolean.getBoolean("recursivecraft.powerInfoUiSmoke")) {
                System.out.println("POWER_INFO_KEY key=" + key + " consumed=" + consumed
                        + " before='" + before + "' after='" + current.search.getValue() + "'");
            }
            // 兜底：文本框有时会"吃下退格但什么都没删"（实测：光标停在 0，consumed=true 而值不变），
            // 所以判据不能看返回值，要看**值有没有真的变**。
            boolean deleteKey = key == org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE
                    || key == org.lwjgl.glfw.GLFW.GLFW_KEY_DELETE;
            if (deleteKey && !before.isEmpty() && before.equals(current.search.getValue())) {
                current.search.setValue(before.substring(0, before.length() - 1));
                return true;
            }
            // ★ 规范 08 §2.A-7：焦点在框里时**一律吃掉按键** —— 否则打字会顺手触发

            return true;
        }
        return false;
    }

    public static boolean handleChar(Screen screen, char ch, int modifiers) {
        return isOpenOn(screen) && current.search.isFocused() && current.search.charTyped(ch, modifiers);
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (current == null || !current.open || current.screen != event.getScreen()) return;
        current.render(event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
    }

    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (current == null || current.screen != event.getScreen()) return;
        if (current.open && Minecraft.getInstance().getConnection()!=null)
            PacketDistributor.sendToServer(new PowerInfoPayloads.Toggle(false));
        current.restoreUpgradeSlots();
        current = null;
    }

    private static final class Session {
        final AbstractContainerScreen<?> screen;
        final JoinedUpgradeSidecar shell;
        final int leftOverhang;
        final CompactUpgradeEditBox search =
                new CompactUpgradeEditBox(CONTENT_W - 6, 10, Component.translatable("gui.recursivecraft.power_info.search"));
        final java.util.Map<String, appeng.client.gui.ICompositeWidget> hiddenPanels = new java.util.HashMap<>();
        final ArrayDeque<double[]> totalHistory = new ArrayDeque<>();
        /** 每台机器各自的速率历史（选中它时画这条线）。 */
        final Map<Long, ArrayDeque<Double>> machineHistory = new LinkedHashMap<>();
        boolean open, reserved, slotsHidden, originallyHidden;
        int left, top, width, height;
        double scale = 1;
        int scroll;
        long selected;
        SortMode sort = SortMode.POWER_DESC;
        Filter filter = Filter.ALL;
        List<PowerInfoPayloads.Row> rows = List.of();
        int radius, machines, generators, consumers;
        double generation, consumption, output, prediction;
        int predicted;
        int unknown;
        long stored, capacity;
        long lastHistoryTick = Long.MIN_VALUE;

        private java.util.List<String> hoverDetail;

        Session(AbstractContainerScreen<?> screen) {
            this.screen = screen;
            this.shell = new JoinedUpgradeSidecar(screen, PANEL_W, PANEL_H);
            int toolbarLeft = screen.getGuiLeft();
            for (var child : screen.children()) {
                if (child instanceof appeng.client.gui.widgets.IconButton button && button.visible) {
                    toolbarLeft = Math.min(toolbarLeft, button.getX() - 4);
                }
            }
            leftOverhang = screen.getGuiLeft() - toolbarLeft;
            search.setHint(Component.translatable("gui.recursivecraft.power_info.search"));
            search.setResponder(value -> scroll = 0);
        }

        void accept(PowerInfoPayloads.Snapshot snapshot) {
            rows = List.copyOf(snapshot.rows());
            radius = snapshot.radius();
            machines = snapshot.machines();
            generators = snapshot.generators();
            consumers = snapshot.consumers();
            generation = snapshot.generation();
            consumption = snapshot.consumption();
            output = snapshot.output(); unknown = snapshot.unknown();
            prediction=snapshot.prediction();predicted=snapshot.predicted();
            stored = snapshot.stored();
            capacity = snapshot.capacity();
            long now = Minecraft.getInstance().level == null
                    ? 0L : Minecraft.getInstance().level.getGameTime();
            // ★ 首帧必须走这里：拿 Long.MIN_VALUE 当哨兵再相减会溢出成负数，
            // 结果就是"折线图永远没有采样点、峰值停在 1.0"（实测踩过）。
            if (lastHistoryTick == Long.MIN_VALUE || now - lastHistoryTick >= 20) {
                lastHistoryTick = now;
                totalHistory.addLast(new double[]{generation, consumption});
                while (totalHistory.size() > HISTORY) totalHistory.removeFirst();
                for (PowerInfoPayloads.Row row : rows) {
                    ArrayDeque<Double> history = machineHistory.computeIfAbsent(row.pos(),
                            ignored -> new ArrayDeque<>());
                    history.addLast(row.rate());
                    while (history.size() > HISTORY) history.removeFirst();
                }
                if (machineHistory.size() > 256) {
                    machineHistory.keySet().removeIf(key -> rows.stream()
                            .noneMatch(row -> row.pos() == key));
                }
            }
            int visible = Math.max(0, visibleRows().size() - ROWS);
            scroll = Math.max(0, Math.min(scroll, visible));
        }

        void layout() {
            var geometry = shell.layout();
            left = geometry.x();
            top = geometry.y();
            width = geometry.width();
            height = geometry.height();
            scale = geometry.scale();
        }

        int fx(int x) {
            return left + 1 + x;
        }

        int fy(int y) {
            return top + 1 + y;
        }

        boolean hit(double mouseX, double mouseY, int x, int y, int w, int h) {
            return mouseX >= fx(x) && mouseX < fx(x) + w && mouseY >= fy(y) && mouseY < fy(y) + h;
        }

        int sortButtonWidth() {
            return JoinedUpgradeSidecar.buttonWidth(SortMode.POWER_DESC.key, SortMode.POWER_ASC.key,
                    SortMode.NAME.key);
        }

        int filterButtonWidth() {
            return JoinedUpgradeSidecar.buttonWidth(Filter.ALL.key, Filter.GENERATOR.key,
                    Filter.CONSUMER.key);
        }

        int clearButtonWidth() {
            return JoinedUpgradeSidecar.buttonWidth("gui.recursivecraft.power_info.clear");
        }

        private java.util.Map<String, appeng.client.gui.ICompositeWidget> composites() {
            var widgets = ((dev.recursivecraft.mixin.AeBaseScreenAccessor) screen).recursivecraft$getWidgets();
            return ((dev.recursivecraft.mixin.WidgetContainerAccessor) widgets).recursivecraft$getCompositeWidgets();
        }

        void hideUpgradeSlots() {
            if (!(screen instanceof appeng.client.gui.AEBaseScreen<?> ae)) return;
            if (!slotsHidden) {
                originallyHidden = ((dev.recursivecraft.mixin.AeBaseScreenAccessor) screen)
                        .recursivecraft$getHiddenSlots().contains(appeng.menu.SlotSemantics.UPGRADE);
                composites().entrySet().removeIf(entry -> {
                    if (!(entry.getValue() instanceof appeng.client.gui.widgets.UpgradesPanel)) return false;
                    hiddenPanels.putIfAbsent(entry.getKey(), entry.getValue());
                    return true;
                });
                slotsHidden = true;
            }
            ae.setSlotsHidden(appeng.menu.SlotSemantics.UPGRADE, true);
        }

        void restoreUpgradeSlots() {
            if (!slotsHidden || !(screen instanceof appeng.client.gui.AEBaseScreen<?> ae)) return;
            composites().putAll(hiddenPanels);
            hiddenPanels.clear();
            ae.setSlotsHidden(appeng.menu.SlotSemantics.UPGRADE, originallyHidden);
            slotsHidden = false;
        }

        // ---------------------------------------------------------- 输入

        boolean mousePressed(double mouseX, double mouseY, int button) {
            layout();
            double mx = shell.mouseX(mouseX), my = shell.mouseY(mouseY);
            if (!shell.inside(mx, my)) {
                search.setFocused(false);
                return false;
            }
            if (hit(mx, my, shell.width - 19, JoinedUpgradeSidecar.RETURN_Y,
                    JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H)) {
                if (button == 0) {
                    UpgradeClickSound.play();
                    closeOn(screen);
                }
                return true;
            }
            boolean searchHit = hit(mx, my, PAD, SEARCH_Y, CONTENT_W, SEARCH_H);
            search.setFocused(searchHit);
            if (searchHit) {
                search.mouseClicked(mx, my, button);
                return true;
            }
            // 规范 08 §2.A-3：面板内其它点击要先让搜索框失焦
            search.setFocused(false);
            if (button != 0 && button != 1 && button != 2) return true;
            int filterW = filterButtonWidth();
            if (hit(mx, my, PAD, TOOLS_Y, filterW, BTN_H)) {
                if (button == 0) {
                    filter = filter.next();
                    scroll = 0;
                    UpgradeClickSound.play();
                }
                return true;
            }
            int sortW = sortButtonWidth();
            int sortX = PAD + filterW + 4;
            if (hit(mx, my, sortX, TOOLS_Y, sortW, BTN_H)) {
                if (button == 0) {
                    sort = sort.next();
                    UpgradeClickSound.play();
                }
                return true;
            }
            int clearW = clearButtonWidth();
            int clearX = PANEL_W - PAD - clearW;
            if (hit(mx, my, clearX, TOOLS_Y, clearW, BTN_H)) {
                if (button == 0) {
                    MARKS.clear();
                    UpgradeClickSound.play();
                }
                return true;
            }
            List<PowerInfoPayloads.Row> visible = visibleRows();
            for (int index = 0; index < ROWS; index++) {
                int row = scroll + index;
                if (row >= visible.size()) break;
                if (!hit(mx, my, PAD, LIST_Y + index * ROW_H, CONTENT_W, ROW_H)) continue;
                PowerInfoPayloads.Row entry = visible.get(row);
                switch (button) {
                    case 0 -> {
                        selected = selected == entry.pos() ? 0L : entry.pos();
                        UpgradeClickSound.play();
                    }
                    case 1 -> {
                        if (MARKS.remove(entry.pos()) == null) MARKS.put(entry.pos(), entry.kind());
                        UpgradeClickSound.play();
                    }
                    case 2 -> {
                        if (MARKS.remove(entry.pos()) != null) UpgradeClickSound.play();
                    }
                    default -> { }
                }
                return true;
            }
            return true;
        }

        boolean mouseScrolled(double mouseX, double mouseY, double delta) {
            layout();
            double mx = shell.mouseX(mouseX), my = shell.mouseY(mouseY);
            if (!shell.inside(mx, my)) return false;
            int max = Math.max(0, visibleRows().size() - ROWS);
            scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(delta)));
            return true;
        }

        void blur() {
            search.setFocused(false);
        }

        /** 搜索过滤 + 排序：标记的机器永远在最前面。 */
        List<PowerInfoPayloads.Row> visibleRows() {
            String query = search.getValue().trim();
            List<PowerInfoPayloads.Row> list = new ArrayList<>();
            for (PowerInfoPayloads.Row row : rows) {
                if (filter == Filter.GENERATOR && row.kind() != 0) continue;
                if (filter == Filter.CONSUMER && row.kind() != 1) continue;
                // 规范 08 §2.A-4：搜索要能吃显示名 / id / 拼音
                if (!PinyinSearch.matches(rowName(row), row.block(), query)) continue;
                list.add(row);
            }
            java.util.Comparator<PowerInfoPayloads.Row> order = switch (sort) {
                case POWER_DESC -> java.util.Comparator.comparingDouble(PowerInfoPayloads.Row::rate).reversed();
                case POWER_ASC -> java.util.Comparator.comparingDouble(PowerInfoPayloads.Row::rate);
                case NAME -> java.util.Comparator.comparing(
                        row -> rowName(row).toLowerCase(java.util.Locale.ROOT));
            };
            list.sort(java.util.Comparator
                    .comparingInt((PowerInfoPayloads.Row row) -> MARKS.containsKey(row.pos()) ? 0 : 1)
                    .thenComparingInt(row -> Double.isFinite(row.rate()) ? 0 : 1)
                    .thenComparing(order));
            return list;
        }

        // ---------------------------------------------------------- 绘制

        void render(GuiGraphics g, double mouseX, double mouseY) {
            layout();
            double mx = shell.mouseX(mouseX), my = shell.mouseY(mouseY);
            search.setPosition(fx(PAD + 3), fy(SEARCH_Y + 4));
            shell.begin(g);
            // 图标占位：这一版没有升级物品，用 INFO 四个字母顶上（位置与其它页的物品图标一致）
            text(g, "INFO", PAD, TITLE_ICON_Y, AeUi.MUTED);
            text(g, Component.translatable("gui.recursivecraft.power_info").getString(), 36, TITLE_Y, AeUi.TEXT);
            JoinedUpgradeSidecar.returnButton(g, fx(shell.width - 19), fy(JoinedUpgradeSidecar.RETURN_Y),
                    hit(mx, my, shell.width - 19, JoinedUpgradeSidecar.RETURN_Y,
                            JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H));
            g.fill(fx(PAD), fy(DIVIDER_Y), fx(PANEL_W - PAD), fy(DIVIDER_Y + 1), AeUi.HILITE);
            drawSearch(g);
            drawSection(g);
            drawSummary(g);
            drawChart(g);
            drawTools(g, mx, my);
            drawList(g, mx, my);
            shell.end(g);
            // 文本框自己绘制（要跟随缩放，所以放在 shell 结束之后用屏幕坐标）
            search.render(g, (int) mouseX, (int) mouseY, 0F);
            if (hoverDetail != null && !hoverDetail.isEmpty()) {
                g.renderTooltip(Minecraft.getInstance().font,
                        net.minecraft.network.chat.Component.literal(String.join("\n", hoverDetail)),
                        (int) mouseX, (int) mouseY);
            }
        }

        private void drawSearch(GuiGraphics g) {
            int x = fx(PAD), y = fy(SEARCH_Y);
            int right = fx(PAD + CONTENT_W), bottom = fy(SEARCH_Y + SEARCH_H);
            g.fill(x, y, right, bottom, search.isFocused() ? AeUi.FOCUS : AeUi.FACE);
            // AE 文本框剖面：亮外框 1 → 内阴影 2 → 面（见 规范 08）
            g.fill(x, y, right, y + 1, AeUi.HILITE);
            g.fill(x, y + 1, x + 1, bottom, AeUi.SHADOW);
            g.fill(right - 1, y + 1, right, bottom, AeUi.SHADOW);
            g.fill(x + 1, bottom - 1, right - 1, bottom, AeUi.SHADOW);
        }

        private void drawSection(GuiGraphics g) {
            text(g, Component.translatable("gui.recursivecraft.power_info.sections").getString(),
                    PAD, SECTION_Y + 4, AeUi.MUTED);
            String label = Component.translatable("gui.recursivecraft.power_info.section").getString();
            int chipW = Minecraft.getInstance().font.width(label) + 12;
            g.fill(fx(PAD + 30), fy(SECTION_Y), fx(PAD + 30 + chipW), fy(SECTION_Y + SECTION_H), AeUi.CARD);
            g.fill(fx(PAD + 30), fy(SECTION_Y + SECTION_H - 2), fx(PAD + 30 + chipW), fy(SECTION_Y + SECTION_H),
                    AeUi.GREEN);
            text(g, label, PAD + 36, SECTION_Y + 4, AeUi.TEXT);
        }

        private void drawSummary(GuiGraphics g) {
            int cell = CONTENT_W / 3;
            drawSummaryCell(g, PAD, "generation", formatRate(generation) + " FE/t", AeUi.GREEN);
            drawSummaryCell(g, PAD + cell, "consumption", formatRate(consumption) + " FE/t", AeUi.RED);
            double generatedOutput = output;
            drawSummaryCell(g, PAD + cell * 2, "net",
                    formatRate(generatedOutput) + " FE/t", AeUi.TEXT);
            String machinesText = Component.translatable("gui.recursivecraft.power_info.machines",
                    generators, consumers).getString() + (unknown>0?Component.translatable("gui.recursivecraft.power_info.unknown",unknown).getString():"");
            text(g, machinesText, PAD, SUMMARY_Y + 24, AeUi.TEXT);
            String storageText = Component.translatable("gui.recursivecraft.power_info.storage",
                    formatEnergy(stored), formatEnergy(capacity)).getString();
            text(g, storageText, PANEL_W - PAD - Minecraft.getInstance().font.width(storageText),
                    SUMMARY_Y + 24, AeUi.MUTED);
            text(g, Component.translatable("gui.recursivecraft.power_info.prediction_total",
                    formatRate(predicted>0?prediction:Double.NaN),predicted,consumers).getString(),PAD,SUMMARY_Y+36,AeUi.TEXT);
            String radiusText = Component.translatable("gui.recursivecraft.power_info.range", radius).getString();
            text(g, radiusText, PANEL_W - PAD - Minecraft.getInstance().font.width(radiusText),
                    SECTION_Y + 4, AeUi.FAINT);
        }

        private void drawSummaryCell(GuiGraphics g, int x, String key, String value, int color) {
            text(g, Component.translatable("gui.recursivecraft.power_info." + key).getString(),
                    x, SUMMARY_Y, AeUi.MUTED);
            text(g, value, x, SUMMARY_Y + 12, color);
        }

        private void drawChart(GuiGraphics g) {
            int x0 = fx(PAD), y0 = fy(CHART_Y), x1 = fx(PANEL_W - PAD), y1 = fy(CHART_Y + CHART_H);
            g.fill(x0, y0, x1, y1, AeUi.SUNK);
            g.fill(x0, y0, x0 + 1, y1, AeUi.SHADOW);
            g.fill(x0, y0, x1, y0 + 1, AeUi.SHADOW);
            for (int line = 1; line < 4; line++) {
                int y = y0 + CHART_H * line / 4;
                g.fill(x0 + 1, y, x1 - 1, y + 1, AeUi.SUNK);
            }
            g.fill(x0 + 1, y1 - 1, x1 - 1, y1, AeUi.DIM);
            PowerInfoPayloads.Row selectedRow = selected == 0 ? null : rows.stream()
                    .filter(row -> row.pos() == selected).findFirst().orElse(null);
            ArrayDeque<Double> machine = selectedRow == null ? null : machineHistory.get(selected);
            double peak = 1;
            if (machine != null) {
                for (Double value : machine) peak = Math.max(peak, value == null || !Double.isFinite(value) ? 0 : value);
            } else {
                for (double[] sample : totalHistory) peak = Math.max(peak, Math.max(sample[0], sample[1]));
            }
            int plotX0 = x0 + 1, plotY0 = y0 + 11, plotX1 = x1 - 1, plotY1 = y1 - 2;
            if (machine != null && machine.size() > 1) {
                drawSeries(g, plotX0, plotY0, plotX1, plotY1, peak, machine,
                        selectedRow.kind() == 0 ? AeUi.GREEN : AeUi.RED);
            } else if (machine == null) {
                drawSeries(g, plotX0, plotY0, plotX1, plotY1, peak, totalHistory, 0, AeUi.GREEN);
                drawSeries(g, plotX0, plotY0, plotX1, plotY1, peak, totalHistory, 1, AeUi.RED);
            }
            String title = selectedRow == null
                    ? Component.translatable("gui.recursivecraft.power_info.chart_total").getString()
                    : rowName(selectedRow);
            text(g, title, PAD + 3, CHART_Y + 3, AeUi.TEXT);
            // 选中一台机器时，顺手把它自报的产出摆在旁边当参考（实测是主数字）
            if (selectedRow != null && selectedRow.kind()==0 && selectedRow.reported() > 0) {
                String reference = Component.translatable("gui.recursivecraft.power_info.reported",
                        formatRate(selectedRow.reported())).getString();
                int start = PAD + 6 + Minecraft.getInstance().font.width(title);
                if (start + Minecraft.getInstance().font.width(reference) < PANEL_W - PAD - 8) {
                    text(g, reference, start, CHART_Y + 3, AeUi.FAINT);
                }
            }
            String peakText = Component.translatable("gui.recursivecraft.power_info.peak_unit", formatRate(selectedRow==null?peak:selectedRow.display(peak)),selectedRow==null?"FE":selectedRow.unit()).getString();
            int peakWidth = Minecraft.getInstance().font.width(peakText);
            text(g, peakText, PANEL_W - PAD - 4 - peakWidth, CHART_Y + 3, selectedRow == null ? AeUi.MUTED
                    : (selectedRow.kind() == 0 ? AeUi.GREEN : AeUi.RED));
            String window = Component.translatable("gui.recursivecraft.power_info.window", HISTORY).getString();
            text(g, window, PANEL_W - PAD - 4 - Minecraft.getInstance().font.width(window),
                    CHART_Y + CHART_H - 11, AeUi.MUTED);
        }

        private void drawSeries(GuiGraphics g, int x0, int y0, int x1, int y1, double peak,
                                ArrayDeque<Double> series, int color) {
            int count = series.size();
            if (count < 2) return;
            int previousX = -1, previousY = -1, step = 0;
            for (Double value : series) {
                int x = x0 + (x1 - x0) * step++ / (count - 1);
                if(value==null || !Double.isFinite(value)){previousX=-1;continue;}
                double ratio = Math.min(1, value / peak);
                int y = y1 - (int) Math.round(ratio * (y1 - y0));
                if (previousX >= 0) {
                    g.fill(x - 1, Math.min(previousY, y), x, Math.max(previousY, y) + 1, color);
                    g.fill(previousX, previousY, x, previousY + 1, color);
                }
                previousX = x;
                previousY = y;
            }
        }

        private void drawSeries(GuiGraphics g, int x0, int y0, int x1, int y1, double peak,
                                ArrayDeque<double[]> series, int index, int color) {
            int count = series.size();
            if (count < 2) return;
            int previousX = -1, previousY = -1, step = 0;
            for (double[] sample : series) {
                int x = x0 + (x1 - x0) * step++ / (count - 1);
                int y = y1 - (int) Math.round(Math.min(1, sample[index] / peak) * (y1 - y0));
                if (previousX >= 0) {
                    g.fill(x - 1, Math.min(previousY, y), x, Math.max(previousY, y) + 1, color);
                    g.fill(previousX, previousY, x, previousY + 1, color);
                }
                previousX = x;
                previousY = y;
            }
        }

        private void drawTools(GuiGraphics g, double mouseX, double mouseY) {
            int filterW = filterButtonWidth();
            boolean filterHover = hit(mouseX, mouseY, PAD, TOOLS_Y, filterW, BTN_H);
            AeUi.button(g, fx(PAD), fy(TOOLS_Y), filterW, BTN_H, filterHover);
            drawCentered(g, Component.translatable(filter.key).getString(),
                    PAD, TOOLS_Y, filterW, BTN_H, AeUi.buttonText(filterHover, true));
            int sortW = sortButtonWidth();
            int sortX = PAD + filterW + 4;
            boolean sortHover = hit(mouseX, mouseY, sortX, TOOLS_Y, sortW, BTN_H);
            AeUi.button(g, fx(sortX), fy(TOOLS_Y), sortW, BTN_H, sortHover);
            drawCentered(g, Component.translatable(sort.key).getString(),
                    sortX, TOOLS_Y, sortW, BTN_H, AeUi.buttonText(sortHover, true));
            int clearW = clearButtonWidth();
            int clearX = PANEL_W - PAD - clearW;
            boolean clearHover = hit(mouseX, mouseY, clearX, TOOLS_Y, clearW, BTN_H);
            AeUi.button(g, fx(clearX), fy(TOOLS_Y), clearW, BTN_H, clearHover);
            drawCentered(g, Component.translatable("gui.recursivecraft.power_info.clear").getString(),
                    clearX, TOOLS_Y, clearW, BTN_H, AeUi.buttonText(clearHover, true));
            String markedText = Component.translatable("gui.recursivecraft.power_info.marked",
                    MARKS.size()).getString();
            int x = sortX + sortW + 6;
            if (x + Minecraft.getInstance().font.width(markedText) < clearX - 6) {
                text(g, markedText, x, TOOLS_Y + 6, AeUi.MUTED);
            }
        }

        private void drawList(GuiGraphics g, double mouseX, double mouseY) {
            List<PowerInfoPayloads.Row> visible = visibleRows();
            hoverDetail = null;
            if (visible.isEmpty()) {
                text(g, Component.translatable(rows.isEmpty()
                                ? "gui.recursivecraft.power_info.empty"
                                : "gui.recursivecraft.power_info.no_match").getString(),
                        PAD, LIST_Y + 6, AeUi.MUTED);
                return;
            }
            for (int index = 0; index < ROWS; index++) {
                int row = scroll + index;
                if (row >= visible.size()) break;
                PowerInfoPayloads.Row entry = visible.get(row);
                int y = LIST_Y + index * ROW_H;
                boolean markedRow = MARKS.containsKey(entry.pos());
                boolean selectedRow = entry.pos() == selected;
                if (selectedRow) {
                    g.fill(fx(PAD), fy(y), fx(PANEL_W - PAD), fy(y + ROW_H - 1), AeUi.ACCENT);
                } else if (markedRow) {
                    g.fill(fx(PAD), fy(y), fx(PANEL_W - PAD), fy(y + ROW_H - 1), AeUi.CARD_LIGHT);
                }
                if (markedRow) {
                    g.fill(fx(PAD), fy(y), fx(PAD + 2), fy(y + ROW_H - 1),
                            entry.kind() == 0 ? AeUi.GREEN : AeUi.RED);
                }
                boolean hover = hit(mouseX, mouseY, PAD, y, CONTENT_W, ROW_H);
                if (hover && !markedRow && !selectedRow) {
                    g.fill(fx(PAD), fy(y), fx(PANEL_W - PAD), fy(y + ROW_H - 1), AeUi.HILITE);
                }
                if (hover) {
                    hoverDetail = detailLines(entry);
                }
                ItemStack icon = blockIcon(entry.block());
                if (!icon.isEmpty()) {
                    g.pose().pushPose();
                    g.pose().translate(0, 0, 60);
                    g.renderItem(icon, fx(PAD + 1), fy(y + 1));
                    g.pose().popPose();
                }
                text(g, Minecraft.getInstance().font.plainSubstrByWidth(rowName(entry),104), PAD + 20, y + 5, AeUi.TEXT);
                drawBar(g, PAD + 128, y + 6, entry.stored(), entry.capacity());
                String rate = Double.isFinite(entry.rate()) ? formatRate(entry.display(entry.rate())) + " "+entry.unit()+"/t" : "—";
                // 实测与机报不一致时标一个 *，提示"这台机器还有理论值，悬停可看"
                if (entry.kind()==0 && entry.reported() > entry.rate() * 1.05) rate = rate + " *";
                text(g, rate, PANEL_W - PAD - 4 - Minecraft.getInstance().font.width(rate), y + 5,
                        entry.kind() == 0 ? AeUi.GREEN : AeUi.RED);
            }
            int max = Math.max(0, visible.size() - ROWS);
            if (max > 0) {
                int trackHeight = ROWS * ROW_H - 2;
                int barHeight = Math.max(8, trackHeight * ROWS / visible.size());
                int barY = LIST_Y + 1 + (trackHeight - barHeight) * scroll / max;
                g.fill(fx(PANEL_W - PAD - 2), fy(LIST_Y), fx(PANEL_W - PAD - 1), fy(LIST_Y + trackHeight),
                        AeUi.SUNK);
                g.fill(fx(PANEL_W - PAD - 2), fy(barY), fx(PANEL_W - PAD - 1), fy(barY + barHeight), AeUi.DIM);
            }
        }

        private void drawBar(GuiGraphics g, int x, int y, long stored, long capacity) {
            int width = 40, height = 5;
            g.fill(fx(x), fy(y), fx(x + width), fy(y + height), AeUi.SUNK);
            if (capacity > 0) {
                int filled = (int) Math.round(Math.clamp(stored / (double) capacity, 0, 1) * (width - 2));
                g.fill(fx(x + 1), fy(y + 1), fx(x + 1 + filled), fy(y + height - 1), AeUi.GREEN);
            }
        }

        private List<String> detailLines(PowerInfoPayloads.Row row) {
            List<String> lines = new ArrayList<>();
            lines.add(rowName(row) + "  (" + row.block() + ")");
            String unavailable = Component.translatable("gui.recursivecraft.power_info." + (row.source().equals("unsupported") || row.source().equals("neoforge:input") ? "unsupported" : "waiting")).getString();
            lines.add(Component.translatable("gui.recursivecraft.power_info.tip."+(row.kind()==0?"generated":row.kind()==1?"used":"unknown")).getString() +
                    (Double.isFinite(row.rate())?formatRate(row.display(row.rate()))+" "+row.unit()+"/t":unavailable));
            if(row.kind()==1) {
                if(!row.source().equals("ae2:node")) lines.add(Component.translatable("gui.recursivecraft.power_info.tip.input").getString()+formatRate(row.display(row.input()))+" "+row.unit()+"/t");
                lines.add(Component.translatable("gui.recursivecraft.power_info.tip.prediction_unit",formatRate(row.display(row.prediction())),row.unit()).getString());
                lines.add(Component.translatable("gui.recursivecraft.power_info.basis."+row.predictionBasis()).getString());
            }
            if(row.kind()==0) lines.add(Component.translatable("gui.recursivecraft.power_info.tip.output").getString()+(Double.isFinite(row.output())?formatRate(row.output())+" FE/t":unavailable));
            if (row.kind() == 0 && row.reported() > 0) {
                lines.add(Component.translatable("gui.recursivecraft.power_info.tip.reported",
                        formatRate(row.reported())).getString());
            }
            lines.add(Component.translatable("gui.recursivecraft.power_info.tip.storage",
                    row.stored()<0?"—":formatRate(row.display(row.stored()))+" "+row.unit(), row.capacity()<0?"—":formatRate(row.display(row.capacity()))+" "+row.unit()).getString());
            if(row.unit().equals("AE")) {
                lines.add(Component.translatable("gui.recursivecraft.power_info.tip.ae_conversion",formatRate(row.fePerUnit()),formatRate(row.rate())).getString());
                if(row.source().equals("recursivecraft:ae"))lines.add(Component.translatable("gui.recursivecraft.power_info.tip.hybrid").getString());
            }
            lines.add(Component.translatable("gui.recursivecraft.power_info.tip.hint").getString());
            return lines;
        }

        private void drawCentered(GuiGraphics g, String label, int x, int y, int width, int height, int color) {
            text(g, label, x + (width - Minecraft.getInstance().font.width(label)) / 2,
                    y + (height - 8) / 2 - 2, color);
        }

        private void text(GuiGraphics g, String value, int x, int y, int color) {
            JoinedUpgradeSidecar.drawText(g, value, fx(x), fy(y), color);
        }
    }

    // ---------------------------------------------------------- 共用小工具

    private static String blockName(String id) {
        Block block = block(id);
        return block == null ? id : block.getName().getString();
    }

    private static ItemStack blockIcon(String id) {
        Block block = block(id);
        if (block == null || block.asItem() == net.minecraft.world.item.Items.AIR) return ItemStack.EMPTY;
        return new ItemStack(block);
    }

    private static Block block(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key == null) return null;
        Block block = BuiltInRegistries.BLOCK.get(key);
        return block == net.minecraft.world.level.block.Blocks.AIR ? null : block;
    }

    static String formatRate(double value) {
        if(!Double.isFinite(value))return "—";
        if (Math.abs(value) >= 1_000_000_000) return String.format("%.1fG",value/1_000_000_000);
        if (Math.abs(value) >= 1_000_000) return String.format("%.1fM",value/1_000_000);
        if (Math.abs(value) >= 1_000) return String.format("%.1fk",value/1_000);
        if (Math.abs(value) >= 100) return String.format("%.0f", value);
        return String.format("%.1f", value);
    }

    static String formatEnergy(long value) {
        if(value<0)return "—";
        if (value >= 1_000_000_000L) return String.format("%.1fG", value / 1_000_000_000.0);
        if (value >= 1_000_000L) return String.format("%.1fM", value / 1_000_000.0);
        if (value >= 1_000L) return String.format("%.1fk", value / 1_000.0);
        return Long.toString(value);
    }
    private static String rowName(PowerInfoPayloads.Row row) { return row.name().isBlank() ? blockName(row.block()) : row.name(); }

}
