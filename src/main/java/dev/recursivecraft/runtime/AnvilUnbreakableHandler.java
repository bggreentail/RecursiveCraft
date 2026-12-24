package dev.recursivecraft.runtime;

import java.util.Objects;
import dev.recursivecraft.RecursiveCraftMod;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AnvilUpdateEvent;

/**
 * 铁砧的新功能：<b>两个一样的物品 A 放进去，砸出来一个无法破坏的 A</b>。
 *
 * <p>走 NeoForge 的 {@link AnvilUpdateEvent}（{@code AnvilMenu.createResult()} 一开头就会发），
 * 只要我们把 output 填上，原版那套「合并耐久 / 合并附魔 / 过于昂贵」的逻辑就整段跳过 ——
 * 不需要 mixin，也不会和别的铁砧模组抢同一个注入点。
 *
 * <p>判定口径（「一样」到底一样到什么程度）：
 * <ul>
 *   <li><b>同一个物品</b>（{@code right.is(left.getItem())}）；</li>
 *   <li>左槽物品<b>会掉耐久</b> —— 「无法破坏」对石头、钻石这种物品没有意义，
 *       真给它们挂上只是白吃玩家一个物品；</li>
 *   <li><b>附魔与自定义名一致</b>，但<b>忽略耐久磨损</b>。这一条是有意加严的：
 *       两把附魔不同的剑交回原版去做合并（不然右槽那几条附魔会被我们吞掉），
 *       只有真正「一模一样」的两件才走这条路 —— 也就不会丢任何东西。</li>
 * </ul>
 *
 * <p>费用：铁砧最低消费 1 级，改名再多 1 级（与原版同名同档）。
 * 右槽只消耗 <b>1 个</b>（{@code setMaterialCost}），不是整摞。
 */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID)
public final class AnvilUnbreakableHandler {
    /** 原版铁砧的起步消费就是 1 级；改名那 1 级与原版 {@code createResult} 里 k=1 同源。 */
    private static final long BASE_COST = 1L;

    private AnvilUnbreakableHandler() {
    }

    @SubscribeEvent
    public static void onAnvilUpdate(AnvilUpdateEvent event) {
        ItemStack left = event.getLeft();
        ItemStack right = event.getRight();
        if (left.isEmpty() || right.isEmpty()) return;
        if (!left.isDamageableItem()) return;
        if (!right.is(left.getItem())) return;
        if (!sameEnchantments(left, right) || !Objects.equals(left.get(DataComponents.CUSTOM_NAME),
                right.get(DataComponents.CUSTOM_NAME))) return;

        ItemStack output = left.copy();
        output.setCount(1);
        output.set(DataComponents.UNBREAKABLE, new Unbreakable(true));

        long cost = BASE_COST;
        String name = event.getName();
        if (name != null && name.isBlank()) {
            // 输入框被清空 = 玩家要把自定义名去掉（原版同此口径）。
            if (output.has(DataComponents.CUSTOM_NAME)) {
                output.remove(DataComponents.CUSTOM_NAME);
                cost++;
            }
        } else if (name != null && !name.equals(left.getHoverName().getString())) {
            output.set(DataComponents.CUSTOM_NAME, Component.literal(name));
            cost++;
        }

        event.setOutput(output);
        event.setCost(cost);
        // 右槽只吃一个：留 0 会把整摞都吞掉（见 AnvilUpdateEvent#setMaterialCost 的说明）。
        event.setMaterialCost(1);
    }

    /** 「一样」里唯一被放过的差异是耐久磨损 —— 两把用旧的同款工具照样该能砸成无法破坏。 */
    private static boolean sameEnchantments(ItemStack left, ItemStack right) {
        return EnchantmentHelper.getEnchantmentsForCrafting(left)
                .equals(EnchantmentHelper.getEnchantmentsForCrafting(right));
    }
}
