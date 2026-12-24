package dev.recursivecraft.client;

import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import dev.recursivecraft.runtime.ExperienceMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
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

/** Compact joined experience upgrade; native AE inventory remains interactive. */
@EventBusSubscriber(modid = dev.recursivecraft.RecursiveCraftMod.MOD_ID, value = Dist.CLIENT)
public final class ExperienceUpgradePanel {
    static final int PANEL_W = 176;
    private static final int PANEL_H = 142;
    private static final int PAD = 8;
    /** 拖动条量程上限：常用区间 0–100，更高的值直接改右边的数字框（与旧控件同口径）。 */
    private static final int DRAG_MAX = 100;
    private static final int TRACK_X = PAD, TRACK_W = 100, TRACK_H = 5;
    private static final int BOX_W = 52, BOX_H = 18;

    private static Session current;

    private ExperienceUpgradePanel() {
    }

    static void attach(Screen screen, NetworkLinkerUpgradePayloads.State state) {
        if (!(screen instanceof AbstractContainerScreen<?> container)) return;
        NetworkLinkerUpgradeClient.preparePanel(screen,"experience");
        if (current == null || current.screen != container) current = new Session(container, state);
        else current.update(state);
        current.open = true;
        current.shell.show();
        installFilter(screen);
        syncReserve(current);
    }

    /** 经验页那支筛选会把 AE 库存筛成「经验流体」；不装就会留着上一页的筛选（同照明那条口径）。 */
    private static void installFilter(Screen screen) {
        if (screen instanceof NativeSmeltingTerminal terminal) {
            terminal.recursivecraft$openUpgrade("experience");
        }
    }

    private static void releaseFilter(Session session) {
        session.shell.close();
        if (session.screen instanceof NativeSmeltingTerminal terminal
                && terminal.recursivecraft$upgradePage().equals("experience")) {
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

    public static void closeOn(Screen screen) {
        if (current == null || current.screen != screen || !current.open) return;
        current.blur();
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

    public static boolean handleDrag(Screen screen, double x, double y) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mouseDragged(current.shell.mouseX(x));
    }

    public static boolean handleRelease(Screen screen, double x, double y, int button) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mouseReleased(current.shell.mouseX(x), button);
    }

    public static boolean handleKey(Screen screen, int key, int scanCode, int modifiers) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.keyPressed(key, scanCode, modifiers);
    }

