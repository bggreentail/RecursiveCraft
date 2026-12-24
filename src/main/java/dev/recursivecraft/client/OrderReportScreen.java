package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Read-only report for one completed order, using its persisted runtime samples. */
final class OrderReportScreen extends Screen {
    private final Screen previous;
    private final CraftlinePayloads.OrderDetail detail;

    OrderReportScreen(Screen previous, CraftlinePayloads.OrderDetail detail) {
        super(Component.literal("合成报告"));
        this.previous = previous;
        this.detail = detail;
    }

    private int panelWidth() { return Math.min(520, width - 20); }
    private int panelHeight() { return Math.min(290, height - 20); }
    private int left() { return (width - panelWidth()) / 2; }
    private int top() { return (height - panelHeight()) / 2; }

    @Override protected void init() {
        addRenderableWidget(AeStyleButton.createTerminal(left() + panelWidth() - 86,
                top() + panelHeight() - 30, 72, 20, Component.literal("返回"), button -> onClose()));
    }

    @Override public void onClose() { minecraft.setScreen(previous); }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x88000000);
        int x = left(), y = top(), w = panelWidth(), h = panelHeight();
        AeUi.panel(g, x, y, w, h);
        g.fill(x + 3, y + 3, x + w - 3, y + 5, AeUi.ACCENT);
        g.drawString(font, title, x + 14, y + 13, AeUi.TEXT, false);
        String target = CraftlineTerminalScreen.resourceName(detail.target()).getString()
                + " ×" + detail.requested();
        g.drawString(font, font.plainSubstrByWidth(target, w - 28), x + 14, y + 31,
                AeUi.MUTED, false);
        AeUi.card(g, x + 10, y + 48, w - 20, 149);
        g.drawString(font, "耗时分布", x + 18, y + 57, AeUi.TEXT, false);
        String elapsed = "总耗时 " + OrderTimingReport.time(detail.elapsedTicks());
        g.drawString(font, elapsed, x + w - 18 - font.width(elapsed), y + 57,
                AeUi.MUTED, false);
        g.fill(x + 18, y + 71, x + w - 18, y + 72, AeUi.HILITE);
        g.drawString(font, "主要瓶颈  " + OrderTimingReport.bottleneck(detail),
                x + 18, y + 79, AeUi.TEXT, false);
        long[] ticks = { detail.inputWaitTicks(), detail.machineWaitTicks(),
                detail.networkWaitTicks(), detail.runningTicks() };
        String[] labels = { "等待材料", "等待机器 / 回传", "等待网络", "执行调度" };
        int[] colors = { 0xFFD1973D, 0xFF5E9CAF, 0xFFB16C69, 0xFF4EAC7A };
        long sum = 0;
        for (long value : ticks) sum += value;
        int barWidth = Math.max(20, w - 235);
        for (int i = 0; i < ticks.length; i++) {
            int rowY = y + 97 + i * 23;
            g.drawString(font, labels[i], x + 18, rowY + 2, AeUi.TEXT, false);
            AeUi.wellFrame(g, x + 124, rowY, barWidth, 12);
            if (sum > 0 && ticks[i] > 0) {
                int innerWidth = barWidth - 2;
                int filled = Math.max(1, (int) Math.round(innerWidth * ticks[i] / (double) sum));
                g.fill(x + 125, rowY + 1, x + 125 + filled, rowY + 11, colors[i]);
            }
            String value = OrderTimingReport.time(ticks[i]);
            g.drawString(font, value, x + w - 18 - font.width(value), rowY + 2,
                    AeUi.MUTED, false);
        }
        AeUi.card(g, x + 10, y + 203, w - 20, 52);
        g.drawString(font, "电力负载", x + 18, y + 210, AeUi.TEXT, false);
        if (detail.powerSamples() > 0) {
            g.drawString(font, String.format(java.util.Locale.ROOT,
                    "平均 %.1f FE/t   峰值 %.1f FE/t",
                    detail.averagePower(), detail.peakPower()),
                    x + 18, y + 225, AeUi.TEXT, false);
            g.drawString(font, "依据原生用电采样 · " + detail.powerSamples() + " 次",
                    x + 18, y + 239, AeUi.MUTED, false);
        } else {
            g.drawString(font, "未测得", x + 18, y + 225,
                    AeUi.MUTED, false);
            g.drawString(font, "仅支持可读取原生用电量的机器", x + 18, y + 239,
                    AeUi.MUTED, false);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Custom panel is already drawn before Screen.render; a second vanilla
        // background pass would blur the report itself.
    }
}
