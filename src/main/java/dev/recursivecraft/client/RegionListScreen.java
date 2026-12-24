package dev.recursivecraft.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * Shared compact management list for magnet, acceleration and mining selections.
 *
 * <p>Rows are 32px, or 46px with acceleration controls; toggles are vertically
 * centered in the whole row. Height follows the visible rows; the footer shows the count.
 *
 * <p>数据仍是服务端那份 {@code regions}（{@code TerminalFeatureServices} 的 demagnet 回包），
 * 删除 / 启用 / 重命名照旧走 {@code demagnet} 动作，服务端复核。
 */
public final class RegionListScreen extends Screen {
    private static final int PANEL_W = 340;
    private static final int ROW_H = 32, ROW_Y = 36, VISIBLE_ROWS = 3;
    /** 加速选区版的行高：比消磁版多留一行给加速条。 */
    private static final int ACCEL_ROW_H = 46;
    private static final int BTN = 24;
    /** 页眉那颗「进入世界管理」文字按钮：落在关闭键左边，宽度按最长文案给足。 */
    private static final int MANAGE_W = 78, MANAGE_X = 302 - 4 - MANAGE_W;

    private static final int SLIDER_X = 66, SLIDER_W = 90, SLIDER_H = 5;
    private static final int VALUE_X = 164, VALUE_W = 36;
    /** 加速条那一行的文字基线（相对行首）。 */
    private static final int SLIDER_Y = 28;

    private CompoundTag data;
    /**
     * 这份列表属于哪个 feature：{@code demagnet}（消磁区域，没有加速条）或
     * {@code accel_region}（加速选区，每行多一根加速条）。动作按它发包。
     */
    private final String feature;
    private int left, top, scroll;
    /** 拖拽中的行下标（-1 = 没在拖）；那一行显示待发值而不是服务端旧值。 */
    private int draggingRow = -1;
    private int pendingSpeed = -1;
    private int pendingSpeedIndex = -1;
    private final EditBox[] speedBoxes = new EditBox[VISIBLE_ROWS];
    private final int[] speedBoxIndexes = new int[VISIBLE_ROWS];

    public RegionListScreen(CompoundTag data, String feature) {
        super(feature.equals("mining_region")?Component.literal("挖掘选区"):Component.translatable(feature.equals("demagnet")
                ? "gui.recursivecraft.demagnet.title" : "gui.recursivecraft.accel_region.title"));
        this.data = data;
        this.feature = feature;
    }

    /** 加速选区那份列表每行多一根加速条，别的与消磁区域一模一样。 */
    private boolean accelerated() {
        return feature.equals("accel_region");
    }

    void receive(CompoundTag next) {
        data = next;
        // 服务端把值收下了 → 本地 pending 退休（规范 07 §2.C：否则松手会跳回旧值）
        if (pendingSpeedIndex >= 0 && pendingSpeed > 0) {
            ListTag list = regions();
            if (pendingSpeedIndex < list.size()
                    && list.getCompound(pendingSpeedIndex).getInt("speed") == pendingSpeed) {
                pendingSpeed = -1;
                pendingSpeedIndex = -1;
            }
        }
        scroll = Mth.clamp(scroll, 0, maxScroll());
        top = (height - panelHeight()) / 2;
        updateSpeedBoxes();
    }

    private ListTag regions() {
        return data.getList("regions", Tag.TAG_COMPOUND);
    }

    private int maxScroll() {
        return Math.max(0, regions().size() - VISIBLE_ROWS);
    }

    private void act(String action, String value, int index) {
        TerminalFeaturesClient.send(feature, action, value, index);
    }

    /* ═════════════════ 加速条（只有加速选区那份列表有） ═════════════════ */

    /** 行高 / 面板高：加速版每行多一行加速条，整块跟着长高，别的间距与消磁版逐项相同。 */
    private int rowHeight() {
        return accelerated() ? ACCEL_ROW_H : ROW_H;
    }
    private int toggleY(int rowY) { return rowY + (rowHeight() - 12) / 2; }
    private int actionY(int rowY) { return rowY + (accelerated() ? SLIDER_Y - 8 : (ROW_H - 18) / 2); }
    private int actionHeight() { return accelerated() ? 19 : 18; }

    private int panelHeight() {
        return ROW_Y + Math.max(1, Math.min(VISIBLE_ROWS, regions().size())) * rowHeight() + 26;
    }

    /** 档位 = log2(倍率)，与加速升级页同一个值域（×2 … JDT 上限）。 */
    private static int maxLevel() {
        return Math.max(2, Integer.numberOfTrailingZeros(AccelerationUpgradeClient.maximum()));
    }

    private static int levelOf(int speed) {
        return Math.clamp(31 - Integer.numberOfLeadingZeros(Math.max(2, speed)), 1, maxLevel());
    }