    public static boolean handleChar(Screen screen, char codePoint, int modifiers) {
        if (current == null || current.screen != screen || !current.open) return false;
        if (!current.box.isFocused()) return false;
        current.box.charTyped(codePoint, modifiers);
        return true;
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (current == null || !current.open || current.screen != event.getScreen()) return;
        current.render(event.getGuiGraphics(), (int) current.shell.mouseX(event.getMouseX()), (int) current.shell.mouseY(event.getMouseY()));
    }

    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (current != null && current.screen == event.getScreen()) {
            current.blur();
            current.shell.close();
            current = null;
        }
    }

    private static final class Session {
        final AbstractContainerScreen<?> screen;
        final JoinedUpgradeSidecar shell;
        final EditBox box;
        NetworkLinkerUpgradePayloads.State state;
        boolean open, reserved, dragging;
        int left, top;
        /** 拖动中的等级（跟手用；松手才发包）。 */
        int value;

        Session(AbstractContainerScreen<?> screen, NetworkLinkerUpgradePayloads.State state) {
            this.screen = screen;
            this.shell = new JoinedUpgradeSidecar(screen, PANEL_H);
            this.state = state;
            this.value = state.xpLevel();
            this.box = new CompactUpgradeEditBox(BOX_W - 8, 9,
                    Component.translatable("gui.recursivecraft.linker_upgrade.xp_level"));
            box.setBordered(false);
            box.setTextColor(AeUi.TEXT);
            box.setMaxLength(String.valueOf(ExperienceMath.MAX_LEVEL).length());
            box.setFilter(text -> text.matches("[0-9]*"));
            box.setValue(Integer.toString(value));
        }

        void update(NetworkLinkerUpgradePayloads.State next) {
            this.state = next;
            // 没在拖、也没在输入时，跟着服务端那份走（夹取后的真值要看得见）
            if (!dragging && !box.isFocused() && next.xpLevel() != value) {
                value = next.xpLevel();
                box.setValue(Integer.toString(value));
            }
        }

        void layout() {
            var geometry = shell.layout();
            left = geometry.x();
            top = geometry.y();
            box.setX(fx(boxX()) + 4);
            box.setY(fy(boxY()) + 5);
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

        /** 拖动条 y（面坐标）。 */
        private static int trackY() {
            return 110;
        }

        private static int boxY() {
            return trackY() - (BOX_H - TRACK_H) / 2;
        }

        private static int boxX() {
            return PANEL_W - PAD - BOX_W;
        }

        /** 横坐标 → 等级（纯函数，绘制与命中测试共用；点哪跳哪）。 */
        private static int levelAt(double localX) {
            double ratio = AeScaleSlider.ratio(localX, TRACK_X, TRACK_W);
            return (int) Math.round(Math.clamp(ratio, 0d, 1d) * DRAG_MAX);
        }

        private int thumb() {
            int shown = Math.clamp(value, 0, DRAG_MAX);
            return AeScaleSlider.thumb(fx(TRACK_X), TRACK_W, shown / (double) DRAG_MAX);
        }

        /** 数字框 / 滑条把改动交给服务端：动作就是老的 {@code xp}。 */
        private void commit(int level) {
            int clamped = Math.clamp(level, 0, ExperienceMath.MAX_LEVEL);
            value = clamped;
            box.setValue(Integer.toString(clamped));
            PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure("experience", "xp", "", clamped));
        }

        void blur() {
            if (box.isFocused()) {
                box.setFocused(false);
                commit(parse());
            }
        }

        private int parse() {
            try {
                return Integer.parseInt(box.getValue());
            } catch (NumberFormatException ignored) {
                return value;
            }
        }

        boolean mousePressed(double mx, double my, int button) {
            layout();
            if (!inside(mx, my)) { blur(); return false; }
            if (button != 0) return true;
            if (hit(mx, my, JoinedUpgradeSidecar.RETURN_X, JoinedUpgradeSidecar.RETURN_Y, JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H)) {
                UpgradeClickSound.play();
                blur();
                open = false;
                releaseFilter(this);
                syncReserve(this);
                return true;
            }
            // ① 数字框：点进去直接改（回车 / 失焦提交）
            int bx = boxX();
            boolean inBox = hit(mx, my, bx, boxY(), BOX_W, BOX_H);
            if (box.isFocused() && !inBox) blur();
            box.setFocused(inBox);
            if (inBox) {
                UpgradeClickSound.play();
                box.mouseClicked(Math.max(box.getX(), Math.min(mx, box.getX() + box.getWidth() - 1)),
                        box.getY() + 4, 0);
                return true;
            }
            // ② 拖动条：按下即跳值 + 拖动跟手，松手才发包
            if (hit(mx, my, TRACK_X, trackY() - 6, TRACK_W, 17)) {
                UpgradeClickSound.play();
                dragging = true;
                value = levelAt(mx - (left + 1));
                box.setValue(Integer.toString(value));
                return true;
            }
            return true;
        }

        boolean mouseReleased(double mx, int button) {
            if (!dragging || button != 0) return false;
            dragging = false;
            commit(value);
            return true;
        }

        /** 拖动跟手：这一帧就把把手与数字框都挪到鼠标那格。 */
        boolean mouseDragged(double mx) {
            if (!dragging) return false;
            value = levelAt(mx - (left + 1));
            box.setValue(Integer.toString(value));
            return true;
        }

        boolean keyPressed(int key, int scanCode, int modifiers) {
            if (box.isFocused()) {
                if (key == 257 || key == 335 || key == 256) {
                    blur();
                    return true;
                }
                box.keyPressed(key, scanCode, modifiers);
                return true;
            }
            if (key != org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) return false;
            open = false;
            releaseFilter(this);
            syncReserve(this);
            return true;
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
            g.renderItem(new ItemStack(Items.EXPERIENCE_BOTTLE), fx(PAD), fy(10));
            text(g, "gui.recursivecraft.linker_upgrade.experience", PAD + 22, JoinedUpgradeSidecar.headerTextY(10));
            JoinedUpgradeSidecar.returnButton(g, fx(JoinedUpgradeSidecar.RETURN_X), fy(JoinedUpgradeSidecar.RETURN_Y),
                    hit(mouseX, mouseY, JoinedUpgradeSidecar.RETURN_X, JoinedUpgradeSidecar.RETURN_Y, JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H));
            separator(g, 33);
            text(g, "gui.recursivecraft.compact.xp_stored", PAD, 43, compact(state.networkXp()));
            text(g, "gui.recursivecraft.compact.xp_withdrawable", PAD, 59, ExperienceMath.levelForPoints(state.networkXp()));
            separator(g, 77);
            text(g, "gui.recursivecraft.linker_upgrade.xp_level", PAD, 85);
            AeUpgradeStyle.inset(g, fx(TRACK_X), fy(trackY()), TRACK_W, TRACK_H, false);
            int thumb = thumb();
            g.fill(fx(TRACK_X) + 1, fy(trackY()) + 1, thumb + AeUi.SLIDER_KNOB_WIDTH / 2, fy(trackY()) + TRACK_H - 1, AeUpgradeStyle.ACCENT);
            AeUi.sliderKnob(g, thumb, fy(AeScaleSlider.knobY(trackY(), TRACK_H)),
                    dragging || hit(mouseX, mouseY, TRACK_X, trackY() - 6, TRACK_W, 17), true);
            AeUpgradeStyle.inset(g, fx(boxX()), fy(boxY()), BOX_W, BOX_H, box.isFocused());
            box.setTextColor(box.isFocused() ? 0xFFFFFFFF : AeUi.TEXT);
            box.render(g, mouseX, mouseY, 0f);
            shell.end(g);
        }

        /** 与旧页面同一个紧凑写法（K / M / B…）。 */
        private static String compact(long amount) {
            String[] suffix = {"", "K", "M", "B", "T", "Q", "Qi"};
            double value = amount;
            int unit = 0;
            while (value >= 1000 && unit < suffix.length - 1) {
                value /= 1000;
                unit++;
            }
            return unit == 0 ? Long.toString(amount)
                    : String.format(java.util.Locale.ROOT, "%.1f%s", value, suffix[unit]);
        }
    }
}
