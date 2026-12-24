package dev.recursivecraft.client;

import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import dev.recursivecraft.runtime.CraftResource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Compact joined lighting upgrade; native AE inventory remains interactive. */
@EventBusSubscriber(modid = dev.recursivecraft.RecursiveCraftMod.MOD_ID, value = Dist.CLIENT)
public final class LightingUpgradePanel {
    /* ── 版式真值（原点 = 面板面左上角），间距照磁铁那块的卡片节奏 ── */
    static final int PANEL_W = 176;
    private static final int PANEL_H = 236;
    private static final int PAD = 8;
    /** 卡片③「检测参数」：四行 —— 检测范围 / 检测 CD / 检测阈值 / 放置范围。 */
    private static final int PARAM_ROW_H = 28;
    private static final int PARAM_X = PAD, PARAM_W = PANEL_W - PAD * 2;
    private static final int PARAM_TRACK_W = 108, PARAM_BOX_X = 124, PARAM_BOX_W = 44;
    private static final int TOGGLE_HIT_W = 34, TOGGLE_HIT_H = 24;
    /**
     * 卡片③那四行参数：文案键 / 服务端动作 / 取值范围。
     *
     * <p>四行的画法与交互**完全一样**（标签 + 右侧读数 + 下面一条滑条），所以做成一张表，
     * 免得四份手抄的坐标与范围各走各的。
     */
    private record Param(String labelKey, String action, int min, int max) {
    }

    private static final Param[] PARAMS = {
            new Param("gui.recursivecraft.lighting.range", "light_radius", 1, 8),
            new Param("gui.recursivecraft.lighting.cd", "light_interval", 5, 200),
            new Param("gui.recursivecraft.lighting.threshold", "light_threshold", 0, 7),
            new Param("gui.recursivecraft.lighting.place", "light_place", 1, 8),
    };
    private static Session current;

    private LightingUpgradePanel() {
    }

    /** 挂上并**打开**面板（唯一调用点：{@code NetworkLinkerUpgradeClient} 里点了照明页签那条回包）。 */
    static void attach(Screen screen, NetworkLinkerUpgradePayloads.State state) {
        if (!(screen instanceof AbstractContainerScreen<?> container)) return;
        NetworkLinkerUpgradeClient.preparePanel(screen,"lighting");
        if (current == null || current.screen != container) current = new Session(container, state);
        else current.update(state);
        current.open = true;
        current.shell.show();
        installFilter(screen);
        syncReserve(current);
    }

    private static void installFilter(Screen screen) {
        if (screen instanceof NativeSmeltingTerminal terminal) {
            terminal.recursivecraft$openUpgrade("lighting");
        }
    }

    /** 收起面板时把页（连同那份筛选）还原掉，别让 AE 库存一直只列光源。 */
    private static void releaseFilter(Session session) {
        session.shell.close();
        if (session.screen instanceof NativeSmeltingTerminal terminal
                && terminal.recursivecraft$upgradePage().equals("lighting")) {
            terminal.recursivecraft$openUpgrade("");
        }
    }

    static void receive(NetworkLinkerUpgradePayloads.State state) {
        if (current == null) return;
        if (Minecraft.getInstance().screen != current.screen) return;
        current.update(state);
    }

    public static boolean isOpenOn(Screen screen) {
        return current != null && current.open && current.screen == screen;
    }

    /** 切到别的升级页时收起来（与磁铁面板同一条口径，见 {@code MagnetUpgradePanel#closeOn}）。 */
    public static void closeOn(Screen screen) {
        if (current == null || current.screen != screen || !current.open) return;
        current.commitFocused();
        current.open = false;
        releaseFilter(current);
        syncReserve(current);
    }

