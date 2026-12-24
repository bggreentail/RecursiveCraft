package dev.recursivecraft.integration.ae2;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageHelper;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import dev.recursivecraft.runtime.CraftResource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.fml.ModList;

public final class AeStorageAccess {
    private AeStorageAccess() {
    }

    public static Map<Item, Long> snapshotItems(IGrid grid) {
        Map<Item, Long> result = new LinkedHashMap<>();
        for (var entry : grid.getStorageService().getCachedInventory()) {
            if (entry.getKey() instanceof AEItemKey itemKey && entry.getLongValue() > 0) {
                result.merge(itemKey.getItem(), entry.getLongValue(), AeStorageAccess::saturatedAdd);
            }
        }
        return Map.copyOf(result);
    }

    public static Map<CraftResource, Long> snapshotResources(IGrid grid) {
        var isolated = dev.recursivecraft.runtime.OrderSandbox.snapshot(grid);
        if (isolated != null) {
            Map<CraftResource, Long> resources = new LinkedHashMap<>();
            isolated.forEach((key, amount) -> {
                CraftResource resource = resource(key);
                if (resource != null && amount > 0) resources.merge(resource, amount, AeStorageAccess::saturatedAdd);
            });
            return Map.copyOf(resources);
        }
        return snapshotResourceState(grid).resources();
    }

    /** Count each registered fluid bucket as its contained fluid, without hiding the item. */
    public static Map<CraftResource, Long> withFluidContainerSubstitutes(
            Map<CraftResource, Long> source) {
        Map<CraftResource, Long> result = new LinkedHashMap<>(source);
        for (var entry : source.entrySet()) {
            if (entry.getValue()<=0 || entry.getKey().kind()!=CraftResource.Kind.ITEM) continue;
            Item item=BuiltInRegistries.ITEM.get(entry.getKey().id());
            if (item instanceof net.minecraft.world.item.BucketItem bucket && bucket.content != Fluids.EMPTY
                    && filledBucket(CraftResource.fluid(bucket.content)) == item)
                addBucketFluid(result,item,CraftResource.fluid(bucket.content));
        }
        return Map.copyOf(result);
    }

    private static void addBucketFluid(
            Map<CraftResource, Long> values, Item bucket, CraftResource fluid) {
        long buckets = values.getOrDefault(CraftResource.item(bucket), 0L);
        if (buckets <= 0) return;
        long amount = buckets > Long.MAX_VALUE / 1_000L ? Long.MAX_VALUE : buckets * 1_000L;
        values.merge(fluid, amount, AeStorageAccess::saturatedAdd);
    }

    public static Item filledBucket(CraftResource resource) {
        if (resource == null || resource.kind() != CraftResource.Kind.FLUID) return Items.AIR;
        Fluid fluid=BuiltInRegistries.FLUID.get(resource.id());
        Item bucket=fluid.getBucket();
        // Only use a bucket that actually contains this fluid (exclude empty/fish buckets).
        return bucket instanceof net.minecraft.world.item.BucketItem filled
                && CraftResource.fluid(filled.content).equals(resource) ? bucket : Items.AIR;
    }

    public static AeInventorySnapshotCache.Snapshot snapshotResourceState(IGrid grid) {
        var snapshot=AeInventorySnapshotCache.capture(grid);
        var remainder=dev.recursivecraft.runtime.MachineRefunds.bucketFluids(grid);
        if(remainder.amounts().isEmpty() && remainder.revision()==0)return snapshot;
        var amounts=new LinkedHashMap<>(snapshot.resources());
        remainder.amounts().forEach((key,value)->amounts.merge(key,value,AeStorageAccess::saturatedAdd));
        return new AeInventorySnapshotCache.Snapshot(Map.copyOf(amounts),snapshot.revision()+remainder.revision(),snapshot.incremental());
    }

    public static CraftResource resource(AEKey key) {
        if (key instanceof AEItemKey item) return CraftResource.item(item.getReadOnlyStack());
        if (key instanceof AEFluidKey fluid) return CraftResource.fluid(fluid.getFluid());
        CraftResource lightning = AeLightningBridge.resource(key);
        if (lightning != null) return lightning;
        if (ModList.get().isLoaded("mekanism") && ModList.get().isLoaded("appmek")) {
            CraftResource chemical = MekanismAeBridge.resource(key);
            if (chemical != null) return chemical;
        }
        return null;
    }

