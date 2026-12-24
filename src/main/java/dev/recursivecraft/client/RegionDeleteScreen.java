package dev.recursivecraft.client;

import dev.recursivecraft.network.RegionPayloads;
import dev.recursivecraft.runtime.RegionService;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * Delete 的**二次确认**面板（AE 风格，尺寸照设计稿：208 × 129）。
 *
 * <p>版式：标题 + 类型（次要色）→ 分隔线 → 三行属性（范围 / 尺寸 / 类型）→ 红色不可撤销警告 →
 * 右下两颗 48×20 按钮。**默认焦点在「取消」**；面板开着时再按一次 Delete 才算确认，
 * 这样连按 Delete 不会把选区连删。
 *
 * <p>两种删除目标共用这一块面板：**本模组选区**（走 {@link RegionPayloads.Delete}，按玩家级列表下标）
 * 与**磁铁禁区**（走终端那条 {@code demagnet/remove} 动作，按 {@code demagRegions()} 的源下标）。
 */
public final class RegionDeleteScreen extends Screen {
    private static final int PANEL_W = 208;
    private static final int PANEL_H = 129;
    private static final int PAD = 7;
    private static final int SIDE = 8;
    private static final int BUTTON_W = 48;
    private static final int BUTTON_H = 20;
    private static final int ROW_H = 14;
    private static final int LABEL_W = 52;

    private final int index;
    private final RegionService.Region region;
    /**
     * 删的是哪一份列表：{@code null} = 本模组的玩家级选区；否则是终端升级里那份设置的
     * feature 名（{@code demagnet} 磁铁禁区 / {@code accel_region} 加速选区），
     * 走 {@code TerminalFeaturesClient} 的 {@code remove} 动作，按源下标删。
     */
    private final String feature;
    private int left;
    private int top;

    RegionDeleteScreen(int index, RegionService.Region region, String feature) {
        super(Component.translatable("gui.recursivecraft.region.delete.title"));
        this.index = index;
        this.region = region;
        this.feature = feature;
    }

    @Override
    protected void init() {
        left = (width - PANEL_W) / 2;
        top = (height - PANEL_H) / 2;
        addRenderableWidget(new AeButton(
                left + PANEL_W - SIDE - BUTTON_W * 2 - 4, top + PANEL_H - PAD - BUTTON_H,
                BUTTON_W, BUTTON_H,
                Component.translatable("gui.recursivecraft.region.delete.cancel"),
                button -> onClose()));
        addRenderableWidget(new AeButton(
                left + PANEL_W - SIDE - BUTTON_W, top + PANEL_H - PAD - BUTTON_H,
                BUTTON_W, BUTTON_H,
                Component.translatable("gui.recursivecraft.region.delete.confirm"),
                button -> confirm()));
    }

    private void confirm() {
        if (feature != null) {
            // 终端升级里那份设置走终端动作（服务端自己复核对应升级 + 起止下标）
            TerminalFeaturesClient.send(feature, "remove", "", index);
        } else {
            PacketDistributor.sendToServer(new RegionPayloads.Delete(index));
        }
        RegionClientState.clearPending();
        onClose();
    }

    /** 烟测用：这块面板删的是不是磁铁禁区（跨包读，所以要 public）。 */
    public boolean targetsMagnet() {
        return "demagnet".equals(feature);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(null);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_DELETE) {
            confirm();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** 面板与文字都画在背景层：控件（两颗按钮）由 {@code super.render} 之后画上去。 */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.fill(0, 0, width, height, 0xA8000000);
        AeUi.panel(graphics, left, top, PANEL_W, PANEL_H);
        int x = left + SIDE;
        int right = left + PANEL_W - SIDE;

        Component title = Component.translatable("gui.recursivecraft.region.delete.title");
        graphics.drawString(font, title, x, top + PAD, AeUi.TEXT, false);
        Component kind = Component.literal(region.type().label());
        graphics.drawString(font, kind, x + font.width(title) + 6, top + PAD, AeUi.FAINT, false);

        int lineY = top + PAD + 12;
        graphics.fill(x, lineY + 5, right, lineY + 7, AeUi.DIM);
        graphics.fill(x, lineY + 7, right, lineY + 8, AeUi.HILITE);

        BlockPos min = region.min();
        BlockPos max = region.max();
        int rowY = lineY + 12;
        rowY = row(graphics, x, rowY, "range",
                RegionService.at(min) + " → " + RegionService.at(max));
        rowY = row(graphics, x, rowY, "size", Component.translatable(
                "gui.recursivecraft.region.delete.size_value",
                max.getX() - min.getX() + 1,
                max.getY() - min.getY() + 1,
                max.getZ() - min.getZ() + 1, region.blocks()).getString());
        row(graphics, x, rowY, "type", feature != null && feature.equals("mining_region") ? "挖掘升级选区" : Component.translatable(
                feature == null ? "gui.recursivecraft.region.delete.type_value"
                        : "gui.recursivecraft.region.delete.type_"
                                + (feature.equals("demagnet") ? "magnet" : "accel"),
                region.type().label()).getString());

        graphics.drawString(font,
                Component.translatable("gui.recursivecraft.region.delete.warn"),
                x, top + PAD + 12 + 12 + ROW_H * 3 + 6, 0xFFD84F58, false);
    }

    private int row(GuiGraphics graphics, int x, int y, String key, String value) {
        graphics.drawString(font,
                Component.translatable("gui.recursivecraft.region.delete." + key),
                x, y, AeUi.MUTED, false);
        graphics.drawString(font, font.plainSubstrByWidth(value, PANEL_W-SIDE*2-LABEL_W), x + LABEL_W, y, AeUi.TEXT, false);
        return y + ROW_H;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        super.render(graphics, mouseX, mouseY, partialTick);
        if(mouseX>=left+SIDE+LABEL_W && mouseX<left+PANEL_W-SIDE
                && mouseY>=top+31 && mouseY<top+75)graphics.renderTooltip(font,
                java.util.List.of(Component.literal(RegionService.at(region.min())+" → "+RegionService.at(region.max())),
                        Component.literal(region.type().label())),java.util.Optional.empty(),mouseX,mouseY);
    }

    /** 与主界面同一套三段式按钮：只判悬停，文字对着灰面居中。 */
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
}