    private static int speedOfLevel(int level) {
        return 1 << Math.clamp(level, 1, maxLevel());
    }

    /** 点哪跳哪：把条上的横坐标换算成档位（纯函数，绘制与命中测试共用）。 */
    private static int levelAt(double localX) {
        int span = Math.max(1, maxLevel() - 1);
        double ratio = AeScaleSlider.ratio(localX, SLIDER_X, SLIDER_W);
        return 1 + (int) Math.round(Math.clamp(ratio, 0d, 1d) * span);
    }

    private static int thumbX(int level) {
        int span = Math.max(1, maxLevel() - 1);
        return AeScaleSlider.thumb(SLIDER_X, SLIDER_W, (level - 1) / (double) span);
    }

    /** 这一行当前该显示的倍率：拖拽中读待发值（跟手），否则读服务端那份。 */
    private int shownSpeed(int index, CompoundTag region) {
        if (pendingSpeedIndex == index && pendingSpeed > 0) return pendingSpeed;
        return region.contains("speed") ? region.getInt("speed") : 2;
    }

    /** 拖拽 / 点按共用：值变了才发包（按值去重），服务端回包后 pending 才退休。 */
    private void dragSpeed(int index, double mouseX, boolean force) {
        int speed = speedOfLevel(levelAt(fxInv(mouseX)));
        boolean changed = speed != shownSpeed(index, regions().getCompound(index));
        // 值没变就不发包、**也不响声**：原来 force=true（点下 / 松手）那两下都会响，

        if (!changed) return;
        pendingSpeed = speed;
        pendingSpeedIndex = index;

        AccelerationSound.engage(speed, null);
        act("speed", String.valueOf(speed), index);
    }

    private double fxInv(double mouseX) {
        return mouseX - (left + 1);
    }

    private int fx(int x) {
        return left + 1 + x;
    }

    private int fy(int y) {
        return top + 1 + y;
    }