    public static AEKey key(CraftResource resource) {
        return switch (resource.kind()) {
            case ITEM -> resource.variant().isEmpty()
                    ? AEItemKey.of(BuiltInRegistries.ITEM.get(resource.id()).getDefaultInstance()) : null;
            case FLUID -> AEFluidKey.of(BuiltInRegistries.FLUID.get(resource.id()));
            case EXPERIENCE -> null;
            case LIGHTNING -> AeLightningBridge.key(resource);
            case CHEMICAL -> ModList.get().isLoaded("mekanism")
                    && ModList.get().isLoaded("appmek")
                            ? MekanismAeBridge.key(resource) : null;
        };
    }

    public static AEKey key(CraftResource resource, HolderLookup.Provider registries) {
        if (resource == null) return null;
        if (dev.recursivecraft.runtime.BeeResources.predicate(resource)) return null;
        return resource.kind() == CraftResource.Kind.ITEM
                ? AEItemKey.of(resource.itemStack(registries)) : key(resource);
    }

    /** O(1) lookup used by live JEI checklists; never walks the full AE inventory. */
    public static long storedAmount(
            IGrid grid, CraftResource resource, HolderLookup.Provider registries) {
        if (dev.recursivecraft.runtime.BeeResources.predicate(resource)) {
            long total=0;
            for(var entry:snapshotItemKeys(grid).entrySet())
                if(dev.recursivecraft.runtime.BeeResources.matches(resource,CraftResource.item(entry.getKey().getReadOnlyStack())))
                    total=saturatedAdd(total,entry.getValue());
            return total;
        }
        AEKey key = key(resource, registries);
        long amount = key == null ? 0 : grid.getStorageService().getCachedInventory().get(key);
        if(resource.kind()==CraftResource.Kind.FLUID)amount=saturatedAdd(amount,
                dev.recursivecraft.runtime.MachineRefunds.bucketFluids(grid).amounts().getOrDefault(resource,0L));
        Item bucket = filledBucket(resource);
        if (bucket == Items.AIR) return amount;
        AEItemKey bucketKey = AEItemKey.of(bucket.getDefaultInstance());
        long bucketCount = bucketKey == null
                ? 0 : grid.getStorageService().getCachedInventory().get(bucketKey);
        long bucketAmount = bucketCount > Long.MAX_VALUE / 1_000L
                ? Long.MAX_VALUE : bucketCount * 1_000L;
        return saturatedAdd(amount, bucketAmount);
    }

    public static List<StoredStack> snapshotStacks(IGrid grid) {
        List<StoredStack> result = new ArrayList<>();
        for (var entry : grid.getStorageService().getCachedInventory()) {
            if (entry.getKey() instanceof AEItemKey itemKey && entry.getLongValue() > 0) {
                result.add(new StoredStack(itemKey.toStack(), entry.getLongValue()));
            }
        }
        result.sort(Comparator.comparing((StoredStack value) -> value.key().getHoverName().getString())
                .thenComparing(value -> value.key().getItem().toString()));
        return List.copyOf(result);
    }

    /** Exact item-key snapshot used by integrations that must preserve components/NBT. */
    public static Map<AEItemKey, Long> snapshotItemKeys(IGrid grid) {
        Map<AEItemKey, Long> result = new LinkedHashMap<>();
        var isolated = dev.recursivecraft.runtime.OrderSandbox.snapshot(grid);
        for (var entry : (isolated == null ? AeInventorySnapshotCache.keys(grid) : isolated).entrySet()) {
            if (entry.getKey() instanceof AEItemKey itemKey && entry.getValue() > 0) {
                result.merge(itemKey, entry.getValue(), AeStorageAccess::saturatedAdd);
            }
        }
        return Map.copyOf(result);
    }

