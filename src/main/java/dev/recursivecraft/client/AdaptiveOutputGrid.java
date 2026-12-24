package dev.recursivecraft.client;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

/**
 * 机器界面里「产出 / 产出缓存」的**自适应网格**。
 *
 * <p>产出的物品堆由机器（服务端）压实后经网络包下发成一张 {@code List<ItemStack>}；这里负责
 * 把它铺成「有多少产物就有多少格子」的网格 —— 列数固定 {@link #COLUMNS}，行数按物品数自动算，
 * 超出可视区由调用方传 {@code scroll} 滚动。格子是**纯绘制**的，不是真实菜单槽位：点击取物
 * 走独立网络包，从根上杜绝「虚拟标记被当成真槽位刷物品」。
 *
 * <p>本类只做几何 + 绘制，命中测试返回的是**列表下标**（不是槽位号），取物交给各屏幕自己发包。
 */
final class AdaptiveOutputGrid {
    /** 每行格子数。 */
    static final int COLUMNS = 5;
    /** 格子边长（物品图标 16 留 1px 内边距）。 */
    static final int CELL = 18;
    /** Shared 16px face / 18px pitch; scrollbar lives outside the five columns. */
    static final int STEP = 18;
    static final int WIDTH = COLUMNS * STEP + 8;

    private AdaptiveOutputGrid() {
    }

    /** 给定物品数需要几行。 */
    static int rows(int count) {
        return Math.max(0, (count + COLUMNS - 1) / COLUMNS);
    }

    /** 可视区能容纳多少个物品（一行 {@link #COLUMNS} 个）。 */
    static int visibleCells(int rowsVisible) {
        return COLUMNS * Math.max(1, rowsVisible);
    }

    /** 最大滚动行数（滚到最底时首行是第几行）。 */
    static int maxScroll(int count, int rowsVisible) {
        return Math.max(0, rows(count) - Math.max(1, rowsVisible));
    }

    /** 网格整体高度（按可视行数算）。 */
    static int height(int rowsVisible) {
        return Math.max(1, rowsVisible) * STEP + 2;
    }

    /**
     * 绘制可视区内的格子与物品。
     *
     * <p>只遍历「当前 scroll 行起、最多 rowsVisible 行」的物品，行数再多也不会多画 —— 与
     * 「有多少产物就铺多少格子、看不过来滚轮滚」的需求一致。
     */
    static void render(GuiGraphics graphics, Font font, int x, int y, int rowsVisible,
                       List<ItemStack> items, int scroll, double mouseX, double mouseY) {
        scroll = Math.clamp(scroll, 0, maxScroll(items.size(), rowsVisible));
        AeUi.wellFrame(graphics, x, y, WIDTH, height(rowsVisible));
        int first = scroll * COLUMNS;
        int last = Math.min(items.size(), first + visibleCells(rowsVisible));
        int count = last - first;
        if (count > 0) {
            int usedWidth = Math.min(COLUMNS, count) * STEP;
            int usedHeight = rows(count) * STEP;
            graphics.fill(x + 1, y + 1, x + 1 + usedWidth, y + 1 + usedHeight, AeUi.HILITE);
            graphics.fill(x + 2, y + 2, x + usedWidth, y + usedHeight, AeUi.PANEL);
        }
        for (int index = first; index < last; index++) {
            int cell = index - first;
            int cellX = x + 1 + (cell % COLUMNS) * STEP;
            int cellY = y + 1 + (cell / COLUMNS) * STEP;
            boolean hovered = mouseX >= cellX && mouseX < cellX + CELL
                    && mouseY >= cellY && mouseY < cellY + CELL;
            AeUi.slotFace(graphics, cellX + 1, cellY + 1);
            if (hovered) graphics.renderOutline(cellX, cellY, CELL, CELL, AeUi.ACCENT);
            ItemStack stack = items.get(index);
            graphics.renderItem(stack, cellX + 1, cellY + 1);
            graphics.renderItemDecorations(font, stack, cellX + 1, cellY + 1, "");
            if (stack.getCount() != 1) {
                String amount = Integer.toString(stack.getCount());
                graphics.pose().pushPose(); graphics.pose().translate(0, 0, 200);
                graphics.drawString(font, amount, cellX + 15 - font.width(amount), cellY + 8, 0xFFFFFFFF, true);
                graphics.pose().popPose();
            }
        }
        AeUi.wellScrollbar(graphics, x, y, WIDTH, height(rowsVisible), rowsVisible, scroll, rows(items.size()));
    }

    /** 命中测试：返回被点中的物品下标（相对 items），没命中返回 -1。 */
    static int hitTest(int x, int y, int rowsVisible, List<ItemStack> items, int scroll,
                       double mouseX, double mouseY) {
        if (mouseX < x + 1 || mouseY < y + 1) return -1;
        int column = (int) ((mouseX - x - 1) / STEP);
        int row = (int) ((mouseY - y - 1) / STEP);
        if (column < 0 || column >= COLUMNS || row < 0 || row >= Math.max(1, rowsVisible)) return -1;
        int index = Math.max(0, scroll) * COLUMNS + row * COLUMNS + column;
        return index >= 0 && index < items.size() ? index : -1;
    }

    /** 鼠标是否落在网格区域内（用于把滚轮事件让给网格而不是别处）。 */
    static boolean inside(double mouseX, double mouseY, int x, int y, int rowsVisible) {
        return mouseX >= x && mouseX < x + WIDTH
                && mouseY >= y && mouseY < y + height(rowsVisible);
    }

}