    private boolean hit(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= fx(x) && mouseX < fx(x) + w && mouseY >= fy(y) && mouseY < fy(y) + h;
    }

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = (height - panelHeight()) / 2;
        if (accelerated()) {
            for (int row = 0; row < VISIBLE_ROWS; row++) {
                EditBox box = new RegionValueBox(VALUE_W,17);
                box.setMaxLength(4);
                box.setFilter(value -> value.matches("[0-9]*"));
                speedBoxes[row] = box;
                addRenderableWidget(box);
            }
            updateSpeedBoxes();
        }
    }

    private void updateSpeedBoxes() {
        if (!accelerated()) return;
        ListTag list = regions();
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            EditBox box = speedBoxes[row];
            if (box == null) continue;
            int index = scroll + row;
            if (box.isFocused() && speedBoxIndexes[row] != index) commitSpeedBox(row);
            speedBoxIndexes[row] = index;
            box.setVisible(index < list.size());
            box.setPosition(fx(VALUE_X), fy(ROW_Y + row * rowHeight() + SLIDER_Y - 7));
            if (index < list.size() && !box.isFocused())
                box.setValue(Integer.toString(shownSpeed(index, list.getCompound(index))));
        }
    }

    private void commitSpeedBox(int row) {
        EditBox box = speedBoxes[row];
        if (box == null || !box.isFocused()) return;
        int index = speedBoxIndexes[row];
        if (index >= 0 && index < regions().size()) {
            int value;
            try { value = Integer.parseInt(box.getValue()); }
            catch (NumberFormatException ignored) { value = shownSpeed(index, regions().getCompound(index)); }
            value = Math.clamp(value, 2, AccelerationUpgradeClient.maximum());
            pendingSpeed = value;
            pendingSpeedIndex = index;
            act("speed", Integer.toString(value), index);
            box.setValue(Integer.toString(value));
        }
        box.setFocused(false);
    }

    private void commitFocusedSpeedBox() {
        for (int row = 0; row < VISIBLE_ROWS; row++) commitSpeedBox(row);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (accelerated()) {
            boolean inBox = false;
            for (EditBox box : speedBoxes) if (box != null && box.visible
                    && mouseX >= box.getX() && mouseX < box.getX() + box.getWidth()
                    && mouseY >= box.getY() && mouseY < box.getY() + box.getHeight()) inBox = true;
            if (!inBox) commitFocusedSpeedBox();
            else return super.mouseClicked(mouseX, mouseY, button);
        }
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        // 「进入世界管理」：只看/只改这一类 —— 世界里显示这一类选区、可瞄准（中键设置 / Delete 删），
        // 但不进框选（那是「创建选区」那条路）。纯客户端状态，不用发服务端。
        if (hit(mouseX, mouseY, MANAGE_X, 4, MANAGE_W, BTN)) {
            UpgradeClickSound.play();
            RegionClientState.setManaging(feature);
            RegionClientState.feedback(feature.equals("mining_region") ? "挖掘选区管理：中键设置，Delete 删除，ESC 退出" : Component.translatable(
                    feature.equals("demagnet") ? "message.recursivecraft.demagnet_manage_enter"
                            : "message.recursivecraft.accel_region_manage_enter").getString(), false);
            onClose();
            return true;
        }
        if (hit(mouseX, mouseY, 302, 4, BTN, BTN)) {
            UpgradeClickSound.play();
            onClose();
            return true;
        }
        ListTag list = regions();
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int index = scroll + row;
            if (index >= list.size()) break;
            int y = ROW_Y + row * rowHeight();
            if (hit(mouseX, mouseY, 12, toggleY(y), 24, 12)) {
                UpgradeClickSound.play();
                act("toggle", "", index);
                return true;
            }
            // 加速条：按下即跳值并立刻发包（规范 07 §2.C「点哪跳哪」）
            if (accelerated() && hit(mouseX, mouseY, SLIDER_X - 8, y + SLIDER_Y - 7,
                    SLIDER_W + 16, 19)) {
                draggingRow = index;
                dragSpeed(index, mouseX, true);
                return true;
            }
            if (hit(mouseX, mouseY, 202, actionY(y), 56, actionHeight())) {
                UpgradeClickSound.play();
                Minecraft minecraft = Minecraft.getInstance();
                if (minecraft != null) {
                    minecraft.setScreen(new RegionRenameScreen(index,
                            list.getCompound(index).getString("name"), feature));
                }
                return true;
            }
            if (hit(mouseX, mouseY, 262, actionY(y), 52, actionHeight())) {
                UpgradeClickSound.play();
                act("remove", "", index);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** 拖拽中跟手：这一帧就按新值绘制 + 去重发包。 */
    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingRow >= 0 && button == 0) {
            dragSpeed(draggingRow, mouseX, false);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    /** 松手补一发「最终值」（force）：拖到一半又拖回服务端当前值时会去重掉最后那一下。 */
    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (draggingRow >= 0 && button == 0) {
            dragSpeed(draggingRow, mouseX, true);
            draggingRow = -1;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int delta = -(int) Math.signum(scrollY);
        if (delta != 0) {
            commitFocusedSpeedBox();
            scroll = Mth.clamp(scroll + delta, 0, maxScroll());
            updateSpeedBoxes();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        commitFocusedSpeedBox();
        if (minecraft != null) minecraft.setScreen(null);
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == 257 || key == 335) {
            for (EditBox box : speedBoxes) if (box != null && box.isFocused()) {
                commitFocusedSpeedBox(); return true;
            }
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xA8000000);
        AeUi.panel(g, left, top, PANEL_W, panelHeight());
        g.drawString(font, title, fx(12), fy(11), AeUi.TEXT, false);
        // 世界管理按钮（页眉右侧、关闭键左边）：文字按钮，不带图标（规范 07 §6 的按钮用图规则）
        boolean manageHover = hit(mouseX, mouseY, MANAGE_X, 4, MANAGE_W, BTN);
        AeUi.button(g, fx(MANAGE_X), fy(4), MANAGE_W, BTN, manageHover);
        Component manage = Component.translatable("gui.recursivecraft.region.manage_world");
        g.drawString(font, manage, fx(MANAGE_X) + (MANAGE_W - font.width(manage)) / 2, fy(12),
                AeUi.buttonText(manageHover, true), false);
        AeUi.iconButton(g, fx(302), fy(4), 96, 16, hit(mouseX, mouseY, 302, 4, BTN, BTN));

        ListTag list = regions();
        if (list.isEmpty()) {
            g.drawString(font, feature.equals("mining_region") ? Component.literal("暂无挖掘选区") : Component.translatable(accelerated()
                            ? "gui.recursivecraft.accel_region.empty"
                            : "gui.recursivecraft.demagnet.empty"),
                    fx(12), fy(ROW_Y + 8), AeUi.MUTED, false);
        }
        for (int row = 0; row < VISIBLE_ROWS; row++) {
            int index = scroll + row;
            if (index >= list.size()) break;
            CompoundTag region = list.getCompound(index);
            int y = ROW_Y + row * rowHeight();
            if (row > 0) g.fill(fx(12), fy(y - 1), fx(326), fy(y - 1) + 1, AeUi.HILITE);
            boolean enabled = region.getBoolean("enabled");
            AeUi.toggle(g, fx(12), fy(toggleY(y)), enabled, hit(mouseX, mouseY, 12, toggleY(y), 24, 12));
            String name = region.getString("name");
            g.drawString(font, font.plainSubstrByWidth(name, 150), fx(42), fy(y + 4),
                    enabled ? AeUi.TEXT : AeUi.MUTED, false);
            g.drawString(font, font.plainSubstrByWidth(meta(region), accelerated() ? 118 : 154), fx(42), fy(y + 15), AeUi.FAINT, false);
            if (accelerated()) speedRow(g, mouseX, mouseY, y, index, region);
            button(g, mouseX, mouseY, 202, actionY(y), 56, "gui.recursivecraft.demagnet.rename");
            button(g, mouseX, mouseY, 262, actionY(y), 52, "gui.recursivecraft.demagnet.remove");
        }
        AeUi.wellScrollbar(g, fx(330), fy(ROW_Y), 4, Math.min(VISIBLE_ROWS, list.size()) * rowHeight(), VISIBLE_ROWS,
                scroll, regions().size());

        g.drawString(font, feature.equals("mining_region") ? Component.literal("挖掘选区 "+list.size()) : Component.translatable(accelerated()
                        ? "gui.recursivecraft.accel_region.count"
                        : "gui.recursivecraft.demagnet.count",
                list.size(), dev.recursivecraft.runtime.RegionService.MAX_REGIONS),
                fx(12), fy(panelHeight() - 18), AeUi.MUTED, false);

    }

    /**
     * 一行里的**加速条**：左边「加速」标签 + 中间轨道 + 右边倍率读数。
     *
     * <p>轨道与把手沿用升级面板那一套像素（{@code AeUpgradeStyle} 的内凹轨道 + AE 按钮把手），
     * 读数用 {@code ×N}，与加速升级页一致。
     */
    private void speedRow(GuiGraphics g, int mouseX, int mouseY, int y, int index, CompoundTag region) {
        int speed = shownSpeed(index, region);
        int level = levelOf(speed);
        boolean enabled = region.getBoolean("enabled");
        g.drawString(font, Component.translatable("gui.recursivecraft.accel_region.speed"),
                fx(42), fy(y + SLIDER_Y - 3), AeUi.MUTED, false);
        AeUi.wellFrame(g, fx(SLIDER_X), fy(y + SLIDER_Y), SLIDER_W, SLIDER_H);
        AeUi.textFieldFrame(g, fx(VALUE_X - 1), fy(y + SLIDER_Y - 8), VALUE_W + 2, 19,
                speedBoxes[index-scroll]!=null && speedBoxes[index-scroll].isFocused());
        int thumb = fx(thumbX(level));
        g.fill(fx(SLIDER_X) + 1, fy(y + SLIDER_Y) + 1, thumb + AeUi.SLIDER_KNOB_WIDTH / 2, fy(y + SLIDER_Y) + SLIDER_H - 1,
                enabled ? AeUi.ACCENT : 0xff777d98);
        AeScaleSlider.ticks(g, fx(SLIDER_X), fy(y + SLIDER_Y), SLIDER_W, maxLevel() - 1);
        AeUi.sliderKnob(g, thumb, fy(AeScaleSlider.knobY(y + SLIDER_Y, SLIDER_H)), draggingRow == index
                || hit(mouseX, mouseY, SLIDER_X - 8, y + SLIDER_Y - 7, SLIDER_W + 16, 19), true);
    }

    private void button(GuiGraphics g, int mouseX, int mouseY, int x, int y, int w, String key) {
        ProjectionUi.drawButton(g, fx(x), fy(y), w, actionHeight(), Component.translatable(key).getString(),
                hit(mouseX, mouseY, x, y, w, actionHeight()), true);
    }

    /** 「主世界 · 32×16×8 · 128 / 64 / -240」。 */
    private String meta(CompoundTag region) {
        BlockPos a = BlockPos.of(region.getLong("a"));
        BlockPos b = BlockPos.of(region.getLong("b"));
        int sx = Math.abs(a.getX() - b.getX()) + 1;
        int sy = Math.abs(a.getY() - b.getY()) + 1;
        int sz = Math.abs(a.getZ() - b.getZ()) + 1;
        String dimension = switch (region.getString("dimension")) {
            case "minecraft:overworld" -> "主世界";
            case "minecraft:the_nether" -> "下界";
            case "minecraft:the_end" -> "末地";
            default -> region.getString("dimension");
        };
        return dimension + " · " + sx + "×" + sy + "×" + sz + " · "
                + a.getX() + " / " + a.getY() + " / " + a.getZ();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        updateSpeedBoxes();
        renderBackground(g, mouseX, mouseY, partialTick);
        super.render(g, mouseX, mouseY, partialTick);
        for(int row=0;row<VISIBLE_ROWS && scroll+row<regions().size();row++) {
            var region=regions().getCompound(scroll+row);
            if(hit(mouseX,mouseY,42,ROW_Y+row*rowHeight(),154,26))
                g.renderTooltip(font, java.util.List.of(Component.literal(region.getString("name")),
                        Component.literal(meta(region))), java.util.Optional.empty(), mouseX,mouseY);
        }
    }
}