    public static List<AvailableItem> matching(IGrid grid, Ingredient ingredient) {
        List<AvailableItem> result = new ArrayList<>();
        var isolated = dev.recursivecraft.runtime.OrderSandbox.snapshot(grid);
        for (var entry : (isolated == null ? AeInventorySnapshotCache.keys(grid) : isolated).entrySet()) {
            if (entry.getKey() instanceof AEItemKey itemKey
                    && entry.getValue() > 0
                    && ingredient.test(itemKey.getReadOnlyStack())) {
                result.add(new AvailableItem(itemKey, entry.getValue()));
            }
        }
        result.sort(Comparator.comparingLong(AvailableItem::amount).reversed()
                .thenComparing(value -> value.key().getId().toString()));
        return List.copyOf(result);
    }

    public static List<AvailableFood> availableFoods(IGrid grid) {
        return availableFoods(grid, null);
    }

    public static List<AvailableFood> availableFoods(IGrid grid, net.minecraft.world.entity.LivingEntity eater) {
        List<AvailableFood> result = new ArrayList<>();
        for (var entry : grid.getStorageService().getCachedInventory()) {
            if (!(entry.getKey() instanceof AEItemKey key) || entry.getLongValue() <= 0) continue;
            FoodProperties food = key.getReadOnlyStack().getFoodProperties(eater);
            if (food != null) result.add(new AvailableFood(key, entry.getLongValue(), food));
        }
        return List.copyOf(result);
    }

    public static long extract(IGrid grid, AEItemKey key, long amount, boolean simulate, ServerPlayer player) {
        return extract(grid, (AEKey) key, amount, simulate, player);
    }

    public static long extract(IGrid grid, AEKey key, long amount, boolean simulate, ServerPlayer player) {
        if (key == null || amount<=0) return 0;
        Long isolated = dev.recursivecraft.runtime.OrderSandbox.extract(grid, key, amount, simulate);
        if (isolated != null) return isolated;
        long extracted=StorageHelper.poweredExtraction(grid.getEnergyService(), storage(grid), key, amount,
                IActionSource.ofPlayer(player), simulate ? Actionable.SIMULATE : Actionable.MODULATE);
        return extracted>=amount || !(key instanceof AEFluidKey)?extracted:extracted+
                dev.recursivecraft.runtime.MachineRefunds.extractBucketFluid(player,grid,key,amount-extracted,simulate);
    }

    /** Automated extraction for a persistent machine whose owner may be offline. */
    public static long extract(
            IGrid grid, AEKey key, long amount, boolean simulate, IActionSource source) {
        if (key == null || amount <= 0) return 0;
        Long isolated = dev.recursivecraft.runtime.OrderSandbox.extract(grid, key, amount, simulate);
        if (isolated != null) return isolated;
        return StorageHelper.poweredExtraction(grid.getEnergyService(), storage(grid), key, amount,
                source, simulate ? Actionable.SIMULATE : Actionable.MODULATE);
    }

    public static long insert(IGrid grid, AEItemKey key, long amount, boolean simulate, ServerPlayer player) {
        return insert(grid, (AEKey) key, amount, simulate, player);
    }

    public static long insert(IGrid grid, AEKey key, long amount, boolean simulate, ServerPlayer player) {
        if (key == null || amount <= 0) return 0;
        Long isolated = dev.recursivecraft.runtime.OrderSandbox.insert(grid, key, amount, simulate);
        if (isolated != null) return isolated;
        return insertInto(key, amount, simulate, count -> StorageHelper.poweredInsert(
                grid.getEnergyService(), storage(grid), key, count,
                IActionSource.ofPlayer(player), simulate ? Actionable.SIMULATE : Actionable.MODULATE));
    }

    /** 同上，但没有玩家（自动化机器自己回传：{@code IActionSource.empty()}）。 */
    public static long insert(IGrid grid, AEKey key, long amount, boolean simulate,
                              IActionSource source) {
        if (key == null || amount <= 0) return 0;
        Long isolated = dev.recursivecraft.runtime.OrderSandbox.insert(grid, key, amount, simulate);
        if (isolated != null) return isolated;
        return insertInto(key, amount, simulate, count -> StorageHelper.poweredInsert(
                grid.getEnergyService(), storage(grid), key, count,
                source, simulate ? Actionable.SIMULATE : Actionable.MODULATE));
    }

    /**
     * Direct storage transaction for machines whose game mechanic does not
     * consume power. Network security is still validated before this method is
     * called, but no AE energy is charged for the transfer itself.
     */
    public static long extractUnpowered(
            IGrid grid, AEItemKey key, long amount, boolean simulate, ServerPlayer player) {
        return extractUnpowered(grid, (AEKey) key, amount, simulate, IActionSource.ofPlayer(player));
    }

