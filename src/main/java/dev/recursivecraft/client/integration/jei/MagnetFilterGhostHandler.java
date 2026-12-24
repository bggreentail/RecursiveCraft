package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.client.MagnetUpgradePanel;
import java.util.List;
import appeng.client.gui.me.common.MEStorageScreen;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;

final class MagnetFilterGhostHandler {
    private MagnetFilterGhostHandler() {
    }

    /** 与 {@link ToolSilkGhostHandler} 合并到同一个 ME 终端 ghost 处理器里（见 {@link TerminalGhostHandler}）。 */
    static <I> List<IGhostIngredientHandler.Target<I>> targets(
            MEStorageScreen<?> screen, ITypedIngredient<I> ingredient) {
        if (!(ingredient.getIngredient() instanceof ItemStack stack) || stack.isEmpty()) return List.of();
        Rect2i area = MagnetUpgradePanel.filterDropArea(screen);
        if (area == null) return List.of();
        return List.of(new IGhostIngredientHandler.Target<I>() {
            @Override public Rect2i getArea() {
                return area;
            }

            @Override public void accept(I item) {
                if (item instanceof ItemStack dropped) MagnetUpgradePanel.dropMarker(screen, dropped);
            }
        });
    }
}
