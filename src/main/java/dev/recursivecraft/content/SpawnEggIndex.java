package dev.recursivecraft.content;

import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;

/**
 * 实体 → 刷怪蛋物品的反查，供刷怪蛋制造板块（E2）使用。
 *
 * <p>原版与大多数模组的蛋在构造时就登记进 {@code SpawnEggItem.BY_ID}，但 NeoForge 的延迟蛋
 * （{@code DeferredSpawnEggItem}，蜜蜂等先注册实体后注册物品的模组）在实体注册完成后才解析
 * 类型。这里统一对物品注册表做一次扫描并缓存：对每个 {@link SpawnEggItem} 读取其默认栈的
 * 实体类型，任何异常都跳过，保证一个坏蛋不会拖垮整张表。</p>
 */
public final class SpawnEggIndex {

    private static volatile Map<EntityType<?>, ItemStack> cached;

    private SpawnEggIndex() { }

    /** @return 该实体对应的刷怪蛋（数量 1），没有则为空栈。 */
    public static ItemStack eggFor(@Nullable EntityType<?> type) {
        if (type == null) return ItemStack.EMPTY;
        return scanned().getOrDefault(type, ItemStack.EMPTY).copy();
    }

    public static boolean hasEgg(@Nullable EntityType<?> type) {
        return !eggFor(type).isEmpty();
    }

    private static Map<EntityType<?>, ItemStack> scanned() {
        Map<EntityType<?>, ItemStack> local = cached;
        if (local != null) return local;
        synchronized (SpawnEggIndex.class) {
            if (cached == null) cached = build();
            return cached;
        }
    }

    private static Map<EntityType<?>, ItemStack> build() {
        Map<EntityType<?>, ItemStack> map = new HashMap<>();
        ResourceLocation typeId;
        ResourceLocation existingId;
        ResourceLocation candidateId;
        for (var item : BuiltInRegistries.ITEM) {
            if (!(item instanceof SpawnEggItem egg)) continue;
            ItemStack stack = egg.getDefaultInstance();
            EntityType<?> type;
            try {
                type = egg.getType(ItemStack.EMPTY);
            } catch (Throwable ignored) {
                continue;
            }
            if (type == null) continue;
            ItemStack existing = map.get(type);
            if (existing == null) {
                map.put(type, stack);
                continue;
            }
            // 同一实体有多个蛋时优先选与实体同命名空间的（例如原版猪蛋优先于其它模组的兼容蛋）。
            typeId = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            existingId = BuiltInRegistries.ITEM.getKey(existing.getItem());
            candidateId = BuiltInRegistries.ITEM.getKey(item);
            if (typeId != null && existingId != null && candidateId != null
                    && !existingId.getNamespace().equals(typeId.getNamespace())
                    && candidateId.getNamespace().equals(typeId.getNamespace())) {
                map.put(type, stack);
            }
        }
        return map;
    }
}