    public static long extractUnpowered(
            IGrid grid, AEKey key, long amount, boolean simulate, IActionSource source) {
        if (key == null || amount <= 0) return 0;
        Long isolated = dev.recursivecraft.runtime.OrderSandbox.extract(grid, key, amount, simulate);
        if (isolated != null) return isolated;
        return storage(grid).extract(key, amount,
                simulate ? Actionable.SIMULATE : Actionable.MODULATE,
                source);
    }

    public static long insertUnpowered(
            IGrid grid, AEItemKey key, long amount, boolean simulate, ServerPlayer player) {
        return insertUnpowered(grid, (AEKey) key, amount, simulate, IActionSource.ofPlayer(player));
    }

    /** Direct automated insertion for machines that account for their own power cost. */
    public static long insertUnpowered(
            IGrid grid, AEItemKey key, long amount, boolean simulate, IActionSource source) {
        return insertUnpowered(grid, (AEKey) key, amount, simulate, source);
    }

    /** Direct automated insertion for item, fluid, or chemical keys. */
    public static long insertUnpowered(
            IGrid grid, AEKey key, long amount, boolean simulate, IActionSource source) {
        if (key == null || amount <= 0) return 0;
        Long isolated = dev.recursivecraft.runtime.OrderSandbox.insert(grid, key, amount, simulate);
        if (isolated != null) return isolated;
        return insertInto(key, amount, simulate, count -> storage(grid).insert(key, count,
                simulate ? Actionable.SIMULATE : Actionable.MODULATE, source));
    }

    private static long insertInto(AEKey key, long amount, boolean simulate,
            java.util.function.LongUnaryOperator insert) {
        // Both GUI enchanters produce nonstackable books. Some external stores convert
        // a bulk request into one physical stack but report the entire request accepted.
        // Keep the key/components unchanged and bound each real transfer to one book.
        boolean books = key instanceof AEItemKey item && item.getItem() == Items.ENCHANTED_BOOK;
        return AeInsertionBatch.insert(amount, books, simulate, insert);
    }

    public static long insert(IGrid grid, ItemStack stack, long amount, boolean simulate, ServerPlayer player) {
        AEItemKey key = AEItemKey.of(stack);
        return key == null ? 0 : insert(grid, key, amount, simulate, player);
    }

    /** Automated insertion for persistent machines whose owner may be offline. */
    public static long insert(
            IGrid grid, ItemStack stack, long amount, boolean simulate, IActionSource source) {
        AEItemKey key = AEItemKey.of(stack);
        if (key == null || amount <= 0) return 0;
        return insert(grid, key, amount, simulate, source);
    }

    private static MEStorage storage(IGrid grid) {
        var delegate = grid.getStorageService().getInventory();
        return new MEStorage() {
            @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
                long before = mode == Actionable.MODULATE ? AeInventorySnapshotCache.trackedAmount(grid,key) : -1;
                long accepted = delegate.insert(key,amount,mode,source);
                if(mode == Actionable.MODULATE) AeInventorySnapshotCache.transferred(grid,key,before,accepted);
                return accepted;
            }
            @Override public long extract(AEKey key, long amount, Actionable mode, IActionSource source) {
                long before = mode == Actionable.MODULATE ? AeInventorySnapshotCache.trackedAmount(grid,key) : -1;
                long taken = delegate.extract(key,amount,mode,source);
                if(mode == Actionable.MODULATE) AeInventorySnapshotCache.transferred(grid,key,before,-taken);
                return taken;
            }
            @Override public void getAvailableStacks(appeng.api.stacks.KeyCounter out) { delegate.getAvailableStacks(out); }
            @Override public net.minecraft.network.chat.Component getDescription() { return delegate.getDescription(); }
        };
    }

    private static long saturatedAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    public record AvailableItem(AEItemKey key, long amount) {
    }

    public record AvailableFood(AEItemKey key, long amount, FoodProperties food) {
    }

    public record StoredStack(ItemStack key, long amount) {
        public StoredStack {
            key = key.copyWithCount(1);
        }
    }
}
