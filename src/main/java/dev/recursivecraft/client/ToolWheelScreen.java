package dev.recursivecraft.client;

import dev.recursivecraft.network.ToolBagPayloads;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Ten-slot favorites-only radial tool selector. */
public final class ToolWheelScreen extends Screen {
    private static final int RADIUS = 82;
    private final ToolBagPayloads.State state;
    private final List<Integer> favorites;

    public ToolWheelScreen(ToolBagPayloads.State state) {
        super(Component.translatable("gui.recursivecraft.tool_bag.wheel"));
        this.state = state;
        this.favorites = state.favorites().stream().limit(10).toList();
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0xA8000000);
        int cx = width / 2;
        int cy = height / 2;
        g.drawCenteredString(font, title, cx, cy - 8, 0xFFFFB51C);
        g.drawCenteredString(font, Component.translatable("gui.recursivecraft.tool_bag.wheel_hint"),
                cx, cy + 8, 0xFFD2D4DC);
        for (int index = 0; index < favorites.size(); index++) {
            int extra = favorites.get(index);
            if (extra < 0 || extra >= state.extras().size()) continue;
            int sx = slotX(index, favorites.size(), cx);
            int sy = slotY(index, favorites.size(), cy);
            boolean hover = mouseX >= sx && mouseX < sx + 28 && mouseY >= sy && mouseY < sy + 28;
            g.fill(sx, sy, sx + 28, sy + 28, hover ? 0xFFFFB51C : 0xFF555B70);
            g.fill(sx + 2, sy + 2, sx + 26, sy + 26, hover ? 0xFFFFD77D : 0xFFD2D4DC);
            ItemStack tool = state.extras().get(extra);
            g.renderItem(tool, sx + 6, sy + 6);
            g.drawString(font, index == 9 ? "0" : Integer.toString(index + 1),
                    sx + 2, sy + 2, 0xFF343747, false);
            if (hover) g.renderTooltip(font, tool, mouseX, mouseY);
        }
        if (favorites.isEmpty()) {
            g.drawCenteredString(font, Component.translatable("gui.recursivecraft.tool_bag.no_favorites"),
                    cx, cy + 30, 0xFFFF6B6B);
        }
        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) { }

    @Override public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int cx = width / 2;
        int cy = height / 2;
        for (int index = 0; index < favorites.size(); index++) {
            int sx = slotX(index, favorites.size(), cx);
            int sy = slotY(index, favorites.size(), cy);
            if (mouseX >= sx && mouseX < sx + 28 && mouseY >= sy && mouseY < sy + 28) {
                select(index);
                return true;
            }
        }
        return true;
    }

    @Override public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        int index = keyCode == GLFW.GLFW_KEY_0 ? 9
                : keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_9
                ? keyCode - GLFW.GLFW_KEY_1 : -1;
        if (index >= 0 && index < favorites.size()) {
            select(index);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void select(int wheelIndex) {
        int extra = favorites.get(wheelIndex);
        PacketDistributor.sendToServer(new ToolBagPayloads.Action(
                state.id(), "select", 5 + extra, -1));
        onClose();
    }

    private static int slotX(int index, int count, int cx) {
        double angle = -Math.PI / 2 + Math.PI * 2 * index / Math.max(1, count);
        return cx + (int) Math.round(Math.cos(angle) * RADIUS) - 14;
    }
    private static int slotY(int index, int count, int cy) {
        double angle = -Math.PI / 2 + Math.PI * 2 * index / Math.max(1, count);
        return cy + (int) Math.round(Math.sin(angle) * RADIUS) - 14;
    }
}
