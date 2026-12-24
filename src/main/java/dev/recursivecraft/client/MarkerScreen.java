package dev.recursivecraft.client;

import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

public final class MarkerScreen extends Screen {
    /** 宿主（磁铁升级面板）：名单改动直接写回它，省一条独立的服务端动作。 */
    interface Host {
        List<NetworkLinkerUpgradePayloads.ResourceView> markerResources();

        void applyMarkers(List<String> markers, boolean whitelist);

        boolean whitelist();

        Screen self();
    }

    private static final int PANEL_W = 190, PANEL_H = 184;
    private static final int COLS = 9, ROWS = 4, PITCH = 18;
    private static final int WELL_W = COLS * PITCH + 2, WELL_H = ROWS * PITCH + 2;
    private static final int WELL_X = 12, WELL_Y = 66;
    private static final int MAX_MARKERS = 64;

    private final Host host;
    private final List<String> markers;
    private boolean whitelist;
    private int scroll;
    private int left, top;

    MarkerScreen(Host host) {
        super(Component.translatable("gui.recursivecraft.marker.title"));
        this.host = host;
        this.markers = new ArrayList<>(markerList(host));
        this.whitelist = host.whitelist();
    }

    /**
     * 侧边栏那条路开名单标记：数据来自终端抽屉里那份 {@code State}，改完直接发
     * {@code magnet} 配置包（不再绕回面板对象），关掉时回到传进来的 AE 终端屏。
     */
    static void openWith(NetworkLinkerUpgradePayloads.State state,
                         net.minecraft.client.gui.screens.Screen parent) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || state == null) return;
        minecraft.setScreen(new MarkerScreen(new Host() {
            @Override public List<NetworkLinkerUpgradePayloads.ResourceView> markerResources() {
                return state.resources();
            }

            @Override public void applyMarkers(List<String> markers, boolean whitelist) {
                String value = state.magnetEnabled() + "|" + state.magnetNbt() + "|"
                        + state.magnetToAe() + "|" + state.magnetRadius() + "|"
                        + state.magnetInterval() + "|" + whitelist + "|"
                        + String.join(",", markers);
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                        // (page, action, value, number)：整串参数放 value，action 必须是 "magnet"
                        new NetworkLinkerUpgradePayloads.Configure("magnet", "magnet", value, 0));
            }

            @Override public boolean whitelist() {
                return state.magnetWhitelist();
            }

            @Override public Screen self() {
                return parent == null ? minecraft.screen : parent;
            }
        }));
    }

    private static List<String> markerList(Host host) {
        List<String> list = new ArrayList<>();
        for (String wire : markersOf(host)) if (!wire.isBlank()) list.add(wire);
        return list;
    }

    private static List<String> markersOf(Host host) {
        // 磁铁面板现在是终端右边的覆盖层（MagnetUpgradePanel），名单只从服务端那份 State 来
        return List.of();
    }

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = (height - PANEL_H) / 2;
    }

    private int fx(int x) {
        return left + 1 + x;
    }

    private int fy(int y) {
        return top + 1 + y;
    }

    private int rowsOf(int size) {
        return size <= 0 ? 0 : (size + COLS - 1) / COLS;
    }

    private int maxScroll() {
        int size = markers.size();
        return Math.max(0, rowsOf(size) - ROWS);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (inside(mouseX, mouseY, 156, 4, 24, 24)) {
                UpgradeClickSound.play();
                apply();
                return true;
            }
            if (inside(mouseX, mouseY, 110, 36, 68, 18)) {
                UpgradeClickSound.play();
                whitelist = !whitelist;
                return true;
            }
            if (inside(mouseX, mouseY, 112, 152, 64, 24)) {
                UpgradeClickSound.play();
                apply();
                return true;
            }
            int cell = cellAt(mouseX, mouseY);
            if (cell >= 0) {
                UpgradeClickSound.play();
                markers.remove(cell);
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    /** 框里某一格（9 列 × 4 行，滚过整行之后按可见行取下标）；不在框内返回 −1。 */
    private int cellAt(double mouseX, double mouseY) {
        int wx = fx(WELL_X), wy = fy(WELL_Y);
        if (mouseX < wx + 1 || mouseX >= wx + WELL_W - 1) return -1;
        if (mouseY < wy + 1 || mouseY >= wy + 1 + ROWS * PITCH) return -1;
        int col = (int) ((mouseX - (wx + 1)) / PITCH);
        int row = (int) ((mouseY - (wy + 1)) / PITCH);
        int index = (scroll + row) * COLS + col;
        int size = markers.size();
        return index >= 0 && index < size ? index : -1;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int delta = -(int) Math.signum(scrollY);
        if (delta != 0 && insideWell(mouseX, mouseY)) {
            scroll = Mth.clamp(scroll + delta, 0, maxScroll());
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private boolean insideWell(double mouseX, double mouseY) {
        return mouseX >= fx(WELL_X) && mouseX < fx(WELL_X) + WELL_W
                && mouseY >= fy(WELL_Y) && mouseY < fy(WELL_Y) + WELL_H;
    }

    private boolean inside(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= fx(x) && mouseX < fx(x) + w && mouseY >= fy(y) && mouseY < fy(y) + h;
    }

    private void apply() {
        host.applyMarkers(List.copyOf(markers), whitelist);
        onClose();
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(host.self());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xA8000000);
        AeUi.panel(g, left, top, PANEL_W, PANEL_H);
        g.drawString(font, title, fx(12), fy(11), AeUi.TEXT, false);
        // 返回：AE 原生 BACK 图标（states.png 96,16），不是字符
        AeUi.iconButton(g, fx(156), fy(4), 96, 16, inside(mouseX, mouseY, 156, 4, 24, 24));

        g.drawString(font, Component.translatable("gui.recursivecraft.marker.mode"),
                fx(12), fy(41), AeUi.TEXT, false);
        boolean modeHover = inside(mouseX, mouseY, 110, 36, 68, 18);
        AeUi.button(g, fx(110), fy(36), 68, 18, modeHover);
        Component mode = Component.translatable(whitelist
                ? "gui.recursivecraft.linker_upgrade.whitelist"
                : "gui.recursivecraft.linker_upgrade.blacklist");
        g.drawString(font, mode, fx(110) + (68 - font.width(mode)) / 2, fy(41),
                AeUi.buttonText(modeHover, true), false);

        renderWell(g, mouseX, mouseY);

        g.drawString(font, Component.translatable("gui.recursivecraft.marker.count",
                markers.size(), MAX_MARKERS), fx(12), fy(156), AeUi.MUTED, false);
        Component hint = Component.translatable("gui.recursivecraft.marker.hint_well");
        g.drawString(font, font.plainSubstrByWidth(hint.getString(), 96), fx(12), fy(170), AeUi.FAINT, false);
        boolean doneHover = inside(mouseX, mouseY, 112, 152, 64, 24);
        AeUi.button(g, fx(112), fy(152), 64, 24, doneHover);
        Component done = Component.translatable("gui.recursivecraft.marker.done");
        g.drawString(font, done, fx(112) + (64 - font.width(done)) / 2, fy(160),
                AeUi.buttonText(doneHover, true), false);
    }

    /** 默认态：自适应框 —— 空态只有框底，有标记才长格。 */
    private void renderWell(GuiGraphics g, int mouseX, int mouseY) {
        int wx = fx(WELL_X), wy = fy(WELL_Y);
        AeUi.wellFrame(g, wx, wy, WELL_W, WELL_H);
        if (markers.isEmpty()) {
            g.drawString(font, Component.translatable("gui.recursivecraft.marker.empty"),
                    wx + 5, wy + 6, AeUi.FAINT, false);
        }
        for (int index = 0; index < markers.size(); index++) {
            int row = index / COLS - scroll;
            if (row < 0 || row >= ROWS) continue;
            int col = index % COLS;
            int cellX = wx + 1 + col * PITCH, cellY = wy + 1 + row * PITCH;
            AeUi.slotFrame(g, cellX, cellY, AeUi.PANEL);
            UpgradeResourceIcons.draw(g, markers.get(index), cellX + 1, cellY + 1);
            if (mouseX >= cellX && mouseX < cellX + PITCH && mouseY >= cellY && mouseY < cellY + PITCH) {
                g.fill(cellX, cellY, cellX + PITCH, cellY + PITCH, 0x33FFFFFF);
            }
        }
        AeUi.wellScrollbar(g, wx, wy, WELL_W, WELL_H, ROWS, scroll, rowsOf(markers.size()));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        super.render(g, mouseX, mouseY, partialTick);
    }
}
