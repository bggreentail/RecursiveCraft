package dev.recursivecraft.client;

import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Keeps tooltip faces and borders above item models, popups and custom screen layers. */
final class GuiLayering {
    private GuiLayering() {
    }

    static void beginTooltip(GuiGraphics graphics) {
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 1_000);
    }

    static void endTooltip(GuiGraphics graphics) {
        graphics.pose().popPose();
    }

    static void tooltip(GuiGraphics graphics, Font font, ItemStack stack, int mouseX, int mouseY) {
        beginTooltip(graphics);
        graphics.renderTooltip(font, stack, mouseX, mouseY);
        endTooltip(graphics);
    }

    static void tooltip(GuiGraphics graphics, Font font, Component text, int mouseX, int mouseY) {
        beginTooltip(graphics);
        graphics.renderTooltip(font, text, mouseX, mouseY);
        endTooltip(graphics);
    }

    static void tooltip(
            GuiGraphics graphics, Font font, List<Component> lines, int mouseX, int mouseY) {
        tooltip(graphics, font, lines, java.util.Optional.empty(), mouseX, mouseY);
    }

    /**
     * 带**自定义组件**的提示（比如图标清单）：文字行在上，组件由 vanilla 排在下面。
     *
     * <p>与小食清单（{@code BeeFeedTooltip}）配套 —— 图标那一块走
     * {@code RegisterClientTooltipComponentFactoriesEvent} 注册的渲染器。
     */
    static void tooltip(GuiGraphics graphics, Font font, List<Component> lines,
                        java.util.Optional<net.minecraft.world.inventory.tooltip.TooltipComponent> image,
                        int mouseX, int mouseY) {
        beginTooltip(graphics);
        graphics.renderTooltip(font, lines, image, mouseX, mouseY);
        endTooltip(graphics);
    }
}
