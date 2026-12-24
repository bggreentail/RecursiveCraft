package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import com.klikli_dev.occultism.common.blockentity.GoldenSacrificialBowlBlockEntity;
import com.klikli_dev.occultism.common.ritual.Ritual;
import com.klikli_dev.occultism.common.ritual.SummonRitual;
import com.klikli_dev.occultism.common.ritual.SummonWildRitual;
import com.klikli_dev.occultism.crafting.recipe.RitualRecipe;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

/** Server-thread only. Native ritual callbacks supply actual entities and fully bound books. */
public final class OccultismRitualOutcomes extends SavedData {
    private final Map<GlobalPos, RitualReceipt> entries = new HashMap<>();
    private static final ThreadLocal<Context> ACTIVE = new ThreadLocal<>();
    private record Context(OccultismRitualOutcomes store, RitualReceipt receipt, ServerLevel level) {}

    static OccultismRitualOutcomes get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new Factory<>(OccultismRitualOutcomes::new, OccultismRitualOutcomes::load),
                "recursivecraft_ritual_outcomes");
    }
    static OccultismRitualOutcomes load(CompoundTag tag, HolderLookup.Provider registries) {
        var store = new OccultismRitualOutcomes();
        var list = tag.getList("receipts", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            var row = list.getCompound(i);
            var dimension = ResourceLocation.tryParse(row.getString("dimension"));
            if (dimension == null || !row.hasUUID("owner")) continue;
            store.entries.put(GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension),
                    BlockPos.of(row.getLong("pos"))), new RitualReceipt(row.copy()));
        }
        return store;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var list = new ListTag();
        entries.forEach((pos, receipt) -> {
            var row = receipt.data.copy();
            row.putString("dimension", pos.dimension().location().toString());
            row.putLong("pos", pos.pos().asLong());
            list.add(row);
        });
        tag.put("receipts", list);
        return tag;
    }
    public static boolean entityRecipe(RecipeHolder<?> holder, HolderLookup.Provider registries) {
        return holder != null && holder.value() instanceof RitualRecipe recipe
                && recipe.getRitual() instanceof SummonRitual
                && recipe.getResultItem(registries).getItem() instanceof SpawnEggItem;
    }
    boolean pending(GlobalPos pos) { return entries.containsKey(pos); }
    void begin(ServerPlayer player, GlobalPos pos, RecipeHolder<RitualRecipe> holder, long amount) {
        var recipe = holder.value();
        entries.put(pos, RitualReceipt.start(player.getUUID(), holder.id().toString(),
                entityRecipe(holder, player.registryAccess()),
                recipe.getRitual() instanceof SummonWildRitual ? recipe.getSummonNumber() : 1, amount));
        setDirty();
    }
    void remove(GlobalPos pos) { entries.remove(pos); setDirty(); }
    void reserveBowls(GlobalPos pos, java.util.List<BlockPos> bowls) {
        var receipt = entries.get(pos);
        if (receipt == null) return;
        receipt.data.putLongArray("bowls", bowls.stream().mapToLong(BlockPos::asLong).toArray());
        setDirty();
    }
    java.util.Set<BlockPos> assignedBowls(GlobalPos pos) {
        var receipt = entries.get(pos);
        if (receipt == null || !receipt.data.contains("bowls")) return null;
        return java.util.Arrays.stream(receipt.data.getLongArray("bowls")).mapToObj(BlockPos::of)
                .collect(java.util.stream.Collectors.toSet());
    }
    boolean reservedByOther(GlobalPos center, BlockPos bowl) {
        return entries.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(center)
                && entry.getKey().dimension().equals(center.dimension())
                && java.util.Arrays.stream(entry.getValue().data.getLongArray("bowls"))
                        .anyMatch(position -> position == bowl.asLong()));
    }

    /** Wrap exactly the native finish invocation, with cleanup even if a mod throws. */
    public static void finish(Ritual ritual, Level level, BlockPos pos,
            GoldenSacrificialBowlBlockEntity bowl, ServerPlayer player, ItemStack activation) {
        Context previous = ACTIVE.get();
        Context context = null;
        if (level instanceof ServerLevel serverLevel) {
            var store = get(serverLevel.getServer());
            var receipt = store.entries.get(GlobalPos.of(level.dimension(), pos));
            var holder = bowl.getCurrentRitualRecipe();
            if (receipt != null && !receipt.finished() && holder != null
                    && receipt.data.getString("recipe").equals(holder.id().toString())) {
                context = new Context(store, receipt, serverLevel);
            }
        }
        if (context == null) ACTIVE.remove(); else ACTIVE.set(context);
        try {
            ritual.finish(level, pos, bowl, player, activation);
            if (context != null) context.receipt.finish();
        } finally {
            if (context != null) context.store.setDirty();
            if (previous == null) ACTIVE.remove(); else ACTIVE.set(previous);
        }
    }
    public static void spawned(Entity entity, Level level) {
        var context = ACTIVE.get();
        // Successful native insertion, not a scan that could count pre-existing mobs.
        if (context != null && context.level == level
                && context.level.getEntity(entity.getUUID()) == entity) {
            context.receipt.spawned(entity.getUUID());
            context.store.setDirty();
        }
    }
    public static boolean capture(ItemStack stack) {
        var context = ACTIVE.get();
        if (context == null || stack.isEmpty()) return false;
        var list = context.receipt.items();
        list.add(stack.copy().save(context.level.registryAccess()));
        context.receipt.data.put("items", list);
        context.store.setDirty();
        return true;
    }

    MachineExecutor.CollectResult collect(ServerPlayer player, IGrid grid, CraftOrder.MachineWait wait) {
        var pos = GlobalPos.of(wait.dimension(), wait.position());
        var receipt = entries.get(pos);
        if (receipt == null) return null; // Legacy item-output orders still use physical collection.
        if (!receipt.ownedBy(player.getUUID())) return MachineExecutor.CollectResult.failed("order.recursivecraft.machine_processing");
        if (!receipt.finished()) return MachineExecutor.CollectResult.failed("order.recursivecraft.ritual_interrupted");
        var items = receipt.items();
        long primary = receipt.data.getLong("returnedPrimary");
        for (int i = 0; i < items.size();) {
            ItemStack stack = ItemStack.parseOptional(player.registryAccess(), items.getCompound(i));
            if (stack.isEmpty()) return MachineExecutor.CollectResult.failed("order.recursivecraft.recipe_unavailable");
            int inserted = (int) AeStorageAccess.insert(grid, stack, stack.getCount(), false, player);
            if (wait.output().equals(CraftResource.item(stack))) primary += inserted;
            stack.shrink(inserted);
            if (stack.isEmpty()) items.remove(i);
            else { items.set(i, stack.save(player.registryAccess())); i++; }
        }
        receipt.data.putLong("returnedPrimary", primary);
        receipt.data.put("items", items);
        setDirty();
        if (!items.isEmpty()) return MachineExecutor.CollectResult.failed("order.recursivecraft.network_full");
        if (receipt.entity() ? !receipt.spawnedEnough() : primary < wait.expectedAmount()) {
            return MachineExecutor.CollectResult.failed(receipt.entity()
                    ? "order.recursivecraft.ritual_no_entity" : "order.recursivecraft.ritual_no_output");
        }
        remove(pos);
        return MachineExecutor.CollectResult.collected(wait.expectedAmount(), true);
    }
    MachineExecutor.ReclaimResult reclaim(ServerPlayer player, IGrid grid, GlobalPos pos) {
        var receipt = entries.get(pos);
        if (receipt == null) return new MachineExecutor.ReclaimResult(true, "", 0);
        if (!receipt.ownedBy(player.getUUID())) return new MachineExecutor.ReclaimResult(false, "order.recursivecraft.machine_processing", 0);
        var items = receipt.items();
        long returned = 0;
        for (int i = 0; i < items.size();) {
            var stack = ItemStack.parseOptional(player.registryAccess(), items.getCompound(i));
            if (stack.isEmpty()) return new MachineExecutor.ReclaimResult(false, "order.recursivecraft.recipe_unavailable", returned);
            int inserted = (int) AeStorageAccess.insert(grid, stack, stack.getCount(), false, player);
            returned += inserted;
            stack.shrink(inserted);
            if (stack.isEmpty()) items.remove(i);
            else { items.set(i, stack.save(player.registryAccess())); i++; }
        }
        receipt.data.put("items", items);
        setDirty();
        if (!items.isEmpty()) return new MachineExecutor.ReclaimResult(false, "order.recursivecraft.network_full", returned);
        remove(pos);
        return new MachineExecutor.ReclaimResult(true, "", returned);
    }
}
