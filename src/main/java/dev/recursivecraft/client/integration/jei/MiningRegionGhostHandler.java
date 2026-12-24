package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.client.MiningRegionScreen;
import java.util.List;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

/**
 * 从 JEI 把方块拖进区块采矿机的「方块过滤」框：松手即入列。
 *
 * <p>走的是**同一套 GhostIngredient 拖放**，但落点和机器其它 ghost 界面一样只是「投递一个意图」：
 * 目标区是那口自适应框，{@code accept} 把物品交给屏幕发 {@code AddFilter} 网络包，服务端再复核
 * 权限、距离、能不能当过滤项。所以拖进来的东西**永远不会变成真物品**（框本身不是槽位）。
 */
final class MiningRegionGhostHandler implements IGhostIngredientHandler<MiningRegionScreen> {
    @Override
    public <I> List<Target<I>> getTargetsTyped(
            MiningRegionScreen screen, ITypedIngredient<I> ingredient, boolean start) {
        if (!(ingredient.getIngredient() instanceof ItemStack stack)
                || !(stack.getItem() instanceof BlockItem)) {
            return List.of();
        }
        Rect2i area = screen.filterDropArea();
        if (area == null) return List.of();
        return List.of(new Target<I>() {
            @Override public Rect2i getArea() {
                return area;
            }

            @Override public void accept(I item) {
                if (item instanceof ItemStack dropped) screen.dropFilterIngredient(dropped);
            }
        });
    }

    @Override
    public void onComplete() {
    }
}
