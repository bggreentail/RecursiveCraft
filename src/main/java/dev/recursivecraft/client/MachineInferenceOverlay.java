package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import static dev.recursivecraft.client.InferencePanelLayout.*;

/** AE inventory sidebar alongside the live native machine menu. */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public final class MachineInferenceOverlay {
    private static final int TEXT = AeUi.TEXT, MUTED = AeUi.MUTED;
    private static final int ACTIVE = 0xff245780, ERROR = AeUi.RED;
    private static Session current;
    private MachineInferenceOverlay() { }

    static void attach(AbstractContainerScreen<?> screen) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (current != null && current.screen == screen) return;
        BlockPos position = dev.recursivecraft.runtime.InferenceMenuTarget.find(screen.getMenu());
        // Client dummy containers have no position. The server validates this candidate against its real menu.
        if (position == null && mc.hitResult instanceof BlockHitResult hit) position = hit.getBlockPos();
        current = position == null ? null : new Session(screen, position.immutable());
    }

    static void receive(CraftlinePayloads.MachineInferenceState state) {
        if (current == null || Minecraft.getInstance().screen != current.screen
                || state.position() != current.position.asLong()) return;
        current.state = state;
        // Replies can be for an earlier click; the local selection must not jump back.
        if(state.focusSlot()!=current.focusSlot)current.nativeRefresh=true;
        current.loading = false;
        current.message = state.online() ? "库存与机器槽位已刷新" : Component.translatable(state.error()).getString();
        current.clampScroll();
        current.continueQueuedTransfers();
    }

    private static boolean active(ScreenEvent event) {
        return current != null && current.open && current.screen == event.getScreen();
    }

    static EditBox focusedSearch(Screen screen) {
        return current!=null&&current.open&&current.screen==screen&&current.search.isFocused()?current.search:null;
    }

    @SubscribeEvent public static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (current == null || current.screen != event.getScreen()) return;
        if (!current.open) {
            if (RecursiveCraftClient.INFERENCE_KEY.matches(event.getKeyCode(), event.getScanCode())) {
                current.open(); event.setCanceled(true);
            }
            return;
        }
        if (event.getKeyCode() == GLFW.GLFW_KEY_ESCAPE) {
            if (current.search.isFocused()) current.search.setFocused(false);
            else current.close();
        } else if (current.search.isFocused()) {
            if (event.getKeyCode() == GLFW.GLFW_KEY_ENTER) current.search.setFocused(false);
            else current.search.keyPressed(event.getKeyCode(), event.getScanCode(), event.getModifiers());
        } else if (RecursiveCraftClient.INFERENCE_KEY.matches(event.getKeyCode(), event.getScanCode())) current.close();
        else return; // Native machine hotkeys remain available outside the search field.
        event.setCanceled(true);
    }

    @SubscribeEvent public static void onCharacterTyped(ScreenEvent.CharacterTyped.Pre event) {
        if (!active(event)) return;
        if (current.search.isFocused()) {
            current.search.charTyped(event.getCodePoint(), event.getModifiers());
            event.setCanceled(true);
        }
    }

    @SubscribeEvent public static void onMousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        if (current == null || current.screen != event.getScreen()) return;
        if (!current.open) {
            if (RecursiveCraftClient.INFERENCE_KEY.matchesMouse(event.getButton())) {
                current.open(); event.setCanceled(true);
            }
            return;
        }
        if (current.layout().contains(event.getMouseX(), event.getMouseY())) {
            current.sidebarPress = true;
            current.press(event.getMouseX(), event.getMouseY(), event.getButton());
            event.setCanceled(true);
        } else {
            current.search.setFocused(false);
            for (int index : current.machineSlots()) {
                Slot slot = current.screen.getMenu().slots.get(index);
                if (current.slotBounds(slot)
                        .contains(event.getMouseX(), event.getMouseY())) current.focusSlot = index;
            }
            current.nativeRefresh = true;
        }
    }

    @SubscribeEvent public static void onMouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        if (active(event) && current.sidebarPress) {
            current.release(); current.sidebarPress = false; event.setCanceled(true);
        }
    }

    @SubscribeEvent public static void onMouseDragged(ScreenEvent.MouseDragged.Pre event) {
        if (active(event) && current.sidebarPress) {
            current.drag(event.getMouseX(), event.getMouseY()); event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void onMouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        if (!active(event)) return;
        var result = InferenceScrollInput.route(current.layout(), event.getMouseX(), event.getMouseY(),
                event.getScrollDeltaY(), current.sidebarPress, current.scroll, maxScroll(current.items().size()));
        if (!result.consumed()) return;
        current.scroll = result.row();
        event.setCanceled(true);
    }

    @SubscribeEvent public static void onRender(ScreenEvent.Render.Post event) {
        if (active(event)) current.render(event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
    }

    @SubscribeEvent public static void onScreenClosing(ScreenEvent.Closing event) {
        if (current != null && current.screen == event.getScreen()) current = null;
    }

    private static final class Session {
        final AbstractContainerScreen<?> screen;
        final BlockPos position;
        final EditBox search;
        CraftlinePayloads.MachineInferenceState state;
        boolean open, loading, nativeRefresh, sidebarPress;
        long requestedAt;
        int focusSlot = -1, tab, scroll;
        String message = "左键整组 · 右键半组 · Shift 拖动快捷转移";
        CraftlinePayloads.MachineInferenceState cachedState;
        int cachedTab = -1;
        String cachedSearch = "";
        List<CraftlinePayloads.InferenceItem> cachedItems = List.of();
        final ArrayDeque<ItemStack> queuedQuickMoves = new ArrayDeque<>();
        final Set<String> draggedResources = new HashSet<>();
        ItemStack quickMoveMatch = ItemStack.EMPTY;
        boolean quickMoveDrag, rightDepositDrag;
        int lastDepositCell = -1, depositVisits;

        Session(AbstractContainerScreen<?> screen, BlockPos position) {
            this.screen = screen; this.position = position;
            search = new EditBox(Minecraft.getInstance().font, 14, 49, 180, 12, Component.literal("搜索物品"));
            search.setBordered(false); search.setTextColor(AeUi.HILITE); search.setMaxLength(80);
            search.setHint(Component.literal("搜索物品 / 拼音 / 模组 ID").withStyle(net.minecraft.ChatFormatting.WHITE));
            search.setResponder(ignored -> scroll = 0);
        }
        Rect slotBounds(Slot slot) {
            return screen instanceof ContainerScreenGeometry geometry ? geometry.slotBounds(slot)
                    : new Rect(screen.getGuiLeft()+slot.x,screen.getGuiTop()+slot.y,16,16);
        }
        InferencePanelLayout layout() {
            if (screen instanceof ContainerScreenGeometry geometry) {
                var panel = geometry.panelBounds();
                return InferencePanelLayout.beside(screen.width, screen.height,
                        panel.x(), panel.y(), panel.width(), geometry.contentScale());
            }
            int nativeLeft=screen.getGuiLeft(), nativeRight=nativeLeft+screen.getXSize();
            int left=nativeLeft, right=nativeRight;
            for(var child:screen.children()) if(!(screen instanceof ContainerScreenGeometry) && child instanceof net.minecraft.client.gui.components.AbstractWidget widget
                    && widget.visible && widget.getWidth()<=80 && widget.getY()+widget.getHeight()>screen.getGuiTop()
                    && widget.getY()<screen.getGuiTop()+screen.getYSize()) {
                if(widget.getX()>=nativeLeft-80 && widget.getX()<nativeLeft) left=Math.min(left,widget.getX());
                if(widget.getX()+widget.getWidth()>nativeRight && widget.getX()+widget.getWidth()<=nativeRight+80)
                    right=Math.max(right,widget.getX()+widget.getWidth());
            }
            return InferencePanelLayout.beside(screen.width, screen.height, left, screen.getGuiTop(), right-left);
        }
        boolean online() { return state != null && state.online(); }
        boolean busy() { return loading && System.currentTimeMillis() - requestedAt < 5000; }
        void open() {
            open = true; search.setFocused(false);
            var mc = Minecraft.getInstance();
            double x = mc.mouseHandler.xpos() * screen.width / mc.getWindow().getScreenWidth();
            double y = mc.mouseHandler.ypos() * screen.height / mc.getWindow().getScreenHeight();
            for (int index : machineSlots()) {
                Slot slot = screen.getMenu().slots.get(index);
                if (slotBounds(slot).contains(x, y)) {
                    focusSlot = index; break;
                }
            }
            request();
        }
        void close() {
            open = false; sidebarPress = false; search.setFocused(false);
            quickMoveDrag = rightDepositDrag = false;
            queuedQuickMoves.clear(); draggedResources.clear();
            quickMoveMatch = ItemStack.EMPTY;
        }
        void request() {
            loading = true; requestedAt = System.currentTimeMillis();
            PacketDistributor.sendToServer(new CraftlinePayloads.RequestMachineInference(position.asLong(), focusSlot));
        }
        void transfer(String action, String resource, int sourceSlot, long amount) {
            if (!online() || busy()) return;
            ItemStack expected = sourceSlot >= 0 ? screen.getMenu().slots.get(sourceSlot).getItem().copy() : ItemStack.EMPTY;
            loading = true; requestedAt = System.currentTimeMillis(); message = "正在转移…";
            PacketDistributor.sendToServer(new CraftlinePayloads.TransferMachineInference(action, position.asLong(), resource,
                    screen.getMenu().containerId, sourceSlot, focusSlot, amount, expected));
        }
        List<Integer> machineSlots() {
            var result = new ArrayList<Integer>();
            var player = Minecraft.getInstance().player;
            if (player == null) return result;
            for (int i = 0; i < screen.getMenu().slots.size(); i++) {
                Slot slot = screen.getMenu().slots.get(i);
                if (slot.isActive() && slot.container != player.getInventory()) result.add(i);
            }
            return result;
        }
        Slot target() {
            return machineSlots().contains(focusSlot) ? screen.getMenu().slots.get(focusSlot) : null;
        }
        List<CraftlinePayloads.InferenceItem> items() {
            if (state == null || !state.online()) return List.of();
            String needle = search.getValue().trim().toLowerCase(Locale.ROOT);
            if (cachedState == state && cachedTab == tab && cachedSearch.equals(needle)) return cachedItems;
            cachedItems = state.items().stream().filter(item -> tab == 2 || (tab == 0
                            ? state.unrestricted() || item.accepted() : item.relevance() > 0))
                    .filter(item -> needle.isEmpty() || PinyinSearch.matches(item.name(), item.resource(), needle)).toList();
            cachedState = state; cachedTab = tab; cachedSearch = needle;
            return cachedItems;
        }
        void clampScroll() {
            scroll = Math.clamp(scroll, 0, maxScroll(items().size()));
        }
        CraftlinePayloads.InferenceItem itemAt(double x, double y) {
            int index = inventoryCell(scroll, x, y);
            return index >= 0 && index < items().size() ? items().get(index) : null;
        }
        void press(double mouseX, double mouseY, int button) {
            var layout = layout(); double x = layout.x(mouseX), y = layout.y(mouseY);
            if (INVENTORY.contains(x, y) && (button == 0 || button == 1)) {
                ItemStack carried = screen.getMenu().getCarried();
                if (Screen.hasShiftDown()) {
                    quickMoveDrag = true; draggedResources.clear();
                    quickMoveMatch = carried.isEmpty() ? ItemStack.EMPTY : carried.copyWithCount(1);
                    queueQuickMoveAt(x, y); return;
                }
                if (button == 1 && !carried.isEmpty()) {
                    rightDepositDrag = true; lastDepositCell = -1; depositVisits = 0;
                    visitDepositAt(x, y); return;
                }
            }
            click(mouseX, mouseY, button);
        }
        void drag(double mouseX, double mouseY) {
            var layout = layout(); double x = layout.x(mouseX), y = layout.y(mouseY);
            if (quickMoveDrag) queueQuickMoveAt(x, y);
            else if (rightDepositDrag) visitDepositAt(x, y);
        }
        void release() {
            if (rightDepositDrag && depositVisits > 0) {
                ItemStack carried = screen.getMenu().getCarried();
                transfer("carried_to_network", "", -1, Math.min(carried.getCount(), depositVisits));
            }
            if (quickMoveDrag) continueQueuedTransfers();
            quickMoveDrag = rightDepositDrag = false;
            draggedResources.clear(); quickMoveMatch = ItemStack.EMPTY;
            lastDepositCell = -1; depositVisits = 0;
        }
        void queueQuickMoveAt(double x, double y) {
            var item = itemAt(x, y);
            if (isItem(item) && (quickMoveMatch.isEmpty()
                    || ItemStack.isSameItemSameComponents(item.stack(), quickMoveMatch))
                    && draggedResources.add(item.resource()))
                queuedQuickMoves.add(item.stack().copyWithCount(1));
        }
        void continueQueuedTransfers() {
            if (busy() || !online()) return;
            while (!queuedQuickMoves.isEmpty()) {
                ItemStack wanted = queuedQuickMoves.removeFirst();
                var item = state.items().stream().filter(value -> isItem(value)
                        && ItemStack.isSameItemSameComponents(value.stack(), wanted)).findFirst().orElse(null);
                if (item == null || item.amount() <= 0) continue;
                transfer("network_to_focus_or_player", item.resource(), -1,
                        Math.min(item.amount(), item.stack().getMaxStackSize()));
                return;
            }
        }
        void visitDepositAt(double x, double y) {
            int index = inventoryCell(scroll, x, y);
            if (index < 0) { lastDepositCell = -1; return; }
            if (index == lastDepositCell) return;
            lastDepositCell = index;
            ItemStack carried = screen.getMenu().getCarried();
            if (carried.isEmpty()) return;
            depositVisits++;
        }
        void click(double mouseX, double mouseY, int button) {
            var layout = layout(); double x = layout.x(mouseX), y = layout.y(mouseY);
            if (!SEARCH.contains(x, y)) search.setFocused(false);
            if (button != 0 && button != 1) return;
            if (button == 0 && BACK.contains(x, y)) { close(); return; }
            if (button == 0 && REFRESH.contains(x, y)) { if (!busy()) request(); return; }
            search.setFocused(SEARCH.contains(x, y));
            if (search.isFocused()) { search.mouseClicked(x, y, button); return; }
            for (int i = 0; i < 3; i++) if (InferencePanelLayout.tab(i).contains(x, y)) {
                tab = i; scroll = 0; return;
            }
            if (INVENTORY.contains(x, y)) {
                if (inventoryCell(scroll, x, y) < 0) return;
                ItemStack carried = screen.getMenu().getCarried();
                var item = itemAt(x, y);
                if (!carried.isEmpty()) {
                    transfer("carried_to_network", "", -1, button == 1 ? 1 : carried.getCount());
                } else {
                    if (isItem(item)) transfer(Screen.hasShiftDown() ? "network_to_focus_or_player" : "network_to_carried",
                            item.resource(), -1, Screen.hasShiftDown() || button == 0
                                    ? Math.min(item.stack().getMaxStackSize(), item.amount())
                                    : (Math.min(item.stack().getMaxStackSize(), item.amount()) + 1) / 2);
                }
                return;
            }
        }

        void render(GuiGraphics g, int mouseX, int mouseY) {
            if (nativeRefresh && !busy()) { nativeRefresh = false; request(); }
            var layout = layout(); double x = layout.x(mouseX), y = layout.y(mouseY);
            var font = Minecraft.getInstance().font;
            clampScroll();
            g.pose().pushPose(); g.pose().translate(layout.left(), layout.top(), 600);
            g.pose().scale((float) layout.scale(), (float) layout.scale(), 1);
            AeUi.panel(g, 0, 0, WIDTH, HEIGHT);
            text(g, "机器推测", 12, 13, 92, TEXT);
            button(g, REFRESH, busy() ? "同步中" : "刷新", x, y, !busy());
            button(g, BACK, "收起", x, y, true);
            text(g, state == null ? "正在连接机器…" : state.machine(), 12, 30, 182, MUTED);
            g.fill(10, 39, 198, 40, AeUi.HILITE);
            AeUi.textFieldFrame(g, SEARCH.x(), SEARCH.y(), SEARCH.width(), SEARCH.height(), search.isFocused());
            search.setTextColor(AeUi.HILITE);
            search.render(g, (int) x, (int) y, 0);
            String[] tabs = {"可放入", "配方相关", "全部库存"};
            for (int i = 0; i < 3; i++) {
                var rect = InferencePanelLayout.tab(i); button(g, rect, tabs[i], x, y, true);
                if (i == tab) g.fill(rect.x() + 2, rect.y() + 16, rect.x() + rect.width() - 2, rect.y() + 18, ACTIVE);
            }
            var values = items();
            int visibleCount = visibleCells(values.size(), scroll);
            InferenceInventoryUi.frame(g, visibleCount);
            for (int i = 0; i < visibleCount; i++) {
                var cell = inventoryCellRect(i);
                int index = scroll * COLUMNS + i;
                InferenceInventoryUi.slot(g, cell);
                var item = values.get(index);
                resourceIcon(g, item, cell.x() + 1, cell.y() + 1);
                InferenceInventoryUi.amount(g, font, item.amount(), cell);
                if (cell.contains(x, y)) InferenceInventoryUi.hover(g, cell);
            }
            AeUi.wellScrollbar(g, WELL.x(), WELL.y(), WELL.width(), WELL.height(), ROWS, scroll,
                    (values.size() + COLUMNS - 1) / COLUMNS);
            Slot target = target();
            AeUi.hintPanel(g, 8, 249, 192, 55, target == null ? AeUi.FAINT : AeUi.ACCENT);
            text(g, target == null ? "点击机器槽位筛选可放入物品" : "已选机器槽 " + (focusSlot + 1), 24, 255, 169, TEXT);
            text(g, "左键整组 · 右键半组 · Shift 快捷转移", 12, 269, 184, TEXT);
            text(g, "滚轮滚动列表 · Shift 拖动快捷转移", 12, 281, 184, MUTED);
            text(g, busy() ? "正在同步…" : message, 12, 293, 184, online() ? TEXT : ERROR);
            ItemStack cursor = screen.getMenu().getCarried();
            if (!cursor.isEmpty() && layout.contains(mouseX, mouseY)) {
                g.pose().pushPose(); g.pose().translate(0, 0, 100);
                g.renderItem(cursor, (int) x - 8, (int) y - 8);
                g.renderItemDecorations(font, cursor, (int) x - 8, (int) y - 8);
                g.pose().popPose();
            }
            g.pose().popPose();
            Slot selectedTarget=target();
            if(selectedTarget!=null) {
                Rect bounds=slotBounds(selectedTarget);int sx=bounds.x(),sy=bounds.y();
                g.pose().pushPose();g.pose().translate(0,0,500);
                g.renderOutline(sx-1,sy-1,bounds.width()+2,bounds.height()+2,0xff57d6ce);g.pose().popPose();
            }
            var hover = itemAt(x, y);
            if (hover != null && cursor.isEmpty()) {
                g.pose().pushPose(); g.pose().translate(0, 0, 900);
                g.renderTooltip(font, List.of(Component.literal(hover.name()), Component.literal("AE 库存：" + compact(hover.amount())),
                        Component.literal(isItem(hover) ? (target()==null?"左键整组 · 右键半组 · Shift 入背包":"左键整组 · 右键半组 · Shift 入选中槽组") : "流体与化学品仅供查看")),
                        java.util.Optional.empty(), mouseX, mouseY);
                g.pose().popPose();
            }
        }
    }

    private static boolean isItem(CraftlinePayloads.InferenceItem item) {
        CraftResource resource = item == null ? null : CraftResource.parse(item.resource());
        return resource != null && resource.kind() == CraftResource.Kind.ITEM;
    }
    private static void resourceIcon(GuiGraphics g, CraftlinePayloads.InferenceItem item, int x, int y) {
        if (isItem(item)) g.renderItem(item.stack(), x, y);
        else CraftlineTerminalScreen.renderMaterialIcon(g, item.resource(), x, y);
    }
    private static void text(GuiGraphics g, String value, int x, int y, int width, int color) {
        var font = Minecraft.getInstance().font;
        g.drawString(font, font.plainSubstrByWidth(value, width), x, y, color, false);
    }
    private static void button(GuiGraphics g, Rect rect, String label, double x, double y, boolean enabled) {
        boolean hovered = enabled && rect.contains(x, y);
        AeUi.button(g, rect.x(), rect.y(), rect.width(), rect.height(), hovered, enabled);
        var font = Minecraft.getInstance().font;
        text(g, label, rect.x() + Math.max(2, (rect.width() - font.width(label)) / 2), rect.y() + (rect.height() - 8) / 2,
                rect.width() - 4, AeUi.buttonText(hovered, enabled));
    }
    private static String compact(long amount) {
        if (amount >= 1_000_000_000L) return String.format(Locale.ROOT, "%.1fB", amount / 1_000_000_000.0);
        if (amount >= 1_000_000L) return String.format(Locale.ROOT, "%.1fM", amount / 1_000_000.0);
        if (amount >= 10_000L) return String.format(Locale.ROOT, "%.1fK", amount / 1_000.0);
        return Long.toString(amount);
    }
}
