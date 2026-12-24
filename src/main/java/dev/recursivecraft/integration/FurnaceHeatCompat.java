package dev.recursivecraft.integration;

import java.util.Map;
import java.util.LinkedHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.AbstractFurnaceBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.component.CustomData;

/** Reads registered furnace implementations. Never places, ticks or fuels a probe in the world. */
public final class FurnaceHeatCompat {
    public record Profile(double ticks, String source) {
        public boolean known() { return Double.isFinite(ticks) && ticks > 0 && Double.isFinite(200d / ticks); }
        public double speed() { return known() ? 200d / ticks : 0; }
    }
    private record Cached(long expires, Profile profile) {}
    private record Key(net.minecraft.world.item.Item item, DataComponentPatch components, HolderLookup.Provider registries) { }
    private static final Map<Key,Cached> CACHE = new LinkedHashMap<>();
    private static final Profile UNKNOWN = new Profile(0,"unknown");
    private FurnaceHeatCompat() {}

    public static boolean isFurnace(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem item) || !(item.getBlock() instanceof EntityBlock)) return false;
        if (item.getBlock() instanceof AbstractFurnaceBlock) return true;
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        String name=id.getPath();
        if (id.getNamespace().equals("beyonddimensions") && name.contains("smoker")) return true;
        if (name.contains("furnace") || name.contains("smelter") || name.contains("smelting_factory")) return true;
        for(Class<?> type=item.getBlock().getClass();type!=null;type=type.getSuperclass())
            if(type.getSimpleName().toLowerCase(java.util.Locale.ROOT).contains("furnace"))return true;
        return false;
    }

    public static synchronized Profile profile(ItemStack stack) {
        return profile(stack, null);
    }
    public static synchronized Profile profile(ItemStack stack, Level level) {
        if(!isFurnace(stack))return UNKNOWN;
        Key key = new Key(stack.getItem(), stack.getComponentsPatch(), level == null ? null : level.registryAccess());
        long now=System.nanoTime();var cached=CACHE.get(key);
        if(cached!=null&&now<cached.expires())return cached.profile();
        Profile result=read(stack, level);
        if (CACHE.size() >= 512) CACHE.remove(CACHE.keySet().iterator().next());
        CACHE.put(key,new Cached(now+(result.known()?5_000_000_000L:1_000_000_000L),result));
        return result;
    }

    private static Profile read(ItemStack stack, Level level) {
        try {
            var block=((BlockItem)stack.getItem()).getBlock();
            var state = block.defaultBlockState();
            var properties = stack.get(DataComponents.BLOCK_STATE);
            if (properties != null) state = properties.apply(state);
            var probe=((EntityBlock)block).newBlockEntity(BlockPos.ZERO,state);
            if(probe==null)return UNKNOWN;
            if (level != null) {
                // Detached: never inserted in a chunk, loaded, ticked, fueled or given a recipe.
                CustomData saved = stack.getOrDefault(DataComponents.BLOCK_ENTITY_DATA, CustomData.EMPTY);
                if (!saved.isEmpty()) probe.loadCustomOnly(saved.copyTag(), level.registryAccess());
            }
            probe.applyComponentsFromItemStack(stack);
            var reading = FurnaceHeatReaders.read(probe, level == null ? null : level.registryAccess());
            if (reading.known()) return new Profile(reading.ticks(), reading.source());
            if (FurnaceHeatReaders.family(probe, "com.wintercogs.beyonddimensions.common.block.entity.BaseNetFurnaceBlockEntity")) {
                // This family uses unmodified vanilla recipe durations, including its blast/smoke types.
                boolean fast = FurnaceHeatReaders.family(probe, "com.wintercogs.beyonddimensions.common.block.entity.NetBlastFurnaceBlockEntity")
                        || FurnaceHeatReaders.family(probe, "com.wintercogs.beyonddimensions.common.block.entity.NetSmokerBlockEntity");
                return new Profile(fast ? 100 : 200, "beyonddimensions/vanilla-recipe");
            }
            // Vanilla identities are exact: subclasses get their own public duration API first.
            if(probe.getClass()==BlastFurnaceBlockEntity.class || probe.getClass()==SmokerBlockEntity.class)return new Profile(100,"vanilla");
            if(probe.getClass()==FurnaceBlockEntity.class)return new Profile(200,"vanilla");
            return UNKNOWN;
        } catch(RuntimeException | LinkageError ignored) { return UNKNOWN; }
    }
}
