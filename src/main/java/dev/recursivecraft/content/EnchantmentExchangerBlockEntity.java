package dev.recursivecraft.content;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.integration.ae2.ExperienceFluidCompat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class EnchantmentExchangerBlockEntity extends BlockEntity implements MenuProvider {
    public static final int XP_PER_POINT = 8;
    public static final int TECHNICAL_MAX_LEVEL = 255;
    private static final int MAX_CANDIDATES = 256;
    private final SimpleContainer equipment = new SimpleContainer(1) {
        @Override public void setChanged() {
            EnchantmentExchangerBlockEntity.this.sync();
        }
    };
    private final Map<ResourceLocation, Long> points = new LinkedHashMap<>();
    private UUID owner;
    private GlobalPos networkAnchor;

    public EnchantmentExchangerBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.ENCHANTMENT_EXCHANGER_ENTITY.get(), pos, state);
    }

    SimpleContainer equipment() { return equipment; }
    public ItemStack equipmentStack() { return equipment.getItem(0); }
    public long points(ResourceLocation enchantment) { return points.getOrDefault(enchantment, 0L); }
    public void setOwner(UUID value) { owner = value; setChanged(); }

    public boolean bind(ServerPlayer player, GlobalPos anchor) {
        if (!canConfigure(player)) return false;
        owner = player.getUUID();
        networkAnchor = anchor;
        sync();
        return true;
    }

    public boolean unbind(ServerPlayer player) {
        if (!canConfigure(player)) return false;
        networkAnchor = null;
        sync();
        return true;
    }

    public boolean networkOnline(ServerPlayer player) {
        return resolve(player).isPresent();
    }

    public long aeExperience(ServerPlayer player) {
        Optional<IGrid> grid = resolve(player);
        return grid.map(ExperienceFluidCompat::storedPoints).orElse(0L);
    }

    public long playerExperience(ServerPlayer player) {
        return Math.max(0, player.totalExperience);
    }

    public List<Candidate> candidates(ServerPlayer player) {
        Optional<IGrid> resolved = resolve(player);
        if (resolved.isEmpty()) return List.of();
        List<Candidate> result = new ArrayList<>();
        for (var entry : AeStorageAccess.snapshotItemKeys(resolved.get()).entrySet()) {
            ItemStack stack = entry.getKey().toStack();
            ItemEnchantments enchantments = EnchantmentHelper.getEnchantmentsForCrafting(stack);
            if (enchantments.isEmpty()) continue;
            long gained = 0;
            for (var enchantment : enchantments.entrySet()) {
                gained = EnchantmentPointModel.saturatedAdd(
                        gained, EnchantmentPointModel.pointsForLevel(enchantment.getIntValue()));
            }
            long xp = xpForPoints(gained);
            StringBuilder search = new StringBuilder();
            for (var enchantment : enchantments.entrySet()) {
                Holder<Enchantment> holder = enchantment.getKey();
                holder.unwrapKey().ifPresent(key -> search.append(key.location()).append(' '));
                search.append(Enchantment.getFullname(holder, enchantment.getIntValue()).getString())
                        .append(' ');
            }
            result.add(new Candidate(stack.copyWithCount(1), entry.getValue(), gained, xp,
                    !stack.is(Items.ENCHANTED_BOOK), search.toString()));
            if (result.size() >= MAX_CANDIDATES) break;
        }
        result.sort(Comparator.comparing(value -> value.stack().getHoverName().getString()));
        return List.copyOf(result);
    }

    public List<EnchantEntry> enchantments(ServerPlayer player) {
        HolderLookup.RegistryLookup<Enchantment> registry =
                player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        ItemStack stack = equipment.getItem(0);
        ItemEnchantments existing = EnchantmentHelper.getEnchantmentsForCrafting(stack);
        List<EnchantEntry> result = new ArrayList<>();
        for (Holder.Reference<Enchantment> holder : registry.listElements().toList()) {
            ResourceLocation id = holder.key().location();
            int current = existing.getLevel(holder);
            boolean supported = !stack.isEmpty()
                    && (holder.value().isSupportedItem(stack) || current > 0);
            // Once equipment is present every registered enchantment remains visible:
            // unsupported and incompatible entries can intentionally be force-applied.
            if (stack.isEmpty() && points(id) <= 0) continue;
            boolean compatible = supported && compatibleWith(existing, holder);
            int displayLevel = Math.max(1, Math.min(holder.value().getMaxLevel(), Math.max(1, current)));
            String name = Enchantment.getFullname(holder, displayLevel).getString();
            result.add(new EnchantEntry(id, name, points(id), current,
                    TECHNICAL_MAX_LEVEL, supported, compatible));
        }
        result.sort(Comparator
                .comparing((EnchantEntry value) -> !(value.supported() && value.compatible()))
                .thenComparing(value -> value.currentLevel() <= 0)
                .thenComparing(value -> value.storedPoints() <= 0)
                .thenComparing(EnchantEntry::name));
        return List.copyOf(result);
    }

    public boolean storeFromAe(ServerPlayer player, ItemStack sample) {
        return stripFromAe(player, sample, 1) > 0;
    }

    public int stripAllFromAe(ServerPlayer player) {
        if (!canConfigure(player)) return 0;
        Optional<IGrid> resolved = resolve(player);
        if (resolved.isEmpty()) return 0;
        List<ItemStack> sources = AeStorageAccess.snapshotItemKeys(resolved.get()).entrySet().stream()
                .filter(entry -> !EnchantmentHelper.getEnchantmentsForCrafting(
                        entry.getKey().getReadOnlyStack()).isEmpty())
                .limit(4096)
                .map(entry -> entry.getKey().toStack())
                .toList();
        int types = 0;
        for (ItemStack source : sources) {
            if (stripFromAe(player, source, Long.MAX_VALUE) > 0) types++;
        }
        return types;
    }

    private long stripFromAe(ServerPlayer player, ItemStack sample, long requestedCount) {
        if (!canConfigure(player) || sample.isEmpty()) return 0;
        Optional<IGrid> resolved = resolve(player);
        if (resolved.isEmpty()) return 0;
        IGrid grid = resolved.get();
        AEItemKey sourceKey = AEItemKey.of(sample.copyWithCount(1));
        if (sourceKey == null) return 0;
        long availableSource = AeStorageAccess.extractUnpowered(
                grid, sourceKey, requestedCount, true, player);
        if (availableSource <= 0) return 0;

        ItemEnchantments enchantments = EnchantmentHelper.getEnchantmentsForCrafting(sample);
        if (enchantments.isEmpty()) return 0;
        long totalPoints = 0;
        for (var entry : enchantments.entrySet()) {
            totalPoints = EnchantmentPointModel.saturatedAdd(
                    totalPoints, EnchantmentPointModel.pointsForLevel(entry.getIntValue()));
        }
        long xpPerItem = xpForPoints(totalPoints);
        boolean equipmentSource = !sample.is(Items.ENCHANTED_BOOK);
        ItemStack clean = ItemStack.EMPTY;
        AEItemKey cleanKey = null;
        if (equipmentSource) {
            clean = sample.copyWithCount(1);
            EnchantmentHelper.updateEnchantments(clean, mutable -> mutable.removeIf(ignored -> true));
            clean.remove(net.minecraft.core.component.DataComponents.STORED_ENCHANTMENTS);
            cleanKey = AEItemKey.of(clean);
            if (cleanKey == null) return 0;
        }
        long availableXp = EnchantmentPointModel.saturatedAdd(
                ExperienceFluidCompat.storedPoints(grid), Math.max(0L, player.totalExperience));
        long count = Math.min(availableSource, requestedCount);
        if (xpPerItem > 0) count = Math.min(count, availableXp / xpPerItem);
        if (count <= 0) return 0;
        if (equipmentSource) {
            long outputCapacity = AeStorageAccess.insertUnpowered(
                    grid, cleanKey, count, true, player);
            count = Math.min(count, outputCapacity);
        }
        if (count <= 0) return 0;
        long totalXp = EnchantmentPointModel.saturatedMultiply(xpPerItem, count);
        if (!ExperienceFluidCompat.canConsume(grid, totalXp, player)) return 0;
        long extracted = AeStorageAccess.extractUnpowered(
                grid, sourceKey, count, false, player);
        if (extracted <= 0) return 0;
        count = extracted;
        totalXp = EnchantmentPointModel.saturatedMultiply(xpPerItem, count);
        if (!ExperienceFluidCompat.consume(grid, totalXp, player)) return 0;
        for (var entry : enchantments.entrySet()) {
            ResourceLocation id = entry.getKey().unwrapKey().orElseThrow().location();
            long gained = EnchantmentPointModel.saturatedMultiply(
                    EnchantmentPointModel.pointsForLevel(entry.getIntValue()), count);
            points.merge(id, gained,
                    EnchantmentPointModel::saturatedAdd);
        }
        if (equipmentSource && cleanKey != null) {
            AeStorageAccess.insertUnpowered(grid, cleanKey, count, false, player);
            refundExperience(grid, Math.max(1, totalXp / 4), player);
        }
        sync();
        return count;
    }

    public boolean applyLevel(ServerPlayer player, ResourceLocation enchantmentId, int requestedLevel) {
        return applyLevels(player, List.of(new LevelChange(enchantmentId, requestedLevel)));
    }

    /**
     * Atomically validates and applies a set of enchantment edits. Vanilla item
     * support and mutual-compatibility rules are deliberately not enforced: the
     * exchanger is an end-game machine and may force otherwise illegal mixes.
     */
    public boolean applyLevels(ServerPlayer player, List<LevelChange> requestedChanges) {
        if (!canConfigure(player) || equipment.getItem(0).isEmpty()) return false;
        if (requestedChanges.isEmpty() || requestedChanges.size() > 1024) return false;
        Optional<IGrid> resolved = resolve(player);
        if (resolved.isEmpty()) return false;
        IGrid grid = resolved.get();
        HolderLookup.RegistryLookup<Enchantment> registry =
                player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        ItemStack stack = equipment.getItem(0);
        ItemEnchantments existing = EnchantmentHelper.getEnchantmentsForCrafting(stack);
        Map<ResourceLocation, Integer> unique = new LinkedHashMap<>();
        for (LevelChange change : requestedChanges) {
            if (change == null || change.enchantmentId() == null) return false;
            unique.put(change.enchantmentId(), Math.max(0, Math.min(
                    TECHNICAL_MAX_LEVEL, change.targetLevel())));
        }
        List<ResolvedLevelChange> changes = new ArrayList<>();
        long totalCost = 0;
        long totalRefund = 0;
        for (var requested : unique.entrySet()) {
            Holder.Reference<Enchantment> holder = registry.get(ResourceKey.create(
                    Registries.ENCHANTMENT, requested.getKey())).orElse(null);
            if (holder == null) return false;
            int current = existing.getLevel(holder);
            int target = requested.getValue();
            if (target == current) continue;
            long currentValue = EnchantmentPointModel.pointsForLevel(current);
            long targetValue = EnchantmentPointModel.pointsForLevel(target);
            long pointDelta;
            if (target > current) {
                pointDelta = Math.max(0, targetValue - currentValue);
                if (points(requested.getKey()) < pointDelta) return false;
                totalCost = EnchantmentPointModel.saturatedAdd(totalCost, xpForPoints(pointDelta));
            } else {
                pointDelta = Math.max(0, currentValue - targetValue);
                if (pointDelta > 0) {
                    totalRefund = EnchantmentPointModel.saturatedAdd(
                            totalRefund, Math.max(1, xpForPoints(pointDelta) / 4));
                }
            }
            changes.add(new ResolvedLevelChange(
                    requested.getKey(), holder, current, target, pointDelta));
        }
        if (changes.isEmpty()) return true;
        long netCost = totalCost > totalRefund ? totalCost - totalRefund : 0;
        if (!ExperienceFluidCompat.canConsume(grid, netCost, player)
                || !ExperienceFluidCompat.consume(grid, netCost, player)) return false;

        for (ResolvedLevelChange change : changes) {
            if (change.targetLevel() > change.currentLevel()) {
                long left = points(change.enchantmentId()) - change.pointDelta();
                if (left == 0) points.remove(change.enchantmentId());
                else points.put(change.enchantmentId(), left);
            } else {
                points.merge(change.enchantmentId(), change.pointDelta(),
                        EnchantmentPointModel::saturatedAdd);
            }
        }
        EnchantmentHelper.updateEnchantments(stack, mutable -> {
            for (ResolvedLevelChange change : changes) {
                mutable.set(change.holder(), change.targetLevel());
            }
        });
        equipment.setItem(0, stack);
        if (totalRefund > totalCost) refundExperience(grid, totalRefund - totalCost, player);
        sync();
        return true;
    }

    private static boolean compatibleWith(
            ItemEnchantments existing, Holder<Enchantment> requested) {
        for (Holder<Enchantment> current : existing.keySet()) {
            if (current.equals(requested)) continue;
            if (!Enchantment.areCompatible(current, requested)) return false;
        }
        return true;
    }

    private static long xpForPoints(long points) {
        return EnchantmentPointModel.saturatedMultiply(points, XP_PER_POINT);
    }

    private static void refundExperience(IGrid grid, long amount, ServerPlayer player) {
        long inserted = ExperienceFluidCompat.insertPoints(
                grid, amount, false, appeng.api.networking.security.IActionSource.ofPlayer(player));
        if (inserted < amount) player.giveExperiencePoints(
                (int) Math.min(Integer.MAX_VALUE, amount - inserted));
    }

    private Optional<IGrid> resolve(ServerPlayer player) {
        // This machine is a single block.  Do not require the old 3x3x3
        // controller/part volume: worlds upgraded from the multiblock can
        // continue using the core as soon as its own block entity is loaded.
        if (level == null
                || !(level.getBlockState(worldPosition).getBlock() instanceof EnchantmentExchangerBlock)
                || level.getBlockEntity(worldPosition) != this) return Optional.empty();
        if (networkAnchor == null) return Optional.empty();
        Optional<AeNetworkLink.ResolvedNetwork> resolved =
                AeNetworkLink.resolve(player.getServer(), networkAnchor);
        if (resolved.isEmpty() || !AeNetworkLink.canAccess(player, resolved.get().grid())) {
            return Optional.empty();
        }
        return Optional.of(resolved.get().grid());
    }

    private boolean canConfigure(Player player) {
        return owner == null || owner.equals(player.getUUID())
                || player instanceof ServerPlayer serverPlayer && serverPlayer.hasPermissions(2);
    }

    public void dropContents(ServerLevel level) {
        ItemStack stack = equipment.removeItemNoUpdate(0);
        if (!stack.isEmpty()) Block.popResource(level, worldPosition, stack);
        setChanged();
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override public Component getDisplayName() {
        return Component.translatable("block.recursivecraft.enchantment_exchanger");
    }

    @Nullable @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new EnchantmentExchangerMenu(id, inventory, this);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.hasUUID("owner")) owner = tag.getUUID("owner");
        if (tag.contains("network_dimension", Tag.TAG_STRING)
                && tag.contains("network_position", Tag.TAG_LONG)) {
            ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("network_dimension"));
            if (dimension != null) networkAnchor = GlobalPos.of(
                    ResourceKey.create(Registries.DIMENSION, dimension),
                    BlockPos.of(tag.getLong("network_position")));
        } else networkAnchor = null;
        equipment.clearContent();
        if (tag.contains("equipment", Tag.TAG_COMPOUND)) {
            ItemStack.parse(registries, tag.getCompound("equipment"))
                    .ifPresent(stack -> equipment.setItem(0, stack));
        }
        points.clear();
        ListTag list = tag.getList("enchantment_points", Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++) {
            CompoundTag entry = list.getCompound(index);
            ResourceLocation id = ResourceLocation.tryParse(entry.getString("id"));
            long value = Math.max(0, entry.getLong("points"));
            if (id != null && value > 0) points.put(id, value);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (owner != null) tag.putUUID("owner", owner);
        if (networkAnchor != null) {
            tag.putString("network_dimension", networkAnchor.dimension().location().toString());
            tag.putLong("network_position", networkAnchor.pos().asLong());
        }
        if (!equipment.getItem(0).isEmpty()) {
            tag.put("equipment", equipment.getItem(0).save(registries));
        }
        ListTag list = new ListTag();
        for (var value : points.entrySet()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("id", value.getKey().toString());
            entry.putLong("points", value.getValue());
            list.add(entry);
        }
        tag.put("enchantment_points", list);
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }
    @Nullable @Override public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public record Candidate(ItemStack stack, long amount, long points, long xpCost,
                            boolean stripsEquipment, String searchText) {
        public Candidate { stack = stack.copyWithCount(1); }
    }
    public record EnchantEntry(ResourceLocation id, String name, long storedPoints,
                               int currentLevel, int maxLevel, boolean supported, boolean compatible) { }
    public record LevelChange(ResourceLocation enchantmentId, int targetLevel) { }
    private record ResolvedLevelChange(
            ResourceLocation enchantmentId, Holder.Reference<Enchantment> holder,
            int currentLevel, int targetLevel, long pointDelta) { }
}
