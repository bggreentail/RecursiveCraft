package dev.recursivecraft.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

public final class RegionRenameScreen extends Screen {
    private static final int PANEL_W = 208;
    private static final int PANEL_H = 78;
    private static final int PAD = 7;
    private static final int SIDE = 8;
    private static final int BUTTON_W = 48;
    private static final int BUTTON_H = 20;

    private final int index;
    private final String defaultName;
    /**
     * 改名发给哪份列表：{@code demagnet} 磁铁禁区 / {@code accel_region} 加速选区。
     * 两份的服务端动作同名（{@code rename} + 源下标），所以只差这一个字符串。
     */
    private final String feature;
    private int left;
    private int top;
    private EditBox name;

    public RegionRenameScreen(int index, String defaultName, String feature) {
        super(Component.translatable("gui.recursivecraft.region.rename.title"));
        this.index = index;
        this.defaultName = defaultName == null ? "" : defaultName;
        this.feature = feature == null ? RegionClientState.regionFeature() : feature;
    }

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = (height - PANEL_H) / 2;
        name = new RenameBox(left + SIDE, top + 29, PANEL_W - SIDE * 2, 18,
                Component.translatable("gui.recursivecraft.region.rename.hint"));
        name.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.recursivecraft.region.rename.help")));
        name.setValue(defaultName);
        name.setMaxLength(48);
        addRenderableWidget(name);
        setFocused(name);
        name.setFocused(true);
        addRenderableWidget(new AeButton(left + PANEL_W - SIDE - BUTTON_W * 2 - 4,
                top + PANEL_H - PAD - BUTTON_H, BUTTON_W, BUTTON_H,
                Component.translatable("gui.recursivecraft.region.delete.cancel"),
                button -> onClose()));
        addRenderableWidget(new AeButton(left + PANEL_W - SIDE - BUTTON_W,
                top + PANEL_H - PAD - BUTTON_H, BUTTON_W, BUTTON_H,
                Component.translatable("gui.recursivecraft.region.rename.confirm"),
                button -> confirm()));
    }

    private void confirm() {
        String value = name.getValue().trim();
        if (!value.isEmpty()) {
            // 复用管理页那条动作：feature=<列表>, action=rename, value=名字, number=第几个
            TerminalFeaturesClient.send(feature, "rename", value, index);
            RegionClientState.feedback(Component.translatable(
                    "message.recursivecraft.region_renamed", value).getString(), false);
        }
        onClose();
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(null);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            confirm();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xA8000000);
        AeUi.panel(graphics, left, top, PANEL_W, PANEL_H);
        int x = left + SIDE;
        int right = left + PANEL_W - SIDE;
        Component title = Component.translatable("gui.recursivecraft.region.rename.title");
        graphics.drawString(font, title, x, top + PAD, AeUi.TEXT, false);
        graphics.drawString(font,
                feature.equals("mining_region") ? Component.literal("挖掘选区") : Component.translatable(feature.equals("demagnet")
                        ? "gui.recursivecraft.region.rename.subtitle"
                        : "gui.recursivecraft.region.rename.subtitle_accel"),
                x + font.width(title) + 6, top + PAD, AeUi.FAINT, false);
        graphics.fill(x, top + 21, right, top + 23, AeUi.DIM);
        graphics.fill(x, top + 23, right, top + 24, AeUi.HILITE);
        // 文本框剖面（亮线 1 + 内阴影 2 + 面）；聚焦时面转 #4D4D67，与搜索框同一套反馈
        boolean focused = name != null && name.isFocused();
        graphics.fill(x, top + 29, right, top + 47, AeUi.HILITE);
        graphics.fill(x + 1, top + 30, right - 1, top + 46, AeUi.SHADOW);
        graphics.fill(x + 3, top + 32, right - 3, top + 44, focused ? AeUi.FOCUS : AeUi.FACE);

    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    /** 与主界面同一套三段式按钮（文字对着灰面居中）。 */
    private final class AeButton extends Button {
        private AeButton(int x, int y, int width, int height, Component label, OnPress onPress) {
            super(x, y, width, height, label, onPress, DEFAULT_NARRATION);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
            ProjectionUi.drawButton(graphics, getX(), getY(), width, height,
                    getMessage().getString(), active && isHovered(), active);
        }
    }

    /** 只重写渲染的输入框：输入 / 过滤 / 焦点全留给父类。 */
    private final class RenameBox extends EditBox {
        private final Component hint;

        private RenameBox(int x, int y, int width, int height, Component hint) {
            super(font, x, y, width, height, hint);
            this.hint = hint;
            setBordered(false);
            setTextColor(AeUi.FOCUS);
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partial) {
            if (!isVisible()) return;
            String value = getValue();
            boolean empty = value.isEmpty();
            boolean focused = isFocused();
            String shown = empty ? hint.getString() : value;
            int limit = width - 12;
            if (font.width(shown) > limit) shown = font.plainSubstrByWidth(shown, limit);
            int textY = getY() + (height - 8) / 2;
            int color = focused ? (empty ? 0xFFADB0C4 : AeUi.HILITE)
                    : (empty ? 0xFF5B5F73 : AeUi.FOCUS);
            graphics.drawString(font, shown, getX() + 4, textY, color, false);
            if (focused && (net.minecraft.Util.getMillis() / 300L) % 2L == 0L) {
                int caretX = getX() + 4 + font.width(shown);
                graphics.fill(caretX, textY - 1, caretX + 1, textY + 9, AeUi.HILITE);
            }
        }
    }
}
