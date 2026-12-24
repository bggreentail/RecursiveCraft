package dev.recursivecraft.client;

import cy.jdkdigital.productivebees.client.render.ingredient.BeeRenderer;
import cy.jdkdigital.productivebees.common.crafting.ingredient.BeeIngredient;
import cy.jdkdigital.productivebees.common.crafting.ingredient.BeeIngredientFactory;
import cy.jdkdigital.productivebees.common.item.BeeCage;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

final class BeeIconRenderer {
    /** 蜂种 → JEI 图标实体（同一个蜂种只查一次）。 */
    private static final Map<String, BeeIngredient> CACHE = new HashMap<>();

    private BeeIconRenderer() {
    }

    /** 蜂笼 → 这只蜂的图标数据；拿不到（空笼 / 未知蜂种 / 还没读到蜂种数据）返回 null。 */
    @Nullable
    static BeeIngredient ingredientOf(ItemStack cage) {
        if (cage == null || cage.isEmpty()) return null;
        String beeType = BeeCage.getBeeType(cage);
        if (beeType == null || beeType.isEmpty()) return null;
        if (CACHE.containsKey(beeType)) return CACHE.get(beeType);
        BeeIngredient found = null;
        try {
            found = BeeIngredientFactory.getOrCreateList().get(beeType);
        } catch (RuntimeException ignored) {
            // 蜂种数据还没准备好（资源重载中途）：这一帧先退回原版画法
        }
        CACHE.put(beeType, found);
        return found;
    }

    /**
     * 在 16×16 的槽位里画这只蜂（坐标就是槽位左上角）。
     *
     * @return 真画上了返回 true；拿不到图标返回 false，调用方退回原版（画蜂笼物品）
     */
    static boolean render(GuiGraphics graphics, ItemStack cage, int x, int y) {
        BeeIngredient ingredient = ingredientOf(cage);
        if (ingredient == null) return false;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) return false;
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        // BeeRenderer 自己按 JEI 那套（+7,+12 的落点、190°/20°/20° 的朝向、整数倍缩放）画，
        // 并把蜂设成「静态姿态」—— 但 tickCount 跟着玩家走，翅膀照样扇，也就是那份"动画图标"。
        BeeRenderer.render(graphics, 0, 0, ingredient, minecraft);
        pose.popPose();
        return true;
    }
}
