package dev.recursivecraft.client;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Compact joined magnet upgrade; native AE inventory remains interactive. */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.GAME)
public final class MagnetUpgradePanel {
    /* ── 版式真值（与设计稿一一对应，原点 = 面板面左上角）── */
    static final int PANEL_W = 176, PANEL_H = 282, PAD = 8;
    private static final int CARD1_Y = 14;
    private static final int CARD2_Y = 158;
    private static final int CARD3_Y = 220;
    private static final int BTN_H = 18;
    /** 过滤框铺满内容宽；实际标记按 8 列、3 行、18px 节距绘制。 */
    private static final int COLS = 8, ROWS = 3, PITCH = 18;
    static final int WELL_W = PANEL_W - PAD * 2, WELL_H = ROWS * PITCH + 2;
    private static final int SLIDER_W = 104;
    private static final int VALUE_X = PAD + SLIDER_W + 8, VALUE_W = 40;
    private static final int WELL_X = PAD, WELL_Y = CARD2_Y + 34;
    private static final int MAX_MARKERS = 64;
    private static int modeWidth() {
        return JoinedUpgradeSidecar.buttonWidth("gui.recursivecraft.linker_upgrade.whitelist", "gui.recursivecraft.linker_upgrade.blacklist");
    }
    private static int regionWidth() {
        return JoinedUpgradeSidecar.buttonWidth("gui.recursivecraft.accel_region.create", "gui.recursivecraft.accel_region.manage");
    }
    private static Session current;

    private MagnetUpgradePanel() {
    }

    static void attach(Screen screen, NetworkLinkerUpgradePayloads.State state) {
        if (!(screen instanceof AbstractContainerScreen<?> container)) return;
        NetworkLinkerUpgradeClient.preparePanel(screen,"magnet");
        if (current == null || current.screen != container) {
            current = new Session(container, state);
        } else {
            current.update(state);
        }
        current.open = true;
        current.shell.show();
        installFilter(screen);
        syncReserve(current);
    }

    private static void installFilter(Screen screen) {
        if (screen instanceof NativeSmeltingTerminal terminal) {
            terminal.recursivecraft$openUpgrade("magnet");
        }
    }

    /** 收起面板时把页（连同那份筛选）还回去，别让 AE 库存一直停在磁铁页那份上。 */
    private static void releaseFilter(Session session) {
        session.shell.close();
        if (session.screen instanceof NativeSmeltingTerminal terminal
                && terminal.recursivecraft$upgradePage().equals("magnet")) {
            terminal.recursivecraft$openUpgrade("");
        }
    }

    static void receive(NetworkLinkerUpgradePayloads.State state) {
        if (current == null) return;
        if (Minecraft.getInstance().screen != current.screen) return;
        current.update(state);
    }

    /** 面板是不是正挂在这个屏幕上（给回包分流用）。 */
    public static boolean isOpenOn(Screen screen) {
        return current != null && current.open && current.screen == screen;
    }

    /**
     * 收起这个屏幕上的磁铁侧车（并让 AE 原面板让回原位）。
     *
     * <p>给「切到别的升级页」用：磁铁面板是**独立侧车**，抽屉换页不会碰它 ——
     * 不主动收就会新页面 + 旧侧车同时挂在屏幕上，看起来就是「界面覆盖」。
     */
    public static void closeOn(Screen screen) {
        if (current == null || current.screen != screen || !current.open) return;
        current.open = false;
        releaseFilter(current);
        syncReserve(current);
    }

