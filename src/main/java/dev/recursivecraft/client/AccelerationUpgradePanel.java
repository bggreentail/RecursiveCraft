package dev.recursivecraft.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

@EventBusSubscriber(modid = dev.recursivecraft.RecursiveCraftMod.MOD_ID, value = Dist.CLIENT)
public final class AccelerationUpgradePanel {
    static final int PANEL_W = AccelerationPanelLayout.WIDTH;
    private static final int PAD = AccelerationPanelLayout.PAD;
    private static final int CONTENT_W = AccelerationPanelLayout.CONTENT_WIDTH;
    private static final int BTN_H = AccelerationPanelLayout.REGION_HEIGHT;
    private static int regionButtonWidth() {
        return JoinedUpgradeSidecar.buttonWidth("gui.recursivecraft.accel_region.create", "gui.recursivecraft.accel_region.manage");
    }
    private static final int TRACK_X = AccelerationPanelLayout.TRACK_X;
    private static final int TRACK_W = AccelerationPanelLayout.TRACK_WIDTH - 56, TRACK_H = 5;
    private static final int VALUE_X = TRACK_X + TRACK_W + 8, VALUE_W = 42;

    private static Session current;

    private AccelerationUpgradePanel() {
    }

    static void attach(Screen screen, CompoundTag data) {
        if (!(screen instanceof AbstractContainerScreen<?> container)) return;
        NetworkLinkerUpgradeClient.preparePanel(screen,"acceleration");
        if (current == null || current.screen != container) current = new Session(container, data);
        else current.update(data);
        current.open = true;
        current.hideUpgradeSlots();
        installFilter(screen);
        syncReserve(current);
    }

    /** 加速页那支筛选把 AE 库存筛成「时间 / 时间流体」——装它，收起时还回去。 */
    private static void installFilter(Screen screen) {
        if (screen instanceof NativeSmeltingTerminal terminal) {
            terminal.recursivecraft$openUpgrade("acceleration");
        }
    }

    private static void releaseFilter(Session session) {
        if (session.screen instanceof NativeSmeltingTerminal terminal
                && terminal.recursivecraft$upgradePage().equals("acceleration")) {
            terminal.recursivecraft$openUpgrade("");
        }
    }

    static void receive(CompoundTag data) {
        if (current == null) return;
        if (Minecraft.getInstance().screen != current.screen) return;
        current.update(data);
    }

    public static boolean isOpenOn(Screen screen) {
        return current != null && current.open && current.screen == screen;
    }

    public static void closeOn(Screen screen) {
        if (current == null || current.screen != screen || !current.open) return;
        current.open = false;
        current.dragging = false;
        current.restoreUpgradeSlots();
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

    public static boolean handleClick(Screen screen, double x, double y, int button) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mousePressed(x, y, button);
    }

