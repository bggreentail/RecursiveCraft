package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.network.TerminalFeaturePayloads;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

/** Material recovery is explicit and leaves configuration/upgrade slots intact. */
final class MachineRecoveryScreen extends Screen {
    private final Screen parent;
    private final List<CraftlinePayloads.BindingView> bindings;
    private int page, left, top, rows;
    MachineRecoveryScreen(Screen parent, List<CraftlinePayloads.BindingView> bindings) {
        super(Component.literal("机器材料回收")); this.parent = parent; this.bindings = List.copyOf(bindings);
    }
    @Override protected void init() {
        left = (width - 420) / 2; rows = Math.max(1, Math.min(8, (height - 110) / 32));
        top = (height - (rows * 32 + 92)) / 2;
        page = Math.min(page, Math.max(0, (bindings.size() - 1) / rows));
        for (int i = 0; i < rows && page * rows + i < bindings.size(); i++) {
            var binding = bindings.get(page * rows + i); int y = top + 52 + i * 32;
            addRenderableWidget(AeStyleButton.create(left + 252, y, 76, 20, Component.literal("回收材料"), b -> send(binding, "recover")));
            addRenderableWidget(AeStyleButton.create(left + 334, y, 76, 20, Component.literal("恢复派发"), b -> send(binding, "resume")));
        }
        int bottom = top + 56 + rows * 32;
        addRenderableWidget(AeStyleButton.create(left + 10, bottom, 60, 20, Component.literal("上一页"), b -> { page = Math.max(0, page - 1); rebuildWidgets(); })).active = page > 0;
        addRenderableWidget(AeStyleButton.create(left + 76, bottom, 60, 20, Component.literal("下一页"), b -> { page++; rebuildWidgets(); })).active = (page + 1) * rows < bindings.size();
        addRenderableWidget(AeStyleButton.create(left + 350, bottom, 60, 20, Component.literal("返回"), b -> onClose()));
    }
    private void send(CraftlinePayloads.BindingView b, String action) {
        PacketDistributor.sendToServer(new TerminalFeaturePayloads.Request("machine_recovery", action, b.dimension() + "|" + b.position(), 0));
    }
    @Override public void render(GuiGraphics g, int mx, int my, float dt) {
        g.fill(0, 0, width, height, 0xAA101018);
        AeUi.panel(g, left, top, 420, rows * 32 + 92);
        g.drawString(font, title, left + 10, top + 10, 0xFF413F54, false);
        g.drawString(font, "仅暂停所选机器，当前批次结束后回收；结果显示在聊天栏", left + 10, top + 28, 0xFF413F54, false);
        for (int i = 0; i < rows && page * rows + i < bindings.size(); i++) {
            var b = bindings.get(page * rows + i); var pos = BlockPos.of(b.position());
            var id = ResourceLocation.tryParse(b.block());
            String name = id == null ? b.block() : BuiltInRegistries.BLOCK.get(id).getName().getString();
            g.drawString(font, font.plainSubstrByWidth(name, 232), left + 10, top + 51 + i * 32, 0xFF413F54, false);
            g.drawString(font, font.plainSubstrByWidth(pos.toShortString() + " · " + b.dimension(), 232), left + 10, top + 63 + i * 32, 0xFF696D88, false);
        }
        super.render(g, mx, my, dt);
    }
    @Override public void renderBackground(GuiGraphics g, int mx, int my, float dt) { }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() { minecraft.setScreen(parent); }
}