    /**
     * 面板开/关之后，让 AE 原面板**让道**（或让回原位）—— 只在这一状态真的翻了的时候重排一次。
     *
     * <p>让位的实现是既有抽屉那套：重排（{@code resize → init}）时把 {@code screen.width} 临时压掉
     * {@link JoinedUpgradeSidecar}，{@code init()} 就会把「原面板 + 缝 + 附加面板」当**一组**居中
     * （见 {@link dev.recursivecraft.mixin.MeStorageScreenCtrlClickMixin}）。
     */
    private static void syncReserve(Session session) {
        if (session.reserved == session.open) return;
        session.reserved = session.open;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.screen != session.screen) return;
        session.screen.resize(minecraft, session.screen.width, session.screen.height);
    }

    /** 面板是不是挂在这个屏幕上（夹具用：public）。 */
    public static boolean isAttachedTo(Screen screen) {
        return current != null && current.screen == screen;
    }

    /* ═══════════════════ JEI 拖放入口（JEI 插件用，别在别处调）═══════════════════ */

    public static Rect2i filterDropArea(Screen screen) {
        if (current == null || current.screen != screen || !current.open) return null;
        current.layout();
        return current.shell.rect(WELL_X, WELL_Y, WELL_W, WELL_H);
    }

    /** 面板整体（屏幕坐标）：给 JEI 当「这块被界面占了」，别把它的物品列表压上来。 */
    public static Rect2i panelArea(Screen screen) {
        if (!isOpenOn(screen)) return null;
        current.layout();
        return JoinedUpgradeSidecar.panelArea(screen);
    }

    /**
     * JEI 往过滤框里松手 = 入列。走的是**同一条**名单逻辑（服务端权威 + 虚拟标记），
     * 只是手上没有实体物品，所以不需要「把手上那件还回背包」那一步。
     */
    public static boolean dropMarker(Screen screen, ItemStack stack) {
        if (current == null || current.screen != screen || !current.open) return false;
        if (stack.isEmpty()) return false;
        var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key == null) return false;
        current.mark(key.toString(), false);
        return true;
    }

    /* ═══════════════════ 夹具入口（烟测用，别在别处调）═══════════════════ */

    public static int[][] testRects(Screen screen) {
        if (!isAttachedTo(screen)) return null;
        current.layout();
        int[][] rects = new int[12][];
        rects[0] = new int[]{current.left, current.top, PANEL_W, PANEL_H};
        for (int index = 0; index < 3; index++) {
            rects[1 + index] = new int[]{current.fx(PANEL_W - PAD - 34), current.fy(CARD1_Y + 24 + index * 22),
                    34, 24};
        }
        rects[4] = new int[]{current.fx(PAD), current.fy(124), SLIDER_W, 15};
        rects[5] = new int[]{current.fx(PAD), current.fy(150), SLIDER_W, 15};
        rects[6] = new int[]{current.fx(PANEL_W - PAD - modeWidth()), current.fy(CARD2_Y + 8), modeWidth(), BTN_H};
        rects[7] = new int[]{current.fx(WELL_X), current.fy(WELL_Y), WELL_W, WELL_H};
        rects[8] = new int[]{current.fx(WELL_X), current.fy(WELL_Y), WELL_W, WELL_H};
        rects[9] = new int[]{current.fx(PAD), current.fy(CARD3_Y + 38), regionWidth(), BTN_H};
        rects[10] = new int[]{current.fx(PAD + regionWidth() + 6), current.fy(CARD3_Y + 38), regionWidth(), BTN_H};
        rects[11] = new int[]{current.fx(JoinedUpgradeSidecar.RETURN_X), current.fy(JoinedUpgradeSidecar.RETURN_Y), JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H};
        for (int i = 0; i < rects.length; i++) {
            int[] r = rects[i];
            var scaled = current.shell.rect(r[0] - current.left - 1, r[1] - current.top - 1, r[2], r[3]);
            rects[i] = new int[]{scaled.getX(), scaled.getY(), scaled.getWidth(), scaled.getHeight()};
        }
        return rects;
    }

    /** 夹具用：面板当前状态快照（服务端那份 + 本地名单），断言用。 */
    public static String testState(Screen screen) {
        if (!isAttachedTo(screen)) return "closed";
        return "enabled=" + current.state.magnetEnabled()
                + " toAe=" + current.state.magnetToAe()
                + " nbt=" + current.state.magnetNbt()
                + " radius=" + current.state.magnetRadius()
                + " interval=" + current.state.magnetInterval()
                + " whitelist=" + current.state.magnetWhitelist()
                + " markers=" + current.markers.size()
                + " open=" + current.open;
    }

    private static boolean active(ScreenEvent event) {
        return current != null && current.open && current.screen == event.getScreen();
    }

    /* ═══════════════════ 事件 ═══════════════════ */

    @SubscribeEvent public static void onRender(ScreenEvent.Render.Post event) {
        if (active(event)) {
            current.render(event.getGuiGraphics(), (int) current.shell.mouseX(event.getMouseX()), (int) current.shell.mouseY(event.getMouseY()));
        }
    }

    @SubscribeEvent public static void onScreenClosing(ScreenEvent.Closing event) {
        if (current != null && current.screen == event.getScreen()) { current.shell.close(); current = null; }
    }

    /* ── 输入入口：**由 MEStorageScreen 的 mixin 直接调**（AE 自己覆盖了 mouseClicked，
       走 ScreenEvent 那套收不到，实测全哑 —— 项目里那个能用的抽屉也是 mixin 进 mouseClicked 的）。
       每个入口都返回「这一下归不归我」，true = 吃掉，AE 原界面不再处理。 ── */

    public static boolean handleClick(Screen screen, double x, double y, int button) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mousePressed(current.shell.mouseX(x), current.shell.mouseY(y), button);
    }

    public static boolean handleRelease(Screen screen, double x, double y, int button) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mouseReleased(current.shell.mouseX(x), current.shell.mouseY(y), button);
    }

    public static boolean handleDrag(Screen screen, double x, double y) {
        if (current == null || current.screen != screen || !current.open) return false;
        if (current.dragging == 0) return false;
        current.dragTo(current.shell.mouseX(x));
        return true;
    }

    public static boolean handleScroll(Screen screen, double x, double y, double delta) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mouseScrolled(current.shell.mouseX(x), current.shell.mouseY(y), delta);
    }

    public static boolean handleKey(Screen screen, int key, int scanCode, int modifiers) {
        if (!isOpenOn(screen)) return false;
        if (current.focusedValue() != null) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                current.commitValue(); return true;
            }
            if (key != GLFW.GLFW_KEY_ESCAPE) return current.focusedValue().keyPressed(key, scanCode, modifiers);
            current.commitValue();
        }
        if (key != GLFW.GLFW_KEY_ESCAPE) return false;
        closeOn(screen); return true;
    }

    public static boolean handleChar(Screen screen, char codePoint, int modifiers) {
        return isOpenOn(screen) && current.focusedValue() != null
                && current.focusedValue().charTyped(codePoint, modifiers);
    }

    /* ═══════════════════ 会话 ═══════════════════ */

    private static final class Session {
        final AbstractContainerScreen<?> screen;
        final JoinedUpgradeSidecar shell;
        
        NetworkLinkerUpgradePayloads.State state;
        final List<String> markers = new ArrayList<>();
        boolean open;
        /** 面板当前是否已经让 AE 原面板让过道（见 {@link #syncReserve}）。 */
        boolean reserved;

        int pendingRadius = -1, pendingInterval = -1;
        int scroll, dragging;
        int left, top;
        final EditBox radiusBox, intervalBox;

        Session(AbstractContainerScreen<?> screen, NetworkLinkerUpgradePayloads.State state) {
            this.screen = screen;
            this.shell = new JoinedUpgradeSidecar(screen, PANEL_H);
            this.state = state;
            this.markers.addAll(state.magnetFilter());
            radiusBox = valueBox("半径", state.magnetRadius());
            intervalBox = valueBox("间隔", state.magnetInterval());
        }

        private EditBox valueBox(String name, int value) {
            EditBox box = new EditBox(Minecraft.getInstance().font, 0, 0, VALUE_W, 17,
                    Component.literal(name));
            box.setMaxLength(2);
            box.setFilter(text -> text.matches("[0-9]*"));
            box.setValue(Integer.toString(value));
            return box;
        }

        void update(NetworkLinkerUpgradePayloads.State next) {
            this.state = next;
            // 服务端把值收下了 → 本地 pending 退休（不退休的话松手后会一直显示旧值）
            if (pendingRadius == next.magnetRadius()) pendingRadius = -1;
            if (pendingInterval == next.magnetInterval()) pendingInterval = -1;
            if (!radiusBox.isFocused()) radiusBox.setValue(Integer.toString(shownRadius()));
            if (!intervalBox.isFocused()) intervalBox.setValue(Integer.toString(shownInterval()));
            // 服务端那份才是真值：本地列表跟着回包重建，免得两边各留一份改分叉
            markers.clear();
            markers.addAll(next.magnetFilter());
        }

        /** 画面上该显示哪个值：拖拽中看本地 pending（跟手），否则看服务端那份。 */
        int shownRadius() {
            return pendingRadius >= 0 ? pendingRadius : state.magnetRadius();
        }

        int shownInterval() {
            return pendingInterval >= 0 ? pendingInterval : state.magnetInterval();
        }

        /* ── 落点：贴终端右边；不够宽就整体往左压（口径 A）── */
        void layout() {
            var geometry = shell.layout();
            left = geometry.x();
            top = geometry.y();
            radiusBox.setPosition(fx(VALUE_X), fy(122));
            intervalBox.setPosition(fx(VALUE_X), fy(148));
        }

        EditBox focusedValue() {
            return radiusBox.isFocused() ? radiusBox : intervalBox.isFocused() ? intervalBox : null;
        }

        void commitValue() {
            EditBox focused = focusedValue();
            if (focused == null) return;
            int value;
            try { value = Integer.parseInt(focused.getValue()); }
            catch (NumberFormatException ignored) { value = focused == radiusBox ? shownRadius() : shownInterval(); }
            if (focused == radiusBox) {
                value = Mth.clamp(value, 1, 32);
                pendingRadius = value;
                sync(state.magnetEnabled(), state.magnetNbt(), state.magnetToAe(), value,
                        shownInterval(), state.magnetWhitelist());
            } else {
                value = Mth.clamp(value, 1, 40);
                pendingInterval = value;
                sync(state.magnetEnabled(), state.magnetNbt(), state.magnetToAe(), shownRadius(),
                        value, state.magnetWhitelist());
            }
            focused.setValue(Integer.toString(value));
            focused.setFocused(false);
        }

        int fx(int x) {
            return left + 1 + x;
        }

        int fy(int y) {
            return top + 1 + y;
        }

        boolean hit(double mx, double my, int x, int y, int w, int h) {
            return mx >= fx(x) && mx < fx(x) + w && my >= fy(y) && my < fy(y) + h;
        }

        boolean inside(double mx, double my) {
            return shell.inside(mx, my);
        }

        int rowsOf(int size) {
            return size <= 0 ? 0 : (size + COLS - 1) / COLS;
        }

        int maxScroll() {
            return Math.max(0, rowsOf(markers.size()) - ROWS);
        }

        /* ── 输入 ── */

        boolean mousePressed(double mx, double my, int button) {
            layout();
            EditBox focused = focusedValue();
            if (focused != null && !(mx >= focused.getX() && mx < focused.getX() + focused.getWidth()
                    && my >= focused.getY() && my < focused.getY() + focused.getHeight())) commitValue();
            boolean inside = inside(mx, my);
            if (!inside) return false;
            if (button != 0) return true;
            if (hit(mx, my, VALUE_X - 1, 121, VALUE_W + 2, 19)) {
                intervalBox.setFocused(false); radiusBox.setFocused(true);
                radiusBox.mouseClicked(mx, my, 0); return true;
            }
            if (hit(mx, my, VALUE_X - 1, 147, VALUE_W + 2, 19)) {
                radiusBox.setFocused(false); intervalBox.setFocused(true);
                intervalBox.mouseClicked(mx, my, 0); return true;
            }
            // 返回
            if (hit(mx, my, JoinedUpgradeSidecar.RETURN_X, JoinedUpgradeSidecar.RETURN_Y, JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H)) {
                UpgradeClickSound.play();
                open = false;
                releaseFilter(this);
                syncReserve(this);   // 让 AE 原面板让回原位（终端还开着）
                return true;
            }
            // ① 三个开关（竖排，开关右对齐）
            for (int index = 0; index < 3; index++) {
                if (!hit(mx, my, PANEL_W - PAD - 34, CARD1_Y + 24 + index * 22, 34, 24)) continue;
                UpgradeClickSound.play();
                sync(index == 0 ? !state.magnetEnabled() : state.magnetEnabled(),
                        index == 2 ? !state.magnetNbt() : state.magnetNbt(),
                        index == 1 ? !state.magnetToAe() : state.magnetToAe(),
                        state.magnetRadius(), state.magnetInterval(), state.magnetWhitelist());
                return true;
            }
            // ② 模式切换（一颗按钮）
            if (hit(mx, my, PANEL_W - PAD - modeWidth(), CARD2_Y + 8, modeWidth(), BTN_H)) {
                UpgradeClickSound.play();
                syncMarkers(!state.magnetWhitelist());
                return true;
            }
            // ③ 滑条：点哪跳哪
            if (hit(mx, my, PAD, 124, SLIDER_W, 15)) {
                UpgradeClickSound.play();
                dragging = 1;
                dragTo(mx);
                return true;
            }
            if (hit(mx, my, PAD, 150, SLIDER_W, 15)) {
                UpgradeClickSound.play();
                dragging = 2;
                dragTo(mx);
                return true;
            }
            // ④ 自适应框 / 结果列表
            int cell = cellAt(mx, my);

            //   手上拿着东西 → 点框（格内或空白处）都是**加入标记**，服务端再把手上那件还回背包；

            ItemStack carried = screen.getMenu().getCarried();
            boolean carryingItem = !carried.isEmpty();
            
            if (carryingItem && cell >= 0 || carryingItem && inWell(mx, my)) {
                var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(carried.getItem());
                if (key != null) {
                    UpgradeClickSound.play();
                    mark(key.toString(), true);
                }
                return true;
            }
            if (cell >= 0) {
                UpgradeClickSound.play();
                markers.remove(cell);
                syncMarkers(state.magnetWhitelist());
                return true;
            }
            // ⑤ 消磁禁区两颗按钮：各管一件事
            if (hit(mx, my, PAD, CARD3_Y + 38, regionWidth(), BTN_H)) {
                // 选取选区：进世界框选（服务端回包会把面板收起来并切到框选模式）
                UpgradeClickSound.play();
                open = false;
                releaseFilter(this);
                syncReserve(this);
                TerminalFeaturesClient.send("demagnet", "begin", "", 0);
                return true;
            }
            if (hit(mx, my, PAD + regionWidth() + 6, CARD3_Y + 38, regionWidth(), BTN_H)) {
                // 管理选区：开消磁区域列表（AE 面板：启用/禁用/重命名/删除）
                UpgradeClickSound.play();
                TerminalFeaturesClient.open("demagnet");
                return true;
            }
            return true;   // 面板内空白也吃掉，不透给原界面
        }

        boolean mouseReleased(double mx, double my, int button) {
            if (dragging == 0) return false;
            // 松手补一发"最终值"（force）：拖到一半又拖回服务端当前值、而中间那几包还在飞的时候，
            // 去重会把这一下吞掉，服务端就停在中间那个值上了。
            if (dragging == 1) dragRadius(sliderRadius(mx), true);
            else dragInterval(sliderInterval(mx), true);
            dragging = 0;
            return true;
        }

        /**
         * 拖拽中：**立刻跟手**。①本地 pending 值马上参与绘制；②按值去重立刻发包
         * （半径 1..32、间隔 1..40，所以一次拖到底最多也就 31 / 39 包，不是每像素一包）。
         */
        void dragTo(double mx) {
            if (dragging == 1) dragRadius(sliderRadius(mx), false);
            if (dragging == 2) dragInterval(sliderInterval(mx), false);
        }

        void dragRadius(int value, boolean force) {
            if (!force && value == shownRadius()) return;
            pendingRadius = value;
            sync(state.magnetEnabled(), state.magnetNbt(), state.magnetToAe(), value,
                    shownInterval(), state.magnetWhitelist());
        }

        void dragInterval(int value, boolean force) {
            if (!force && value == shownInterval()) return;
            pendingInterval = value;
            sync(state.magnetEnabled(), state.magnetNbt(), state.magnetToAe(), shownRadius(),
                    value, state.magnetWhitelist());
        }

        int sliderRadius(double mx) {
            return Mth.clamp(1 + (int) Math.round(AeScaleSlider.ratio(mx, fx(PAD) + 4, SLIDER_W - 8) * 31), 1, 32);
        }

        int sliderInterval(double mx) {
            return Mth.clamp(1 + (int) Math.round(AeScaleSlider.ratio(mx, fx(PAD) + 4, SLIDER_W - 8) * 39), 1, 40);
        }

        boolean mouseScrolled(double mx, double my, double delta) {
            layout();
            if (!inside(mx, my)) return false;
            int step = -(int) Math.signum(delta);
            if (step != 0 && mx >= fx(WELL_X) && mx < fx(WELL_X) + WELL_W
                    && my >= fy(WELL_Y) && my < fy(WELL_Y) + WELL_H) {
                scroll = Mth.clamp(scroll + step, 0, maxScroll());
            }
            return true;   // 面板范围里滚轮一律吃掉，避免把底下的物品格滚起来
        }

        int cellAt(double mx, double my) {
            int wx = fx(WELL_X), wy = fy(WELL_Y);
            if (mx < wx + 1 || mx >= wx + WELL_W - 1) return -1;
            if (my < wy + 1 || my >= wy + 1 + ROWS * PITCH) return -1;
            int col = (int) ((mx - (wx + 1)) / PITCH);
            int row = (int) ((my - (wy + 1)) / PITCH);
            if (col >= COLS) return -1;
            int index = (scroll + row) * COLS + col;
            int size = markers.size();
            return index >= 0 && index < size ? index : -1;
        }

        /** 点是不是落在自适应框矩形里（含空白处：采矿机允许"拿着东西点空白也算投递"）。 */
        boolean inWell(double mx, double my) {
            int wx = fx(WELL_X), wy = fy(WELL_Y);
            return mx >= wx && mx < wx + WELL_W && my >= wy && my < wy + WELL_H;
        }

        /** 把一条资源写进名单（已有就不重复；上限 64，与采矿机一致）。 */
        void mark(String id) {
            mark(id, false);
        }

        void mark(String id, boolean returnCarried) {
            if (id == null || id.isBlank()) return;
            if (!markers.contains(id) && markers.size() < MAX_MARKERS) markers.add(id);
            syncMarkers(state.magnetWhitelist(), returnCarried);
        }

        /** 资源 wire → 名单里存的那个 id（与 {@link MarkerScreen} 同一口径）。 */
        static String resourceId(String wire) {
            CraftResource parsed = CraftResource.parse(wire);
            return parsed == null ? wire : parsed.id().toString();
        }

        void sync(boolean enabled, boolean nbt, boolean toAe, int radius, int interval,
                  boolean whitelist) {
            sync(enabled, nbt, toAe, radius, interval, whitelist, markers);
        }

        void syncMarkers(boolean whitelist) {
            syncMarkers(whitelist, false);
        }

        void syncMarkers(boolean whitelist, boolean returnCarried) {
            sync(state.magnetEnabled(), state.magnetNbt(), state.magnetToAe(), state.magnetRadius(),
                    state.magnetInterval(), whitelist, markers, returnCarried);
        }

        void sync(boolean enabled, boolean nbt, boolean toAe, int radius, int interval,
                  boolean whitelist, List<String> filter) {
            sync(enabled, nbt, toAe, radius, interval, whitelist, filter, false);
        }

        void sync(boolean enabled, boolean nbt, boolean toAe, int radius, int interval,
                  boolean whitelist, List<String> filter, boolean returnCarried) {
            // ★ Configure 的字段顺序是 (page, action, value, number)：整串参数必须放 **value**、
            // action 固定 "magnet"（服务端 belongs 判定要求 action 以 magnet 开头，塞错位置整包被丢，
            // 表现就是"点了没反应"——夹具抓到的就是这个）。
            // number 现在兼作「这一下是把手上的物品投进过滤框吗」的标志位（见 mark(id, true)）。
            String value = enabled + "|" + nbt + "|" + toAe + "|" + Mth.clamp(radius, 1, 32) + "|"
                    + Mth.clamp(interval, 1, 40) + "|" + whitelist + "|"
                    + String.join(",", filter);
            PacketDistributor.sendToServer(
                    new NetworkLinkerUpgradePayloads.Configure("magnet", "magnet", value,
                            returnCarried ? 1 : 0));
        }

        /* ── 绘制 ── */

        private void separator(GuiGraphics g, int y) {
            g.fill(fx(PAD), fy(y), fx(PANEL_W - PAD), fy(y) + 1, AeUi.HILITE);
        }
        private void text(GuiGraphics g, String key, int x, int y, Object... args) {
            JoinedUpgradeSidecar.drawText(g, Component.translatable(key, args).getString(), fx(x), fy(y), AeUi.TEXT);
        }
        void render(GuiGraphics g, int mouseX, int mouseY) {
            layout();
            var font = Minecraft.getInstance().font;
            shell.begin(g);
            g.renderItem(new ItemStack(dev.recursivecraft.content.ModContent.VIRTUAL_UPGRADES.get(
                    dev.recursivecraft.content.NetworkLinkerUpgradeData.Upgrade.MAGNET).get()), fx(PAD), fy(10));
            text(g, "gui.recursivecraft.linker_upgrade.magnet", PAD + 22, JoinedUpgradeSidecar.headerTextY(10));
            JoinedUpgradeSidecar.returnButton(g, fx(JoinedUpgradeSidecar.RETURN_X), fy(JoinedUpgradeSidecar.RETURN_Y),
                    hit(mouseX, mouseY, JoinedUpgradeSidecar.RETURN_X, JoinedUpgradeSidecar.RETURN_Y, JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H));
            separator(g, 33);
            renderSettings(g, font, mouseX, mouseY);
            renderFilter(g, font, mouseX, mouseY);
            renderRegions(g, font, mouseX, mouseY);
            shell.end(g);
        }

        /** 卡片①：左列三开关（竖排、开关右对齐）+ 亮线分隔 + 右列半径/间隔滑条。 */
        private void renderSettings(GuiGraphics g, net.minecraft.client.gui.Font font, int mouseX, int mouseY) {
            String[] keys = {"magnet_enabled", "magnet_to_ae", "magnet_nbt"};
            boolean[] values = {state.magnetEnabled(), state.magnetToAe(), state.magnetNbt()};
            for (int i = 0; i < keys.length; i++) {
                int y = CARD1_Y + 24 + i * 22;
                text(g, "gui.recursivecraft.compact." + keys[i], PAD, y + 6);
                JoinedUpgradeSidecar.toggleRow(g, fx(PANEL_W - PAD - 34), fy(y), values[i],
                        hit(mouseX, mouseY, PANEL_W - PAD - 34, y, 34, 24));
            }
            text(g, "gui.recursivecraft.magnet.radius", PAD, 111);
            AeUpgradeStyle.inset(g, fx(VALUE_X - 1), fy(121), VALUE_W + 2, 19, radiusBox.isFocused());
            slider(g, fx(PAD), fy(124), SLIDER_W, shownRadius(), 1, 32, hit(mouseX, mouseY, PAD, 124, SLIDER_W, 15));
            if (!radiusBox.isFocused()) radiusBox.setValue(Integer.toString(shownRadius()));
            radiusBox.render(g, mouseX, mouseY, 0);
            text(g, "gui.recursivecraft.magnet.interval", PAD, 137);
            AeUpgradeStyle.inset(g, fx(VALUE_X - 1), fy(147), VALUE_W + 2, 19, intervalBox.isFocused());
            slider(g, fx(PAD), fy(150), SLIDER_W, shownInterval(), 1, 40, hit(mouseX, mouseY, PAD, 150, SLIDER_W, 15));
            if (!intervalBox.isFocused()) intervalBox.setValue(Integer.toString(shownInterval()));
            intervalBox.render(g, mouseX, mouseY, 0);
        }

        private void renderFilter(GuiGraphics g, net.minecraft.client.gui.Font font, int mouseX, int mouseY) {
            text(g, "gui.recursivecraft.magnet.filter", PAD, CARD2_Y + 15);
            int modeX = PANEL_W - PAD - modeWidth();
            button(g, font, mouseX, mouseY, modeX, CARD2_Y + 8, modeWidth(),
                    state.magnetWhitelist() ? "gui.recursivecraft.linker_upgrade.whitelist" : "gui.recursivecraft.linker_upgrade.blacklist");
            renderWell(g, font, mouseX, mouseY);
        }

        /** 自适应框：空态只有框底，有标记才长格；白框只贴用到的行列。 */
        private void renderWell(GuiGraphics g, net.minecraft.client.gui.Font font,
                                int mouseX, int mouseY) {
            int wx = fx(WELL_X), wy = fy(WELL_Y);
            AeUi.wellFrame(g, wx, wy, WELL_W, WELL_H);
            for (int index = 0; index < markers.size(); index++) {
                int row = index / COLS - scroll;
                if (row < 0 || row >= ROWS) continue;
                int cellX = wx + 1 + (index % COLS) * PITCH, cellY = wy + 1 + row * PITCH;
                AeUi.slotFrame(g, cellX, cellY, AeUi.PANEL);
                UpgradeResourceIcons.draw(g, markers.get(index), cellX + 1, cellY + 1);
                if (mouseX >= cellX && mouseX < cellX + PITCH && mouseY >= cellY
                        && mouseY < cellY + PITCH) {
                    g.fill(cellX, cellY, cellX + PITCH, cellY + PITCH, 0x33FFFFFF);
                }
            }
            AeUi.wellScrollbar(g, wx, wy, WELL_W, WELL_H, ROWS, scroll, rowsOf(markers.size()));
        }

        /** 卡片③：消磁禁区 —— 两颗按钮，各管一件事（本次硬要求）。 */
        private void renderRegions(GuiGraphics g, net.minecraft.client.gui.Font font, int mouseX, int mouseY) {
            separator(g, CARD3_Y + 32);
            button(g, font, mouseX, mouseY, PAD, CARD3_Y + 38, regionWidth(), "gui.recursivecraft.accel_region.create");
            button(g, font, mouseX, mouseY, PAD + regionWidth() + 6, CARD3_Y + 38, regionWidth(), "gui.recursivecraft.accel_region.manage");
        }

        private void button(GuiGraphics g, net.minecraft.client.gui.Font font, int mouseX,
                            int mouseY, int x, int y, int w, String key) {
            boolean hover = hit(mouseX, mouseY, x, y, w, BTN_H);
            AeUi.button(g, fx(x), fy(y), w, BTN_H, hover);
            Component label = Component.translatable(key);
            g.drawString(font, label, fx(x) + (w - font.width(label)) / 2, fy(y + (BTN_H - 8) / 2 - 2),
                    AeUi.buttonText(hover, true), false);
        }

        /** Recessed track and its existing inner margins, with the shared compact thumb. */
        private void slider(GuiGraphics g, int x, int y, int w, int value, int min, int max,
                            boolean hover) {
            int knobX = AeScaleSlider.thumb(x + 4, w - 8, (value - min) / (double) (max - min));
            g.fill(x, y + 4, x + w, y + 9, AeUi.EDGE);
            g.fill(x + 1, y + 5, x + w - 1, y + 8, AeUi.SUNK);
            g.fill(x + 1, y + 5, knobX + AeUi.SLIDER_KNOB_WIDTH / 2, y + 8, AeUi.ACCENT);
            AeUi.sliderKnob(g, knobX, AeScaleSlider.knobY(y + 4, 5), hover, true);
        }
    }
}

