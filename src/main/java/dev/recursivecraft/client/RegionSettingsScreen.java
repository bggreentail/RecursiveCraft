package dev.recursivecraft.client;

import dev.recursivecraft.runtime.RegionService;
import dev.recursivecraft.ui.RegionSettingsLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

/**
 * **选区设置**面板：选区模式下准星对准一条选区、按**中键**弹出来的那一块。
 *
 * <p>风格与新 UI 规范一致（{@link AeUi} 的原生面板 / 卡片 / 九宫格按钮 / 轨道+把手开关 +
 * {@code AeUpgradeStyle} 的凹槽滑条），尺寸与交互照 {@link RegionDeleteScreen} 那两块兄弟面板。
 *
 * <p>设置项按选区**类型**给：
 * <ul>
 *   <li><b>加速选区</b>（时间瓶升级）：两个基本设置 —— <b>开关</b> + <b>加速倍率</b>；</li>
 *   <li><b>磁铁禁区</b>：开关（它没有别的可调项，重命名 / 删除在列表页里）；</li>
 * </ul>
 * 两份都走 {@code TerminalFeaturesClient} 的同名动作（{@code toggle} / {@code speed}），
 * 按键值（源下标）落在各自那份 NBT 列表上 —— 与列表页行内那两颗开关 / 那根加速条是同一条链路。
 *
 * <p>数据来源：服务端回的 {@code regions} 全量（包含未启用的条目），按**源下标**取自己那一条；
 * 每次改动服务端都会重推一份，这里 {@link #receive} 跟着刷新，所以面板上的值始终以服务端为准。
 */
public final class RegionSettingsScreen extends Screen {
    private static final int PANEL_W = RegionSettingsLayout.WIDTH;
    private int panelHeight() { return accelerated() ? RegionSettingsLayout.VALUE_HEIGHT : RegionSettingsLayout.BASIC_HEIGHT; }

    private static final int SLIDER_X = RegionSettingsLayout.SIDE;
    private static final int SLIDER_W = RegionSettingsLayout.trackWidth(PANEL_W,false);

    private final String feature;
    private final int source;
    private CompoundTag data;
    private int left, top;
    /** 拖拽中的待发倍率（-1 = 没在拖）；拖拽时这一份参与绘制，回包确认后退休。 */
    private int pendingSpeed = -1;
    private boolean dragging;
    private EditBox speedBox;

    public RegionSettingsScreen(String feature, int source, CompoundTag data) {
        super(Component.translatable("gui.recursivecraft.region.settings.title"));
        this.feature = feature;
        this.source = source;
        this.data = data;
    }

    /** 类型由**来源**决定：两份列表各只有一个类型（磁铁禁区 / 加速选区），线格式里不带 type。 */
    private RegionService.RegionType type() {
        return switch(feature) { case "demagnet" -> RegionService.RegionType.MAGNET;
            case "mining_region" -> RegionService.RegionType.MINING_UPGRADE;
            default -> RegionService.RegionType.ACCELERATION; };
    }

    /** 面板只对**终端那份列表**（磁铁禁区 / 加速选区）有意义：它们才有可写的动作。 */
    static boolean supports(String feature) {
        return RegionClientState.isRegionFeature(feature);
    }

    /**
     * 这条回包是不是这块面板等的：它自己发出去的 {@code toggle} / {@code speed} 回包
     * 要送回面板里刷新（否则会落到"选完就关屏"那一支，变成"点一次按钮退一次界面"）。
     */
    boolean isFor(String packetFeature) {
        return feature.equals(packetFeature);
    }

    private boolean accelerated() {
        return type() == RegionService.RegionType.ACCELERATION;
    }

    private CompoundTag region() {
        ListTag list = data.getList("regions", Tag.TAG_COMPOUND);
        return source >= 0 && source < list.size() ? list.getCompound(source) : new CompoundTag();
    }

    void receive(CompoundTag next) {
        data = next;
        CompoundTag region = region();
        // 服务端把值收下了 → 本地 pending 退休（规范 07 §2.C：否则松手会跳回旧值）
        if (pendingSpeed > 0 && region.getInt("speed") == pendingSpeed) pendingSpeed = -1;
        if (speedBox != null && !speedBox.isFocused()) speedBox.setValue(Integer.toString(speed()));
    }

    /* ── 倍率：档位与列表页 / 加速升级页同一套（2 的幂，2 … JDT 上限） ── */

