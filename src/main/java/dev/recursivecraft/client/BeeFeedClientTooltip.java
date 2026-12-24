package dev.recursivecraft.client;

import dev.recursivecraft.content.BeeFeedTooltip;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.world.item.ItemStack;

/**
 * 小食清单的渲染：一行一份「物品图标 + 中文名」。
 *
 * <p>行高 18 与原版 tooltip 的行距同节奏；名字直接用物品的本地化名（{@code getHoverName()}），
 * 所以整合包的汉化包翻了什么就显示什么。
 */
public final class BeeFeedClientTooltip implements ClientTooltipComponent {
    private static final int ROW_H = 18;
    private static final int ICON = 16;

    private final BeeFeedTooltip tooltip;

    public BeeFeedClientTooltip(BeeFeedTooltip tooltip) {
        this.tooltip = tooltip;
    }

    @Override
    public int getHeight() {
        return Math.max(0, tooltip.items().size() * ROW_H);
    }

    @Override
    public int getWidth(Font font) {
        int width = 0;
        for (ItemStack stack : tooltip.items()) {
            width = Math.max(width, ICON + 4 + font.width(label(stack)));
        }
        return width;
    }

    @Override
    public void renderImage(Font font, int x, int y, GuiGraphics graphics) {
        int rowY = y;
        for (ItemStack stack : tooltip.items()) {
            graphics.renderItem(stack, x, rowY);
            graphics.renderItemDecorations(font, stack, x, rowY);
            graphics.drawString(font, label(stack), x + ICON + 4, rowY + 4, 0xFFFFFFFF, true);
            rowY += ROW_H;
        }
    }

    /** 名字 + 需要几份（PB 的 {@code breedingItemCount}）。 */
    private static String label(ItemStack stack) {
        String name = stack.getHoverName().getString();
        return stack.getCount() > 1 ? name + " ×" + stack.getCount() : name;
    }
}