    public static boolean handleDrag(Screen screen, double x, double y) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mouseDragged(x);
    }

    public static boolean handleRelease(Screen screen, double x, double y, int button) {
        if (current == null || current.screen != screen || !current.open) return false;
        return current.mouseReleased(button);
    }

    public static boolean handleKey(Screen screen, int key, int scanCode, int modifiers) {
        if (current == null || current.screen != screen || !current.open) return false;
        if (current.secondsBox.isFocused()) {
            if (key == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER
                    || key == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
                current.commitSecondsBox(); return true;
            }
            if (key != org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE)
                return current.secondsBox.keyPressed(key, scanCode, modifiers);
            current.commitSecondsBox();
        }
        if (key != org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE) return false;
        closeOn(screen);
        return true;
    }

    public static boolean handleChar(Screen screen, char codePoint, int modifiers) {
        return current != null && current.screen == screen && current.open
                && current.secondsBox.isFocused() && current.secondsBox.charTyped(codePoint, modifiers);
    }

    /** Account for the left toolbar as well as the right extension when AE2 centers itself. */
    public static int reserveWidth(AbstractContainerScreen<?> screen) {
        if (!isOpenOn(screen)) return 0;
        return AccelerationPanelLayout.reserve(screen.width, screen.getXSize(), screen.getYSize(),
                current.leftOverhang) - current.leftOverhang;
    }

    public static net.minecraft.client.renderer.Rect2i panelArea(Screen screen) {
        if (!isOpenOn(screen)) return null;
        current.layout();
        // Include the connector beside the terminal's narrower lower section.
        int top = current.top + (int) Math.floor((1 + AccelerationPanelLayout.RETURN_Y) * current.geometry.scale());
        return new net.minecraft.client.renderer.Rect2i(current.left - 19, top,
                current.geometry.width() + 19, current.top + current.geometry.height() - top);
    }

    /** Reapply after AE2 has positioned its slots during resize. */
    public static void afterInit(Screen screen) {
        if (isOpenOn(screen)) current.hideUpgradeSlots();
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (current == null || !current.open || current.screen != event.getScreen()) return;
        current.render(event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
    }

    @SubscribeEvent
    public static void onScreenClosing(ScreenEvent.Closing event) {
        if (current != null && current.screen == event.getScreen()) {
            current.restoreUpgradeSlots();
            current = null;
        }
    }

    private static final class Session {
        final AbstractContainerScreen<?> screen;
        CompoundTag data;
        boolean open, reserved, dragging;
        int left, top;
        AccelerationPanelLayout geometry;
        final int leftOverhang;
        final java.util.Map<String, appeng.client.gui.ICompositeWidget> hiddenPanels = new java.util.HashMap<>();
        boolean slotsHidden, originallyHidden;
        /** 拖动中的秒数（跟手用；松手才发包）。 */
        int seconds;
        final EditBox secondsBox;

        Session(AbstractContainerScreen<?> screen, CompoundTag data) {
            this.screen = screen;
            this.data = data;
            this.seconds = Math.clamp(data.getInt("ticks") / 20, 1, 60);
            secondsBox = new EditBox(Minecraft.getInstance().font, 0, 0, VALUE_W, 17,
                    Component.literal("单次时长"));
            secondsBox.setMaxLength(2);
            secondsBox.setFilter(value -> value.matches("[0-9]*"));
            secondsBox.setValue(Integer.toString(seconds));
            int toolbarLeft = screen.getGuiLeft();
            for (var child : screen.children()) {
                if (child instanceof appeng.client.gui.widgets.IconButton button && button.visible) {
                    toolbarLeft = Math.min(toolbarLeft, button.getX() - 4);
                }
            }
            leftOverhang = screen.getGuiLeft() - toolbarLeft;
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
                    hiddenPanels.put(entry.getKey(), entry.getValue());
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

        void update(CompoundTag next) {
            this.data = next;
            if (!dragging && !secondsBox.isFocused()) {
                seconds = Math.clamp(next.getInt("ticks") / 20, 1, 60);
                secondsBox.setValue(Integer.toString(seconds));
            }
        }

        void layout() {
            geometry = AccelerationPanelLayout.of(screen.getGuiLeft(), screen.getGuiTop(),
                    screen.getXSize(), screen.getYSize(), screen.width);
            left = geometry.x();
            top = geometry.y();
            secondsBox.setPosition(fx(VALUE_X), fy(trackY() - 6));
        }

        void commitSecondsBox() {
            if (!secondsBox.isFocused()) return;
            try { seconds = Math.clamp(Integer.parseInt(secondsBox.getValue()), 1, 60); }
            catch (NumberFormatException ignored) { }
            secondsBox.setValue(Integer.toString(seconds));
            secondsBox.setFocused(false);
            AccelerationUpgradeClient.setSeconds(seconds);
            AccelerationUpgradeClient.sendDuration();
        }

        int fx(int x) {
            return left + 1 + x;
        }

        int fy(int y) {
            return top + 1 + y;
        }

        boolean hit(double mouseX, double mouseY, int x, int y, int w, int h) {
            mouseX = left + (mouseX - left) / geometry.scale();
            mouseY = top + (mouseY - top) / geometry.scale();
            return mouseX >= fx(x) && mouseX < fx(x) + w && mouseY >= fy(y) && mouseY < fy(y) + h;
        }

        boolean inside(double mouseX, double mouseY) {
            if (hit(mouseX, mouseY, AccelerationPanelLayout.RETURN_X, AccelerationPanelLayout.RETURN_Y,
                    JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H)) return true;
            int shoulder = screen instanceof NativeSmeltingTerminal terminal
                    ? terminal.recursivecraft$upgradePanelTop() + 5 : top + geometry.height();
            int hitLeft = mouseY >= shoulder ? left - 19 : left;
            return mouseX >= hitLeft && mouseX < left + geometry.width()
                    && mouseY >= top && mouseY < top + geometry.height();
        }

        private static int trackY() {
            return AccelerationPanelLayout.TRACK_Y;
        }

        /** 横坐标 → 秒数（纯函数，绘制与命中测试共用；点哪跳哪）。 */
        private static int secondsAt(double localX) {
            double ratio = AeScaleSlider.ratio(localX, TRACK_X, TRACK_W);
            return Math.clamp(1 + (int) Math.round(Math.clamp(ratio, 0d, 1d) * 59), 1, 60);
        }

        private int thumb() {
            return AeScaleSlider.thumb(fx(TRACK_X), TRACK_W, (seconds - 1) / 59d);
        }

        boolean mousePressed(double mx, double my, int button) {
            layout();
            if (secondsBox.isFocused() && !hit(mx, my, VALUE_X - 1, trackY() - 7, VALUE_W + 2, 19))
                commitSecondsBox();
            if (!inside(mx, my)) return false;
            if (button != 0) return true;
            if (hit(mx, my, VALUE_X - 1, trackY() - 7, VALUE_W + 2, 19)) {
                secondsBox.setFocused(true);
                secondsBox.mouseClicked(left + (mx - left) / geometry.scale(),
                        top + (my - top) / geometry.scale(), 0);
                return true;
            }
            if (hit(mx, my, AccelerationPanelLayout.RETURN_X, AccelerationPanelLayout.RETURN_Y, JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H)) {
                UpgradeClickSound.play();
                closeOn(screen);
                return true;
            }
            // ① 加速条：按下即跳值 + 拖动跟手，松手才发包
            if (hit(mx, my, TRACK_X, trackY() - 6, TRACK_W, 17)) {
                dragging = true;
                seconds = secondsAt((mx - left) / geometry.scale() - 1);
                AccelerationUpgradeClient.setSeconds(seconds);
                return true;
            }
            // ③ 创建选区 / 管理选区（与磁铁那两颗同一个动作）
            if (hit(mx, my, PAD, AccelerationPanelLayout.REGION_Y, regionButtonWidth(), BTN_H)) {
                UpgradeClickSound.play();
                TerminalFeaturesClient.send("accel_region", "begin", "", 0);
                return true;
            }
            if (hit(mx, my, PAD + regionButtonWidth() + 6, AccelerationPanelLayout.REGION_Y, regionButtonWidth(), BTN_H)) {
                UpgradeClickSound.play();
                TerminalFeaturesClient.open("accel_region");
                return true;
            }
            return true;
        }

        boolean mouseDragged(double mx) {
            if (!dragging) return false;
            layout();
            seconds = secondsAt((mx - left) / geometry.scale() - 1);
            AccelerationUpgradeClient.setSeconds(seconds);
            return true;
        }

        boolean mouseReleased(int button) {
            if (!dragging || button != 0) return false;
            dragging = false;
            AccelerationUpgradeClient.setSeconds(seconds);
            AccelerationUpgradeClient.sendDuration();
            return true;
        }

        void render(GuiGraphics g, int mouseX, int mouseY) {
            layout();
            var font = Minecraft.getInstance().font;
            renderJoinedBackground(g);
            g.pose().pushPose();
            g.pose().translate(left, top, 0);
            g.pose().scale((float) geometry.scale(), (float) geometry.scale(), 1);
            g.pose().translate(-left, -top, 0);
            g.renderItem(new ItemStack(dev.recursivecraft.content.ModContent.VIRTUAL_UPGRADES.get(
                    dev.recursivecraft.content.NetworkLinkerUpgradeData.Upgrade.ACCELERATION).get()), fx(PAD), fy(10));
            g.drawString(font, Component.translatable("gui.recursivecraft.accel_panel.compact_title"),
                    fx(PAD + 22), fy(JoinedUpgradeSidecar.headerTextY(10)), AeUi.TEXT, false);
            JoinedUpgradeSidecar.returnButton(g, fx(AccelerationPanelLayout.RETURN_X), fy(AccelerationPanelLayout.RETURN_Y),
                    hit(mouseX, mouseY, AccelerationPanelLayout.RETURN_X, AccelerationPanelLayout.RETURN_Y, JoinedUpgradeSidecar.RETURN_W, JoinedUpgradeSidecar.RETURN_H));
            separator(g, 33);

            boolean fluid = AccelerationUpgradeClient.fluidMode();
            g.fill(fx(PAD), fy(41), fx(PAD) + 7, fy(41) + 7, AeUi.EDGE);
            g.fill(fx(PAD) + 1, fy(41) + 1, fx(PAD) + 6, fy(41) + 6,
                    AccelerationUpgradeClient.known() ? AeUi.GREEN : AeUi.RED);
            g.drawString(font, Component.translatable(fluid
                            ? "gui.recursivecraft.accel_panel.time_fluid"
                            : "gui.recursivecraft.accel_panel.time"),
                    fx(PAD + 12), fy(40), AeUi.TEXT, false);
            String balance = fluid
                    ? (AccelerationUpgradeClient.fluidAvailable()
                            ? AccelerationUpgradeClient.fluidStored() + " mB"
                            : Component.translatable("gui.recursivecraft.accel_panel.fluid_missing").getString())
                    : dev.recursivecraft.runtime.AccelerationTimeText.balance(
                            AccelerationUpgradeClient.stored(), AccelerationUpgradeClient.unlimited());
            boolean truncated = font.width(balance) > CONTENT_W;
            String shown = truncated ? font.plainSubstrByWidth(balance, CONTENT_W - font.width("...")) + "..." : balance;
            baselineText(g, shown, fx(PAD), fy(54), AeUi.TEXT);
            separator(g, 71);

            // ② 加速条：单次时长
            g.drawString(font, Component.translatable("gui.recursivecraft.accel_panel.compact_duration"),
                    fx(PAD), fy(81), AeUi.TEXT, false);
            String readout = Component.translatable("gui.recursivecraft.accel_panel.duration_value", seconds).getString();
            baselineText(g, readout, fx(PAD + CONTENT_W) - font.width(readout), fy(81), AeUi.TEXT);
            AeUpgradeStyle.inset(g, fx(TRACK_X), fy(trackY()), TRACK_W, TRACK_H, false);
            AeUpgradeStyle.inset(g, fx(VALUE_X - 1), fy(trackY() - 7), VALUE_W + 2, 19, secondsBox.isFocused());
            int thumb = thumb();
            g.fill(fx(TRACK_X) + 1, fy(trackY()) + 1, thumb + AeUi.SLIDER_KNOB_WIDTH / 2, fy(trackY()) + TRACK_H - 1,
                    AeUpgradeStyle.ACCENT);
            AeScaleSlider.ticks(g, fx(TRACK_X), fy(trackY()), TRACK_W, 6);
            AeUi.sliderKnob(g, thumb, fy(AeScaleSlider.knobY(trackY(), TRACK_H)),
                    dragging || hit(mouseX, mouseY, TRACK_X, trackY() - 6, TRACK_W, 17), true);
            if (!secondsBox.isFocused()) secondsBox.setValue(Integer.toString(seconds));
            secondsBox.render(g, mouseX, mouseY, 0);

            // ③ 加速选区：创建 / 管理
            separator(g, 116);
            panelButton(g, mouseX, mouseY, PAD, AccelerationPanelLayout.REGION_Y, regionButtonWidth(),
                    "gui.recursivecraft.accel_region.create");
            panelButton(g, mouseX, mouseY, PAD + regionButtonWidth() + 6, AccelerationPanelLayout.REGION_Y, regionButtonWidth(),
                    "gui.recursivecraft.accel_region.manage");
            g.pose().popPose();
            if (truncated && hit(mouseX, mouseY, PAD, 54, CONTENT_W, 10)) {
                g.renderTooltip(font, Component.literal(balance), mouseX, mouseY);
            }
        }

        private void separator(GuiGraphics g, int y) {
            g.fill(fx(PAD), fy(y), fx(PAD + CONTENT_W), fy(y) + 1, AeUi.HILITE);
        }

        private static void baselineText(GuiGraphics g, String text, int x, int y, int color) {
            var font = Minecraft.getInstance().font;
            boolean mixed = text.codePoints().anyMatch(c -> c < 128)
                    && text.codePoints().anyMatch(c -> c >= 0x2E80);
            for (int start = 0; start < text.length();) {
                boolean ascii = text.charAt(start) < 128;
                int end = start + 1;
                while (end < text.length() && (text.charAt(end) < 128) == ascii) end++;
                String part = text.substring(start, end);
                g.drawString(font, part, x, y + (mixed && ascii ? 1 : 0), color, false);
                x += font.width(part);
                start = end;
            }
        }

        private void renderJoinedBackground(GuiGraphics g) {
            int right = left + geometry.width();
            int bottom = top + geometry.height();
            // AE2 19.2.17 crafting.png: the lower section is 19px narrower. Its shoulder
            // starts 5px into terminalStyle.bottom; remove only border/transparent pixels.
            int shoulder = screen instanceof NativeSmeltingTerminal terminal
                    ? terminal.recursivecraft$upgradePanelTop() + 5 : bottom;
            int lowerJoin = left - 19;
            g.fill(left, top, right, bottom, AeUi.PANEL);
            if (shoulder < bottom) g.fill(lowerJoin, shoulder, left, bottom, AeUi.PANEL);
            g.fill(left, top, right, top + 1, AeUi.EDGE);
            g.fill(left, top + 1, right - 1, top + 2, AeUi.HILITE);
            g.fill(right - 1, top, right, bottom, AeUi.EDGE);
            g.fill(right - 2, top + 1, right - 1, bottom - 4, AeUi.HILITE);
            int join = shoulder < bottom ? lowerJoin : left;
            g.fill(join, bottom - 4, right - 1, bottom - 3, AeUi.HILITE);
            boolean continuesBelow = bottom < screen.getGuiTop() + screen.getYSize();
            int bandStart = continuesBelow ? join + 1 : join;
            g.fill(bandStart, bottom - 3, right - 1, bottom - 1, AeUi.SG_EDGE);
            g.fill(bandStart, bottom - 1, right, bottom, AeUi.EDGE);
            if (continuesBelow) g.fill(join, bottom - 3, join + 1, bottom, AeUi.HILITE);
        }

        private void panelButton(GuiGraphics g, int mouseX, int mouseY, int x, int y, int w, String key) {
            boolean hover = hit(mouseX, mouseY, x, y, w, BTN_H);
            AeUi.button(g, fx(x), fy(y), w, BTN_H, hover);
            Component label = Component.translatable(key);
            g.drawString(Minecraft.getInstance().font, label, fx(x) + (w - Minecraft.getInstance().font.width(label)) / 2,
                    fy(y + (BTN_H - 8) / 2 - 2), AeUi.buttonText(hover, true), false);
        }
    }
}
