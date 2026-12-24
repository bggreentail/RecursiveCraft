package dev.recursivecraft.client;

import dev.recursivecraft.content.ModContent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** AE CPU information and the resulting Recursive Craft capacities. */
final class TerminalGrowthScreen extends Screen {
    private static final int W = 520, H = 330;
    private record Cpu(String name, long storage, int coprocessors, int lanes,
            boolean aeBusy, boolean orderBusy, boolean selected) { }
    private final Screen previous;
    private CompoundTag data;
    private List<Cpu> cpus = List.of();
    private int matrixStock, scroll, ticks, left, top;
    private float scale;
    private String message = "";

    TerminalGrowthScreen(CompoundTag data, Screen previous) {
        super(Component.literal("合成能力"));
        this.previous = previous;
        receive(data);
    }
    void receive(CompoundTag next) {
        data = next;
        var rows = next.getList("ae_cpus", Tag.TAG_COMPOUND);
        var parsed = new ArrayList<Cpu>();
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.getCompound(i);
            parsed.add(new Cpu(row.getString("name"), row.getLong("storage"),
                    row.getInt("coprocessors"), row.getInt("lanes"),
                    row.getBoolean("ae_busy"), row.getBoolean("order_busy"), row.getBoolean("selected")));
        }
        cpus = List.copyOf(parsed);
        scroll = Math.min(scroll, Math.max(0, cpus.size() - 5));
        matrixStock = 0;
        var materials = next.getList("materials", Tag.TAG_COMPOUND);
        String matrixId = BuiltInRegistries.ITEM.getKey(ModContent.LOGIC_MATRIX.get()).toString();
        for (int i = 0; i < materials.size(); i++) {
            var row = materials.getCompound(i);
            if (row.getString("item").equals(matrixId))
                matrixStock = (int) Math.min(Integer.MAX_VALUE, row.getLong("count"));
        }
        if (next.contains("applied")) message = next.getInt("applied") > 0
                ? "已投入 " + next.getInt("applied") + " 个逻辑矩阵" : "AE 库存不足，未投入矩阵";
    }
    @Override protected void init() {
        scale = Math.max(.1f, Math.min(1f, Math.min((width - 16f) / W, (height - 16f) / H)));
        left = (width - Math.round(W * scale)) / 2;
        top = (height - Math.round(H * scale)) / 2;
    }
    private boolean hit(double x, double y, int a, int b, int w, int h) {
        return x >= a && x < a + w && y >= b && y < b + h;
    }
    private void text(GuiGraphics g, String value, int x, int y, int width, int color) {
        g.drawString(font, font.plainSubstrByWidth(value, width), x, y, color, false);
    }
    private void button(GuiGraphics g, int x, int y, int w, String label, double mx, double my, boolean enabled) {
        AeUpgradeStyle.button(g, x, y, w, 20, enabled && hit(mx, my, x, y, w, 20));
        text(g, label, x + (w - font.width(label)) / 2, y + 6, w - 4,
                enabled ? AeUpgradeStyle.TEXT : AeUpgradeStyle.MUTED);
    }
    private static String compact(long value) {
        if (value >= 1L << 30) return value / (1L << 30) + "G";
        if (value >= 1L << 20) return value / (1L << 20) + "M";
        if (value >= 1L << 10) return value / (1L << 10) + "K";
        return Long.toString(value);
    }
    @Override public void render(GuiGraphics g, int mx, int my, float partial) {
        double x = (mx - left) / scale, y = (my - top) / scale;
        g.fill(0, 0, width, height, 0x90000000);
        g.pose().pushPose(); g.pose().translate(left, top, 0); g.pose().scale(scale, scale, 1);
        AeUpgradeStyle.panel(g, 0, 0, W, H);
        text(g, "合成 CPU / 订单能力", 14, 14, 340, AeUpgradeStyle.TEXT);
        button(g, 450, 8, 56, "返回", x, y, true);
        g.fill(8, 33, W - 8, 35, AeUpgradeStyle.ACCENT);
        AeUpgradeStyle.inset(g, 12, 43, 496, 48, false);
        text(g, "订单名额  " + data.getInt("order_slots") + "（AE 空闲 "
                + data.getInt("available_slots") + "）", 20, 51, 230, AeUpgradeStyle.TEXT);
        text(g, "占用名额  " + data.getInt("active_orders"), 260, 51, 230, AeUpgradeStyle.TEXT);
        text(g, "基础  1 单 / 1 机 / 4K", 20, 71, 230, 0xff245780);
        text(g, "最高并行 " + data.getInt("max_lanes") + " 机 / 最高容量 "
                + compact(data.getLong("max_storage")), 260, 71, 230, 0xff245780);
        AeUpgradeStyle.inset(g, 12, 99, 496, 139, false);
        text(g, "AE 合成 CPU", 20, 106, 190, AeUpgradeStyle.TEXT);
        text(g, "每颗 CPU 各承载一个订单", 286, 106, 213, AeUpgradeStyle.MUTED);
        g.fill(20, 121, 500, 122, AeUpgradeStyle.ACCENT);
        if (cpus.isEmpty()) text(g, "未发现 AE 合成 CPU；仍可使用基础 4K 容量。", 22, 145, 470, AeUpgradeStyle.MUTED);
        for (int i = scroll; i < Math.min(cpus.size(), scroll + 5); i++) {
            var cpu = cpus.get(i); int rowY = 126 + (i - scroll) * 21;
            if ((i & 1) == 0) g.fill(20, rowY, 500, rowY + 20, 0x4056788E);
            text(g, (cpu.selected() ? "★ " : "  ") + cpu.name(), 24, rowY + 6, 176,
                    cpu.selected() ? 0xff245780 : AeUpgradeStyle.TEXT);
            text(g, compact(cpu.storage()) + " 容量", 207, rowY + 6, 89, AeUpgradeStyle.TEXT);
            text(g, cpu.coprocessors() + " 共处理 / " + cpu.lanes() + " 机", 298, rowY + 6, 132, AeUpgradeStyle.TEXT);
            text(g, cpu.aeBusy() ? "AE 忙" : cpu.orderBusy() ? "订单占用" : "空闲",
                    435, rowY + 6, 64, cpu.aeBusy() ? 0xffb53635 : 0xff245780);
        }
        if (cpus.size() > 5) text(g, (scroll + 1) + "–" + Math.min(scroll + 5, cpus.size())
                + " / " + cpus.size(), 440, 225, 60, AeUpgradeStyle.MUTED);
        AeUpgradeStyle.inset(g, 12, 246, 496, 73, false);
        boolean debug = data.getBoolean("debug");
        text(g, "逻辑矩阵：" + data.getString("matrices") + " 个", 20, 253, 170, AeUpgradeStyle.TEXT);
        text(g, "合成 " + data.getLong("effective_operations") + " 次/刻", 190, 253, 152, 0xff245780);
        text(g, "回收 " + data.getLong("return_limit") + "/刻", 346, 253, 154, 0xff245780);
        text(g, debug ? "调试值：每单 " + data.getInt("debug_lanes") + " 机 / "
                + data.getInt("debug_operations") + " 次/刻" : "AE CPU 负责名额；逻辑矩阵负责操作与回收速度",
                20, 272, 476, AeUpgradeStyle.MUTED);
        button(g, 20, 292, 140, "投入逻辑矩阵（" + matrixStock + "）", x, y, matrixStock > 0);
        text(g, message.isEmpty() ? "点击查看 JEI 合成 CPU 配方（并行升级）" : message,
                173, 298, 325, AeUpgradeStyle.TEXT);
        g.pose().popPose();
        if (hit(x, y, 20, 292, 140, 20)) g.renderTooltip(font,
                Component.literal("从 AE 网络投入 1 个逻辑矩阵；只增加合成与回收速度"), mx, my);
    }
    @Override public boolean mouseClicked(double mx, double my, int button) {
        double x = (mx - left) / scale, y = (my - top) / scale;
        if (button == 0 && hit(x, y, 450, 8, 56, 20)) { onClose(); return true; }
        if (button == 0 && hit(x, y, 20, 292, 140, 20) && matrixStock > 0) {
            TerminalFeaturesClient.send("growth", "add",
                    BuiltInRegistries.ITEM.getKey(ModContent.LOGIC_MATRIX.get()).toString(), 1);
            return true;
        }
        if (button == 0 && hit(x, y, 173, 292, 325, 20)) {
            var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse("ae2:crafting_unit"));
            if (!dev.recursivecraft.client.integration.jei.JeiBookmarkBridge.showRecipes(new ItemStack(item)))
                message = "JEI 暂不可用";
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }
    @Override public boolean mouseScrolled(double mx, double my, double horizontal, double vertical) {
        scroll = Math.clamp(scroll - (int) Math.signum(vertical), 0, Math.max(0, cpus.size() - 5));
        return true;
    }
    @Override public void tick() { if (++ticks % 100 == 0) TerminalFeaturesClient.send("growth", "open", "", 0); }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        if (previous instanceof CraftlineTerminalScreen) minecraft.setScreen(previous);
        else { minecraft.setScreen(null); net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                new dev.recursivecraft.network.CraftlinePayloads.OpenAeTerminal()); }
    }
}