    private int speed() {
        if (pendingSpeed > 0) return pendingSpeed;
        CompoundTag region = region();
        return region.contains("speed") ? region.getInt("speed") : 2;
    }

    private static int maxLevel() {
        return Math.max(2, Integer.numberOfTrailingZeros(AccelerationUpgradeClient.maximum()));
    }

    private static int levelOf(int speed) {
        return Math.clamp(31 - Integer.numberOfLeadingZeros(Math.max(2, speed)), 1, maxLevel());
    }

    private static int speedOfLevel(int level) {
        return 1 << Math.clamp(level, 1, maxLevel());
    }

    private static int levelAt(double localX) {
        int span = Math.max(1, maxLevel() - 1);
        double ratio = AeScaleSlider.ratio(localX, SLIDER_X, SLIDER_W);
        return 1 + (int) Math.round(Math.clamp(ratio, 0d, 1d) * span);
    }

    private static int thumbX(int level) {
        int span = Math.max(1, maxLevel() - 1);
        return AeScaleSlider.thumb(SLIDER_X, SLIDER_W, (level - 1) / (double) span);
    }

    /* ── 坐标与命中 ── */

    private int fx(int x) {
        return left + x;
    }

    private int fy(int y) {
        return top + y;
    }

    private boolean hit(double mouseX, double mouseY, int x, int y, int w, int h) {
        return mouseX >= fx(x) && mouseX < fx(x) + w && mouseY >= fy(y) && mouseY < fy(y) + h;
    }

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = (height - panelHeight()) / 2;
        if (accelerated()) {
            var field=RegionSettingsLayout.field(PANEL_W,false);
            speedBox = new RegionValueBox(field.width()-2,field.height()-2);
            speedBox.setPosition(fx(field.x()+1),fy(field.y()+1));
            speedBox.setMaxLength(4);
            speedBox.setFilter(value -> value.matches("[0-9]*"));
            speedBox.setValue(Integer.toString(speed()));
            addRenderableWidget(speedBox);
        }
        // 左下「改名」：和列表页行内那颗同一个面板（RegionRenameScreen），只是从这块设置面板直接进
        int footer=accelerated()?RegionSettingsLayout.VALUE_FOOTER_Y:RegionSettingsLayout.BASIC_FOOTER_Y;
        Component rename=Component.translatable("gui.recursivecraft.region.settings.rename");
        Component close=Component.translatable("gui.recursivecraft.region.settings.close");
        addRenderableWidget(ProjectionUi.create(fx(RegionSettingsLayout.SIDE),fy(footer),
                ProjectionUi.buttonWidth(rename.getString()),RegionSettingsLayout.BUTTON_H,rename,button->rename()));
        int closeWidth=ProjectionUi.buttonWidth(close.getString());
        addRenderableWidget(ProjectionUi.create(fx(RegionSettingsLayout.right(PANEL_W)-closeWidth),fy(footer),
                closeWidth,RegionSettingsLayout.BUTTON_H,close,button->onClose()));
    }

    /** 改名：走与列表页同一个面板（它自己按 {@code source} + feature 发 rename 动作）。 */
    private void rename() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null) {
            mc.setScreen(new RegionRenameScreen(source, region().getString("name"), feature));
        }
    }

    private void act(String action, String value) {
        TerminalFeaturesClient.send(feature, action, value, source);
    }

    private void sendSpeed(int speed, boolean force) {
        speed = Math.clamp(speed, 2, 1024);
        boolean changed = speed != speed();
        if (!force && !changed) return;
        pendingSpeed = speed;
        if (speedBox != null && !speedBox.isFocused()) speedBox.setValue(Integer.toString(speed));
        if (changed) {
            // 换档 = 一次「加速」，响同款铁木琴（音高随倍率升，与加速升级 / 选区加速同一个音源）。
            // ★ 只有**真的换档**才响：原来不换档也响，于是「按下 + 松手」会把同一个音连响两次。
            // ★ 响在**玩家身上**（{@code pos = null}）：这是"我在调这条选区的倍率"的反馈，

            AccelerationSound.engage(speed, null);
        }
        act("speed", String.valueOf(speed));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (speedBox != null && speedBox.isFocused()
                && !speedBox.isMouseOver(mouseX, mouseY)) commitSpeedBox();
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        // 开关：开 → 关（关掉后这条选区在世界里就不再可见 / 不再参与，和列表页行内那颗同一动作）
        var toggle=RegionSettingsLayout.toggle(PANEL_W);
        if (hit(mouseX, mouseY, toggle.x(),toggle.y(),toggle.width(),toggle.height())) {
            UpgradeClickSound.play();
            act("toggle", "");
            return true;
        }
        if (!accelerated()) return super.mouseClicked(mouseX, mouseY, button);
        // 加速条：按下即跳值并立刻发包（点哪跳哪）。★ 条上**不另响点击音** ——

        var slider=RegionSettingsLayout.sliderHit(PANEL_W,false);
        if (hit(mouseX, mouseY, slider.x(),slider.y(),slider.width(),slider.height())) {
            dragging = true;
            sendSpeed(speedOfLevel(levelAt(mouseX - left)), true);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (dragging && button == 0) {
            sendSpeed(speedOfLevel(levelAt(mouseX - left)), false);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (dragging && button == 0) {
            sendSpeed(speedOfLevel(levelAt(mouseX - left)), true);
            dragging = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void onClose() {
        commitSpeedBox();
        if (minecraft != null) minecraft.setScreen(null);
    }

    private void commitSpeedBox() {
        if (speedBox == null || !speedBox.isFocused()) return;
        try { sendSpeed(Integer.parseInt(speedBox.getValue()), false); }
        catch (NumberFormatException ignored) { speedBox.setValue(Integer.toString(speed())); }
        speedBox.setFocused(false);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (speedBox != null && speedBox.isFocused()
                && (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER)) {
            commitSpeedBox();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xA8000000);
        AeUi.panel(g, left, top, PANEL_W, panelHeight());

        CompoundTag region = region();
        RegionSettingsUi.header(g,font,left,top,PANEL_W,
                Component.translatable("gui.recursivecraft.region.settings.title").getString(),
                type().label(),region.getString("name"),meta(region));

        // ① 开关
        boolean enabled = region.getBoolean("enabled");
        var toggle=RegionSettingsLayout.toggle(PANEL_W);
        JoinedUpgradeSidecar.drawText(g,Component.translatable("gui.recursivecraft.region.settings.enabled",
                Component.translatable(enabled ? "options.on" : "options.off")).getString(),
                fx(RegionSettingsLayout.SIDE),fy(toggle.y()+2),AeUi.TEXT);
        AeUi.toggle(g,fx(toggle.x()),fy(toggle.y()),enabled,
                hit(mouseX,mouseY,toggle.x(),toggle.y(),toggle.width(),toggle.height()));

        // ② 加速倍率（只有加速选区有）
        if (accelerated()) {
            int value = speed();
            JoinedUpgradeSidecar.drawText(g,Component.translatable("gui.recursivecraft.region.settings.speed").getString(),
                    fx(RegionSettingsLayout.SIDE),fy(RegionSettingsLayout.VALUE_LABEL_Y),AeUi.TEXT);
            var slider=RegionSettingsLayout.sliderHit(PANEL_W,false);
            RegionSettingsUi.value(g,left,top,PANEL_W,false,(levelOf(value)-1)/(double)Math.max(1,maxLevel()-1),
                    maxLevel()-1,dragging||hit(mouseX,mouseY,slider.x(),slider.y(),slider.width(),slider.height()),
                    speedBox!=null&&speedBox.isFocused());
        }
    }

    /** 「主世界 · 32×16×8 · 128 / 64 / -240」——与列表页同一份写法。 */
    private String meta(CompoundTag region) {
        BlockPos a = BlockPos.of(region.getLong("a"));
        BlockPos b = BlockPos.of(region.getLong("b"));
        String dimension = switch (region.getString("dimension")) {
            case "minecraft:overworld" -> "主世界";
            case "minecraft:the_nether" -> "下界";
            case "minecraft:the_end" -> "末地";
            default -> region.getString("dimension");
        };
        return dimension + " · " + (Math.abs(a.getX() - b.getX()) + 1) + "×"
                + (Math.abs(a.getY() - b.getY()) + 1) + "×" + (Math.abs(a.getZ() - b.getZ()) + 1)
                + " · " + a.getX() + " / " + a.getY() + " / " + a.getZ();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        super.render(g, mouseX, mouseY, partialTick);
        RegionSettingsUi.informationTooltip(g,font,PANEL_W,region().getString("name"),meta(region()),
                mouseX-left,mouseY-top,mouseX,mouseY);
    }

}
