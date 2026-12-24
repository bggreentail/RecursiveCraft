package dev.recursivecraft.minecraft;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class BlockDrops {
    /** 采样次数：足够把 uniform 区间的最小值稳定取到，又不会拖慢索引。 */
    private static final int SAMPLES = 6;
    /** 同一次会话内同一方块状态的掉落是稳定的，缓存避免重复评估（收取路径会被反复调用）。 */
    private static final Map<BlockState, ItemStack> CACHE = new ConcurrentHashMap<>();

    private BlockDrops() {
    }

    /** 方块自身的物品形态（用于「拿不到掉落时退回方块本体」）。 */
    public static ItemStack blockItem(BlockState state) {
        return state == null || state.isAir() ? ItemStack.EMPTY : new ItemStack(state.getBlock());
    }

    /**
     * 破坏该方块的主掉落（多个不同物品时不建模，返回空）。
     *
     * @return 单物品、数量为多次采样的最小值；无法建模时返回 {@link ItemStack#EMPTY}
     */
    public static ItemStack primary(ServerLevel level, BlockState state) {
        if (level == null || state == null || state.isAir()) return ItemStack.EMPTY;
        ItemStack cached = CACHE.get(state);
        if (cached != null) return cached.copy();
        ItemStack result = evaluate(level, state);
        CACHE.put(state, result);
        return result.copy();
    }

    private static ItemStack evaluate(ServerLevel level, BlockState state) {
        ItemStack found = ItemStack.EMPTY;
        int minimum = Integer.MAX_VALUE;
        for (int sample = 0; sample < SAMPLES; sample++) {
            List<ItemStack> drops = Block.getDrops(state, level, BlockPos.ZERO, null, null, ItemStack.EMPTY);
            if (drops.isEmpty()) return ItemStack.EMPTY;
            for (ItemStack drop : drops) {
                if (drop.isEmpty()) continue;
                if (!found.isEmpty() && !ItemStack.isSameItem(found, drop)) {
                    // 掉多种不同物品（例如原矿 + 副产物）：不建模，避免规划与实收对不上。
                    return ItemStack.EMPTY;
                }
                if (found.isEmpty()) found = drop.copyWithCount(1);
                minimum = Math.min(minimum, drop.getCount());
            }
        }
        return found.isEmpty() || minimum == Integer.MAX_VALUE
                ? ItemStack.EMPTY : found.copyWithCount(Math.max(1, minimum));
    }
}
