package dev.recursivecraft.client;

import dev.recursivecraft.content.ModContent;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.nbt.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Live machine rows: one row is one real CPU or a real machine's remaining-capacity facade. */
final class CraftingCpuSidecar extends TerminalSidecarPanel {
    private static final int WIDTH = 200, ROW_Y = 88, ROW_H = 42, VISIBLE = 5;
    private static CraftingCpuSidecar current;
    private record Cpu(String id, String name, long bytes, int lanes, boolean busy, boolean pool,
                       boolean split, boolean supported, CompoundTag task) { }
    private CompoundTag data;
    private List<Cpu> cpus = List.of();
    private String focus = "alpha", message = "";
    private int scroll, ticks;
    private long matrixStock;
    private CraftingCpuSidecar(AbstractContainerScreen<?> screen, CompoundTag data) {
        super(screen, "growth", WIDTH, 430); receiveState(data);
    }
    static void attach(Screen screen, CompoundTag data) {
        if (!(screen instanceof AbstractContainerScreen<?> container) || !(screen instanceof NativeSmeltingTerminal)) return;
        var next = new CraftingCpuSidecar(container, data); next.show(); current = next;
        screen.resize(Minecraft.getInstance(), screen.width, screen.height);
    }
    static void receive(Screen screen, CompoundTag data) { if (current != null && active == current && current.screen == screen) current.receiveState(data); }
    private void receiveState(CompoundTag next) {
        data = next; var rows = new ArrayList<Cpu>();
        var alpha = next.getCompound("alpha_task");
        rows.add(new Cpu("alpha", "α 基础位", 4096, 1, !alpha.isEmpty(), false, false, true, alpha));
        var tags = next.getList("ae_cpus", Tag.TAG_COMPOUND);
        for (var entry : tags) {
            var t = (CompoundTag) entry;
            rows.add(new Cpu(t.getString("id"), t.getString("name"), t.getLong("storage"), t.getInt("lanes"),
                    t.getBoolean("ae_busy") || t.getBoolean("order_busy"), t.getBoolean("quantum_mother"),
                    t.getBoolean("split"), t.getBoolean("supported"), t.getCompound("task")));
        }
        cpus = List.copyOf(rows);
        if (cpus.stream().noneMatch(c -> c.id().equals(focus))) focus = "alpha";
        scroll = Math.min(scroll, Math.max(0, cpus.size() - VISIBLE));
        matrixStock = 0;
        for (var entry : next.getList("materials", Tag.TAG_COMPOUND)) {
            var t = (CompoundTag)entry;
            if (t.getString("item").equals("recursivecraft:logic_matrix")) matrixStock = t.getLong("count");
        }
        if (next.getBoolean("selected_cpu_missing")) message = "首选执行位暂不可用，自动尝试其他 CPU";
        else if (next.contains("applied")) message = next.getInt("applied") > 0 ? "已投入 " + next.getInt("applied") + " 个矩阵" : "矩阵库存不足";
        else if (next.getBoolean("quantum_cpu_upgrade")) message = "旧量子核心待退回：请腾出 AE 存储空间";
        else message = "";
    }
    @Override ItemStack icon() { return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse("ae2:crafting_unit"))); }
    @Override String title() { return "合成 CPU 与速度"; }
    private static String compact(long n) {
        if (n >= 1L << 30) return String.format(java.util.Locale.ROOT, "%.1fG", n / (double)(1L << 30));
        if (n >= 1L << 20) return String.format(java.util.Locale.ROOT, "%.1fM", n / (double)(1L << 20));
        if (n >= 1024) return String.format(java.util.Locale.ROOT, "%.1fK", n / 1024d);
        return Long.toString(n);
    }
    private static void label(GuiGraphics g, String s, int x, int y, int color) { JoinedUpgradeSidecar.drawText(g, s, x, y, color); }
    private static void statIcon(GuiGraphics g, int x, int y, int atlasY) {
        // AE2 Icon.S_PROCESSOR / Icon.S_STORAGE are real 10×10 pixels in states.png.
        g.blit(AeUi.ICON_SHEET, x, y, 208, atlasY, 10, 10);
    }
    private void button(GuiGraphics g, String s, int x, int y, int w, int mx, int my, boolean enabled) {
        AeUi.button(g, x, y, w, 20, enabled && hit(mx,my,x,y,w,20), enabled);
        label(g,s,x+6,y+6,enabled?AeUi.HILITE:AeUi.DISABLED_TEXT);
    }
    private boolean canAuto() { return data.getBoolean("manual_cpu"); }
    private Cpu focusedCpu() {
        return cpus.stream().filter(c -> c.id().equals(focus)).findFirst().orElse(null);
    }
    private static boolean canPrefer(Cpu cpu) {
        return cpu != null && cpu.supported() && (!cpu.split() || cpu.pool());
    }
    @Override void draw(GuiGraphics g, int mx, int my, float partial) {
        boolean manual = canAuto();
        label(g, manual ? "分配：首选优先" : "分配：自动接单", 8, 40, AeUi.TEXT);
        button(g,"自动分配",8,56,70,mx,my,manual);
        var focused = focusedCpu();
        button(g,"设为首选",84,56,74,mx,my,canPrefer(focused));
        label(g, data.getInt("active_orders") + " 单", 164, 63, AeUi.TEXT);
        String preferred = data.getString("selected_cpu_id").isEmpty() ? "alpha" : data.getString("selected_cpu_id");
        for (int i=scroll;i<Math.min(cpus.size(),scroll+VISIBLE);i++) {
            var c=cpus.get(i); int y=ROW_Y+(i-scroll)*ROW_H;
            g.fill(8,y,WIDTH-8,y+39,AeUi.EDGE);
            g.fill(9,y+1,WIDTH-9,y+38,c.id().equals(focus)?AeUi.ACCENT:AeUi.FACE);
            String type = c.id().equals("alpha") ? "基础" : c.pool() ? "可分裂" : c.split() ? "子 CPU" : "AE 原生";
            String name = Minecraft.getInstance().font.plainSubstrByWidth(c.name(),
                    manual && preferred.equals(c.id()) ? 132 : 138);
            label(g,name+(manual&&preferred.equals(c.id())?" ★":""),14,y+4,AeUi.TEXT);
            label(g,type,WIDTH-44,y+4,AeUi.TEXT);
            statIcon(g,14,y+16,234); // AE 原版处理器图标：并行机器数
            label(g,Integer.toString(c.lanes()),27,y+17,AeUi.TEXT);
            statIcon(g,57,y+16,224); // AE 原版存储图标：可用容量
            label(g,compact(c.bytes())+"B",70,y+17,AeUi.TEXT);
            String status = !c.supported()?"暂不支持原生提交":c.busy()?c.task().isEmpty()?"AE 任务占用":"本模组 · "+c.task().getInt("completed")+"/"+c.task().getInt("total")+" 步回收":c.pool()?"剩余容量 · 按线程接单":"空闲 · 可接 1 单";
            label(g,Minecraft.getInstance().font.plainSubstrByWidth(status,WIDTH-27),14,y+29,AeUi.TEXT);
        }
        label(g,data.getBoolean("quantum_available")?"分裂 CPU 已接入":"接入分裂 CPU 后启用",8,304,AeUi.TEXT);
        label(g,(scroll+1)+"–"+Math.min(cpus.size(),scroll+VISIBLE)+"/"+cpus.size(),WIDTH-48,317,AeUi.TEXT);
        g.fill(8,328,WIDTH-8,329,AeUi.HILITE);
        label(g,"逻辑矩阵 "+data.getString("matrices"),8,337,AeUi.TEXT);
        label(g,"执行 "+compact(data.getLong("effective_operations"))+" 次/刻",8,352,AeUi.TEXT);
        label(g,"回收 "+compact(data.getLong("return_limit"))+" /刻",8,367,AeUi.TEXT);
        button(g,"投入 1 个",8,383,80,mx,my,matrixStock>=1);
        button(g,"投入 64 个",94,383,88,mx,my,matrixStock>=64);
        label(g,"库存 "+compact(matrixStock),8,409,AeUi.TEXT);
        if (!message.isEmpty()) label(g,Minecraft.getInstance().font.plainSubstrByWidth(message,WIDTH-20),8,420,AeUi.RED);
    }
    @Override void click(double x,double y,int button) {
        if(button!=0)return;
        if(hit(x,y,8,56,70,20) && canAuto()) TerminalFeaturesClient.send("growth","auto","",0);
        else if(hit(x,y,84,56,74,20)) {
            var c = focusedCpu();
            if (!canPrefer(c)) return;
            TerminalFeaturesClient.send("growth","select",c.id(),0);
        } else if(hit(x,y,8,ROW_Y,WIDTH-16,ROW_H*VISIBLE)) {
            int index=scroll+((int)y-ROW_Y)/ROW_H;if(index<cpus.size())focus=cpus.get(index).id();
        } else if(hit(x,y,8,383,80,20)&&matrixStock>=1)TerminalFeaturesClient.send("growth","add","recursivecraft:logic_matrix",1);
        else if(hit(x,y,94,383,88,20)&&matrixStock>=64)TerminalFeaturesClient.send("growth","add","recursivecraft:logic_matrix",64);
        else return;
        UpgradeClickSound.play();
    }
    @Override void scroll(double x,double y,double delta) { if(hit(x,y,8,ROW_Y,WIDTH-16,ROW_H*VISIBLE))scroll=Math.clamp(scroll-(int)Math.signum(delta),0,Math.max(0,cpus.size()-VISIBLE)); }
    @Override void closed() { current=null; }
    static void tickCurrent() { if(current!=null&&active==current&&Minecraft.getInstance().screen==current.screen&&++current.ticks%20==0)TerminalFeaturesClient.send("growth","open","",0); }
}