    private static void syncReserve(Session session) {
        if (session.reserved == session.open) return;
        session.reserved = session.open;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.screen != session.screen) return;
        session.screen.resize(minecraft, session.screen.width, session.screen.height);
    }

    /* ── 输入入口（由 AE 终端那几个 mixin 直接调）── */

    public static boolean handleClick(Screen screen, double x, double y, int button) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mousePressed(current.shell.mouseX(x), current.shell.mouseY(y), button);
    }

    public static boolean handleKey(Screen screen, int key, int scanCode, int modifiers) {
        if (current == null || current.screen != screen || !current.open) return false;
        if (current.editKey(key, scanCode, modifiers)) return true;
        if (key != org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) return false;
        current.open = false;
        releaseFilter(current);
        syncReserve(current);
        return true;
    }

    public static boolean handleChar(Screen screen, char character, int modifiers) {
        return current != null && current.screen == screen && current.open
                && current.editChar(character, modifiers);
    }

    /** 参数滑条的拖动 / 松手：与磁铁面板一样注入到 {@code AbstractContainerScreen} 上。 */
    public static boolean handleDrag(Screen screen, double x, double y) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mouseDragged(current.shell.mouseX(x), 0);
    }

    public static boolean handleRelease(Screen screen, double x, double y, int button) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mouseReleased(current.shell.mouseX(x), button);
    }

    /** 渲染：挂在 {@code ScreenEvent.Render.Post} 上（与磁铁面板同一条路，不注入 AE 的绘制）。 */
    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (current == null || !current.open || current.screen != event.getScreen()) return;
        current.render(event.getGuiGraphics(), (int) current.shell.mouseX(event.getMouseX()), (int) current.shell.mouseY(event.getMouseY()));
    }

    /** 终端关掉就把会话丢掉（与磁铁面板同一条），免得留着一个指向死屏幕的 open 会话。 */
    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (current != null && current.screen == event.getScreen()) {
            current.commitFocused(); current.shell.close(); current = null;
        }
    }

    private static final class Session {
        final AbstractContainerScreen<?> screen;
        final JoinedUpgradeSidecar shell;
        NetworkLinkerUpgradePayloads.State state;
        boolean open, reserved;
        int left, top;
        /** 拖拽中的参数行（0..3，-1 = 没在拖）+ 待发值（跟手用；服务端回包后才退休）。 */
        int draggingParam = -1, pendingParam = -1, pendingRow = -1;
        final CompactUpgradeEditBox[] boxes = new CompactUpgradeEditBox[PARAMS.length];

        Session(AbstractContainerScreen<?> screen, NetworkLinkerUpgradePayloads.State state) {
            this.screen = screen;
            this.shell = new JoinedUpgradeSidecar(screen, PANEL_H);
            this.state = state;
            for (int row = 0; row < boxes.length; row++) {
                boxes[row] = new CompactUpgradeEditBox(PARAM_BOX_W - 8, 10, Component.literal("数值"));
                boxes[row].setFilter(value -> value.matches("[0-9]*"));
                boxes[row].setMaxLength(3);
                boxes[row].setValue(Integer.toString(valueOf(state, row)));
            }
        }

        void update(NetworkLinkerUpgradePayloads.State next) {
            this.state = next;
            for (int row = 0; row < boxes.length; row++) {
                if (!boxes[row].isFocused() && row != draggingParam)
                    boxes[row].setValue(Integer.toString(shownParam(row)));
            }
            // 服务端把值收下了 → 本地 pending 退休（规范 07 §2.C：否则松手会跳回旧值）
            if (pendingRow >= 0 && pendingParam >= 0
                    && valueOf(next, pendingRow) == pendingParam) {
                pendingParam = -1;
                pendingRow = -1;
            }
        }

        /** 一行参数的当前值（拖拽中读待发值）。 */
        private int shownParam(int row) {
            if (row == pendingRow && pendingParam >= 0) return pendingParam;
            return valueOf(state, row);
        }

        private static int valueOf(NetworkLinkerUpgradePayloads.State state, int row) {
            return switch (row) {
                case 0 -> state.lightRadius();
                case 1 -> state.lightInterval();
                case 2 -> state.lightThreshold();
                default -> state.lightPlaceRange();
            };
        }

        void layout() {
            var geometry = shell.layout();
            left = geometry.x();
            top = geometry.y();
            for (int row = 0; row < boxes.length; row++)
                boxes[row].setPosition(fx(PARAM_BOX_X + 4), fy(paramY(row) + 8));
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

        boolean inside(double mouseX, double mouseY) {
            return shell.inside(mouseX, mouseY);
        }

        boolean mousePressed(double mx, double my, int button) {
            layout();
            if (!inside(mx, my)) return false;
            // 面板内一律吃掉，不透给 AE
            if (button != 0) return true;
            if (hit(mx, my, JoinedUpgradeSidecar.RETURN_X, JoinedUpgradeSidecar.RETURN_Y, JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H)) {
                UpgradeClickSound.play();
                open = false;
                releaseFilter(this);
                syncReserve(this);
                return true;
            }
            // ① 自动照明开关
            if (hit(mx, my, PANEL_W - PAD - TOGGLE_HIT_W, 38, TOGGLE_HIT_W, TOGGLE_HIT_H)) {
                UpgradeClickSound.play();
                configure("light_enabled", "", state.lightEnabled() ? 0 : 1);
                return true;
            }
            // ② 光源标记槽：空手 = 清空，手上有东西 = 标记（不消耗，服务端把手上那件还回背包）
            if (hit(mx, my, PAD, 82, 18, 18)) {
                UpgradeClickSound.play();
                if (screen.getMenu().getCarried().isEmpty()) configure("light_clear", "", 0);
                else PacketDistributor.sendToServer(
                        new NetworkLinkerUpgradePayloads.PlaceCarried("lighting", "filter", 0));
                return true;
            }
            // ③ 卡片③那四行参数：点哪跳哪（按下即发值），拖动由 mouseDragged 接着跟手
            for (int row = 0; row < PARAMS.length; row++) {
                boolean inBox = hit(mx, my, PARAM_BOX_X, paramY(row) + 4, PARAM_BOX_W, 18);
                if (boxes[row].isFocused() && !inBox) commitBox(row);
                if (inBox) {
                    boxes[row].setFocused(true);
                    boxes[row].mouseClicked(mx, my, button);
                    return true;
                }
                if (!hit(mx, my, PARAM_X, paramY(row) + 7, PARAM_TRACK_W, 16)) continue;
                UpgradeClickSound.play();
                draggingParam = row;
                dragParam(row, mx, true);
                return true;
            }
            return true;
        }

        boolean mouseDragged(double mx, int button) {
            if (draggingParam < 0 || button != 0) return false;
            dragParam(draggingParam, mx, false);
            return true;
        }

        /** 松手补一发「最终值」：拖到一半又拖回服务端当前值时会去重掉最后那一下。 */
        boolean mouseReleased(double mx, int button) {
            if (draggingParam < 0 || button != 0) return false;
            int row = draggingParam;
            draggingParam = -1;
            dragParam(row, mx, true);
            return true;
        }

        /** 一行参数滑条的面坐标 y（标签那一行）。 */
        private static int paramY(int row) {
            return 114 + row * PARAM_ROW_H;
        }

        /** 条上的横坐标 → 值（纯函数，绘制与命中测试共用）。 */
        private static int paramAt(int row, double localX) {
            Param param = PARAMS[row];
            double ratio = AeScaleSlider.ratio(localX, PARAM_X, PARAM_TRACK_W);
            return param.min() + (int) Math.round(Math.clamp(ratio, 0d, 1d) * (param.max() - param.min()));
        }

        private static int paramThumb(int row, int value) {
            Param param = PARAMS[row];
            int span = Math.max(1, param.max() - param.min());
            return AeScaleSlider.thumb(PARAM_X, PARAM_TRACK_W, (value - param.min()) / (double) span);
        }

        /** 拖拽 / 点按共用：值变了才发包（按值去重）；force 用于按下与松手。 */
        private void dragParam(int row, double mouseX, boolean force) {
            int value = paramAt(row, mouseX - (left + 1));
            if (!force && value == shownParam(row)) return;
            pendingParam = value;
            pendingRow = row;
            configure(PARAMS[row].action(), "", value);
        }

        private void configure(String action, String value, int number) {
            PacketDistributor.sendToServer(
                    new NetworkLinkerUpgradePayloads.Configure("lighting", action, value, number));
        }
        private void commitBox(int row) {
            boxes[row].setFocused(false);
            int value = shownParam(row);
            try { value = Integer.parseInt(boxes[row].getValue()); } catch (NumberFormatException ignored) { }
            value = Math.clamp(value, PARAMS[row].min(), PARAMS[row].max());
            boxes[row].setValue(Integer.toString(value));
            pendingParam = value;
            pendingRow = row;
            configure(PARAMS[row].action(), "", value);
        }
        boolean editKey(int key, int scan, int modifiers) {
            for (int row = 0; row < boxes.length; row++) if (boxes[row].isFocused()) {
                if (key == 257 || key == 335 || key == 256) commitBox(row);
                else boxes[row].keyPressed(key, scan, modifiers);
                return true;
            }
            return false;
        }
        void commitFocused() {
            for (int row = 0; row < boxes.length; row++) if (boxes[row].isFocused()) commitBox(row);
        }
        boolean editChar(char character, int modifiers) {
            for (CompactUpgradeEditBox box : boxes) if (box.isFocused())
                return box.charTyped(character, modifiers);
            return false;
        }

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
            g.renderItem(ModContentIcon.light(), fx(PAD), fy(10));
            text(g, "gui.recursivecraft.linker_upgrade.lighting", PAD + 22, JoinedUpgradeSidecar.headerTextY(10));
            JoinedUpgradeSidecar.returnButton(g, fx(JoinedUpgradeSidecar.RETURN_X), fy(JoinedUpgradeSidecar.RETURN_Y),
                    hit(mouseX, mouseY, JoinedUpgradeSidecar.RETURN_X, JoinedUpgradeSidecar.RETURN_Y, JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H));
            separator(g, 33);
            text(g, "gui.recursivecraft.compact.lighting_enabled", PAD, 44);
            JoinedUpgradeSidecar.toggleRow(g, fx(PANEL_W - PAD - TOGGLE_HIT_W), fy(38), state.lightEnabled(),
                    hit(mouseX, mouseY, PANEL_W - PAD - TOGGLE_HIT_W, 38, TOGGLE_HIT_W, TOGGLE_HIT_H));
            separator(g, 66);
            text(g, "gui.recursivecraft.lighting.source", PAD, 71);
            AeUi.slotFrame(g, fx(PAD), fy(82), AeUi.PANEL);
            ItemStack item = icon(state.lightSource());
            if (!item.isEmpty()) g.renderItem(item, fx(PAD + 1), fy(83));
            String name = item.isEmpty() ? "" : item.getHoverName().getString();
            g.drawString(font, font.plainSubstrByWidth(name, PANEL_W - PAD * 2 - 24), fx(PAD + 24), fy(87), AeUi.TEXT, false);
            separator(g, 106);
            for (int row = 0; row < PARAMS.length; row++) {
                Param param = PARAMS[row];
                int y = paramY(row), value = shownParam(row);
                text(g, param.labelKey(), PARAM_X, y);
                AeUpgradeStyle.inset(g, fx(PARAM_X), fy(y + 12), PARAM_TRACK_W, 5, false);
                int thumb = fx(paramThumb(row, value));
                g.fill(fx(PARAM_X) + 1, fy(y + 13), thumb + AeUi.SLIDER_KNOB_WIDTH / 2,
                        fy(y + 16), AeUpgradeStyle.ACCENT);
                AeUi.sliderKnob(g, thumb, fy(y + 12 - (AeUi.SLIDER_KNOB_HEIGHT - 5) / 2),
                        draggingParam == row || hit(mouseX, mouseY, PARAM_X, y + 7, PARAM_TRACK_W, 16), true);
                AeUpgradeStyle.inset(g, fx(PARAM_BOX_X), fy(y + 4), PARAM_BOX_W, 18, boxes[row].isFocused());
                boxes[row].render(g, mouseX, mouseY, 0);
            }
            shell.end(g);
        }

        private ItemStack icon(String wire) {
            CraftResource resource = CraftResource.parse(wire);
            if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return ItemStack.EMPTY;
            return resource.itemStack(screen.getMinecraft().level.registryAccess());
        }
    }

    /** 标题左侧那颗图标：就是照明升级对应的物品（灯笼），与左侧页签那颗同源。 */
    private static final class ModContentIcon {
        static ItemStack light() {
            return Items.LANTERN.getDefaultInstance();
        }
    }
}
