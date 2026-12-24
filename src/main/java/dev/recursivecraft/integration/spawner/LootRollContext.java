package dev.recursivecraft.integration.spawner;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;

/** Preserve the requested root ID even for empty, transformed or nested loot tables. */
public final class LootRollContext {
    private LootRollContext() { }
    public static LootContext.Builder builder(LootParams params, ResourceLocation root, RandomSource random) {
        return new LootContext.Builder(params).withOptionalRandomSource(random)
                .withQueriedLootTableId(Objects.requireNonNull(root));
    }
    public static List<ItemStack> roll(LootTable table, LootParams params, ResourceLocation root, RandomSource random) {
        var result=new ArrayList<ItemStack>();
        // The non-raw native entry invokes global modifiers exactly once.
        table.getRandomItems(builder(params,root,random).create(java.util.Optional.empty()),result::add);
        return result;
    }
    public static List<ItemStack> rollSeeded(LootTable table,LootParams params,ResourceLocation root,long seed) {
        var result=new ArrayList<ItemStack>();
        var context=new LootContext.Builder(params).withQueriedLootTableId(Objects.requireNonNull(root))
                .withOptionalRandomSeed(seed).create(java.util.Optional.of(root));
        table.getRandomItems(context,result::add);return result;
    }
}
