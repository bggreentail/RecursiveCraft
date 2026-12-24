package dev.recursivecraft.client.integration.jei;

import appeng.client.gui.me.common.MEStorageScreen;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;

/**
 * AE 终端上所有 ghost 拖放的<strong>唯一入口</strong>。
 *
 * <p>JEI 的 {@code addGhostIngredientHandler} 是「一个屏幕类一份处理器」：同一个
 * {@link MEStorageScreen} 注册两次只有一份生效（谁赢看实现，不是我们能控制的）。
 * 所以工具标记（{@link ToolSilkGhostHandler}）和磁铁面板的过滤框
 * （{@link MagnetFilterGhostHandler}）在这里合并成一份，落点各画各的框。
 */
final class TerminalGhostHandler implements IGhostIngredientHandler<MEStorageScreen<?>> {
    private final ToolSilkGhostHandler silk = new ToolSilkGhostHandler();

    @Override
    public <I> List<Target<I>> getTargetsTyped(MEStorageScreen<?> screen,
                                               ITypedIngredient<I> ingredient, boolean start) {
        List<Target<I>> targets = new ArrayList<>(silk.getTargetsTyped(screen, ingredient, start));
        targets.addAll(MagnetFilterGhostHandler.targets(screen, ingredient));
        var feedingArea = dev.recursivecraft.client.FeedingUpgradePanel.filterDropArea(screen);
        var item = ingredient.getIngredient() instanceof net.minecraft.world.item.ItemStack stack ? stack : net.minecraft.world.item.ItemStack.EMPTY;
        if(!item.isEmpty())for(int row=0;row<dev.recursivecraft.client.ReplenishmentLayout.DROP_ROWS;row++) {
            var area=dev.recursivecraft.client.ReplenishmentUpgradePanel.dropArea(screen,row);final int index=row;
            if(area!=null)targets.add(new Target<I>(){
                @Override public Rect2i getArea(){return area;}
                @Override public void accept(I ignored){dev.recursivecraft.client.ReplenishmentUpgradePanel.drop(screen,index,item);}
            });
        }
        for(boolean fuel:new boolean[]{false,true}) {
            var area=dev.recursivecraft.client.SmeltingUpgradePanel.markerDropArea(screen,fuel);
            boolean fe=fuel && ingredient.getIngredient() instanceof appeng.api.stacks.AEKey key
                    && dev.recursivecraft.integration.ae2.AeFeFuelBridge.isFE(key);
            boolean accepted=fe || !item.isEmpty() && (fuel?dev.recursivecraft.runtime.SmeltingFuelService.accepts(item)
                    :dev.recursivecraft.content.SmeltingHeat.tier(item)>0);
            if(area!=null && accepted)targets.add(new Target<I>() {
                @Override public Rect2i getArea() { return area; }
                @Override public void accept(I ignored) {
                    if(fe)dev.recursivecraft.client.SmeltingUpgradePanel.dropFe(screen);
                    else dev.recursivecraft.client.SmeltingUpgradePanel.dropMarker(screen,item,fuel);
                }
            });
        }
        if (feedingArea != null && dev.recursivecraft.client.FeedingUpgradePanel.acceptsMarker(screen, item)) {
            targets.add(new Target<I>() {
                @Override public Rect2i getArea() { return feedingArea; }
                @Override public void accept(I ignored) { dev.recursivecraft.client.FeedingUpgradePanel.dropMarker(screen, item); }
            });
        }
        return targets;
    }

    @Override
    public void onComplete() {
        silk.onComplete();
    }
}
