package dev.recursivecraft.client;

import appeng.items.tools.GuideItem;
import dev.recursivecraft.content.ManualPatternProviderMenu;
import guideme.GuidesCommon;
import guideme.PageAnchor;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

/** Same 36-pattern/9-return geometry and background as the overloaded provider. */
public final class ManualPatternProviderScreen extends FittedMachineScreen<ManualPatternProviderMenu> {
    private static final ResourceLocation BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            "recursivecraft", "textures/gui/manual_pattern_provider.png");
    private AeUi.IconButton help, flush, blockingOff, blockingOn;

    @Override protected int leftRail() { return 24; }

    public ManualPatternProviderScreen(ManualPatternProviderMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 204; imageHeight = 245;
        titleLabelX = 8; titleLabelY = 6; inventoryLabelX = 8; inventoryLabelY = 150;
    }

    @Override protected void init() {
        super.init();
        help = addRenderableWidget(new AeUi.IconButton(leftPos - 21, topPos + 4, 20, 20, 176, 0, b -> openGuide()));
        help.setTooltip(Tooltip.create(Component.literal("显示苔晶样板供应器使用说明")));
        blockingOff = addRenderableWidget(new AeUi.IconButton(leftPos - 21, topPos + 26, 20, 20, 64, 16, b -> click(1)));
        blockingOn = addRenderableWidget(new AeUi.IconButton(leftPos - 21, topPos + 26, 20, 20, 80, 16, b -> click(1)));
        var blockingTip = Tooltip.create(Component.literal("阻挡模式：开启时，目标机器内已有本配方原料则暂停供料。AE 原版默认关闭。"));
        blockingOff.setTooltip(blockingTip); blockingOn.setTooltip(blockingTip);
        flush = addRenderableWidget(new AeUi.IconButton(leftPos - 21, topPos + 48, 20, 20, 96, 0, b -> click(0)));
        flush.setTooltip(Tooltip.create(Component.literal("将空闲回传缓存送回 AE；解除取消保留前，确认外部机器已停止且产物全部返回。")));
        updateButtons();
    }

    private void click(int id) { minecraft.gameMode.handleInventoryButtonClick(menu.containerId, id); }

    private void openGuide() {
        if (minecraft == null || minecraft.player == null) return;
        GuidesCommon.openGuide(minecraft.player, GuideItem.GUIDE_ID,
                PageAnchor.page(ResourceLocation.fromNamespaceAndPath("recursivecraft", "moss_pattern_provider")));
    }

    @Override protected void containerTick() {
        updateButtons();
    }

    private void updateButtons() {
        blockingOff.visible = !menu.blocking(); blockingOn.visible = menu.blocking();
        blockingOff.active = menu.bound() && !menu.configurationLocked(); blockingOn.active = blockingOff.active;
        flush.active = menu.canFlush();
    }

    @Override protected void renderOverlay(GuiGraphics g, int mx, int my, float partial) {
        // Match vanilla ContainerScreen: the container base does not draw item tooltips.
        renderTooltip(g, mx, my);
    }

    @Override protected boolean ordinarySlot(net.minecraft.world.inventory.Slot slot) {
        return slot.index < 36 || slot.index >= 45;
    }
    @Override protected void renderTooltip(GuiGraphics g, int mx, int my) {
        if (hoveredSlot != null && hoveredSlot.index >= 81 && hoveredSlot.index < 84 && menu.getCarried().isEmpty()) {
            var lines = new java.util.ArrayList<Component>();
            if (hoveredSlot.hasItem()) lines.addAll(getTooltipFromContainerItem(hoveredSlot.getItem()));
            else lines.add(Component.literal("容量卡"));
            lines.add(Component.literal("当前单批上限：" + menu.batchLimit() + " 次配方操作"));
            lines.add(Component.literal(menu.batchLimit() < 1024
                    ? "再装一张：" + menu.batchLimit() * 4 + " 次" : "已达到容量上限"));
            lines.add(Component.literal("扩大投料批次；执行和回收速度由逻辑矩阵控制"));
            g.renderTooltip(font, lines, java.util.Optional.empty(), mx, my);
        } else super.renderTooltip(g, mx, my);
    }

    @Override protected void renderBg(GuiGraphics g, float partial, int mx, int my) {
        g.blit(BACKGROUND, leftPos, topPos, 0, 0, 176, imageHeight, 256, 256);
        // AE's button and upgrade rails are continuous protrusions of the main panel.
        AeUi.sideTab(g, leftPos - 24, topPos, 26, 75, true);
        // The source texture already draws the main slots. Draw only upgrade slots here.
        var first=menu.getSlot(81);
        MachineSlots.upgrades(g, leftPos + first.x, topPos + first.y, 1, 3, true);
        for (int i = 81; i < 84; i++)
            MachineSlots.upgradeMark(g, menu.getSlot(i), leftPos, topPos);
        for (int i = 0; i < 36; i++) if (!menu.getSlot(i).hasItem())
            g.blit(AeUi.ICON_SHEET, leftPos + 8 + i % 9 * 18, topPos + 42 + i / 9 * 18,
                    240, 112, 16, 16, 256, 256);
    }

    @Override protected void renderLabels(GuiGraphics g, int mx, int my) {
        super.renderLabels(g, mx, my);
        g.drawString(font, Component.translatable("gui.ae2.Patterns"), 8, 31, AeUi.TEXT, false);
        g.drawString(font, Component.translatable("gui.ae2.ReturnInventory"), 8, 116, AeUi.TEXT, false);
        String status = menu.busy() ? "加工中" : menu.retained() ? "回传保留" : menu.bound() ? "已绑定" : "未绑定";
        g.drawString(font, status, 176 - font.width(status) - 8, 6, AeUi.MUTED, false);
        g.drawString(font, "单批 " + menu.batchLimit() + " 次", 8, 20, AeUi.MUTED, false);
        String supply = "全方向";
        g.drawString(font, supply + " · 目标 " + menu.availableTargets(), 176 - font.width(supply + " · 目标 " + menu.availableTargets()) - 8, 20, AeUi.MUTED, false);
    }

}
