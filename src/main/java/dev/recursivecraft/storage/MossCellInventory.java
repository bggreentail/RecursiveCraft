package dev.recursivecraft.storage;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.StorageCells;
import appeng.api.storage.cells.CellState;
import appeng.api.storage.cells.ISaveProvider;
import appeng.api.storage.cells.StorageCell;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** One physical cell; public insertion only touches normal storage. */
public final class MossCellInventory implements StorageCell {
    public static final String DATA = "recursivecraft_cell";
    private final ItemStack stack;
    private final ISaveProvider save;
    private final HolderLookup.Provider registries;
    private final long capacity;
    final CellAmounts<AEKey> normal;
    final CellAmounts<AEKey> buffer;
    private final List<CompoundTag> unknownNormal = new ArrayList<>(), unknownBuffer = new ArrayList<>();
    public MossCellInventory(ItemStack stack, ISaveProvider save, HolderLookup.Provider registries) {
        this.stack = stack; this.save = save; this.registries = registries;
        this.capacity = ((MossStorageCellItem) stack.getItem()).bytes();
        normal = new CellAmounts<>(capacity, AEKey::getAmountPerByte);
        buffer = new CellAmounts<>(capacity, AEKey::getAmountPerByte);
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(DATA);
        load(tag.getList("normal", Tag.TAG_COMPOUND), normal, unknownNormal);
        load(tag.getList("buffer", Tag.TAG_COMPOUND), buffer, unknownBuffer);
    }
    private void load(ListTag list, CellAmounts<AEKey> into, List<CompoundTag> unknown) {
        for (int i = 0; i < list.size(); i++) {
            var entry = list.getCompound(i);
            if (entry.getLong("amount") <= 0) continue;
            AEKey key = null;
            try {
                var encoded = entry.getCompound("key");
                var typeId = net.minecraft.resources.ResourceLocation.tryParse(encoded.getString("#t"));
                if (typeId != null && appeng.api.stacks.AEKeyTypesInternal.getRegistry().containsKey(typeId)) {
                    key = AEKey.fromTagGeneric(registries, encoded);
                    // AE's codec can succeed with its missing-content sentinel. Keep the original encoding instead.
                    if (key instanceof AEItemKey item && item.getItem() == appeng.core.definitions.AEItems.MISSING_CONTENT.asItem()) key = null;
                }
            }
            catch (RuntimeException unavailable) { /* Preserve unavailable addon keys verbatim. */ }
            if (key == null) unknown.add(entry.copy()); else into.restore(key, entry.getLong("amount"));
        }
    }
    public long capacity() { return capacity; }
    public long normalBytes() { return normal.usedBytes(); }
    public long bufferBytes() { return buffer.usedBytes(); }
    public int unknownTypes() { return unknownNormal.size() + unknownBuffer.size(); }
    public int normalTypes() { return normal.snapshot().size(); }
    public int bufferTypes() { return buffer.snapshot().size(); }
    public boolean empty() { return normalTypes() == 0 && bufferTypes() == 0 && unknownTypes() == 0; }
    public static boolean containsStoredResources(ItemStack stack) {
        if (!(stack.getItem() instanceof MossStorageCellItem)) return false;
        var data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(DATA);
        return !data.getList("normal", Tag.TAG_COMPOUND).isEmpty() || !data.getList("buffer", Tag.TAG_COMPOUND).isEmpty();
    }
    @Override public CellState getStatus() {
        if (empty()) return CellState.EMPTY;
        if (!unknownNormal.isEmpty() || normalBytes() >= capacity) return CellState.FULL;
        return CellState.NOT_EMPTY;
    }
    @Override public double getIdleDrain() { return 0.5 + Math.log(capacity / 1024.0) / Math.log(4) * 0.5; }
    @Override public boolean canFitInsideCell() { return false; }
    @Override public Component getDescription() { return stack.getHoverName(); }
    @Override public boolean isPreferredStorageFor(AEKey key, IActionSource source) { return normal.amount(key) > 0; }
    private boolean accepts(AEKey key) {
        // Cells containing inventories must never be nested, irrespective of their key type.
        return !(key instanceof AEItemKey item) || !StorageCells.isCellHandled(item.getReadOnlyStack());
    }
    @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) {
        if (!unknownNormal.isEmpty() || !accepts(key)) return 0;
        long accepted = normal.insert(key, amount, mode.isSimulate());
        if (accepted > 0 && !mode.isSimulate()) changed();
        return accepted;
    }
    /** Called only by proven crafting settlement/CPU hooks, never public ME insertion. */
    public long insertCraftResult(AEKey key, long amount, Actionable mode) {
        if (!unknownBuffer.isEmpty() || !accepts(key)) return 0;
        long accepted = buffer.insert(key, amount, mode.isSimulate());
        if (accepted > 0 && !mode.isSimulate()) changed();
        return accepted;
    }
    @Override public long extract(AEKey key, long amount, Actionable mode, IActionSource source) {
        long fromBuffer = buffer.extract(key, amount, mode.isSimulate());
        long fromNormal = normal.extract(key, amount - fromBuffer, mode.isSimulate());
        if (fromBuffer + fromNormal > 0 && !mode.isSimulate()) changed();
        return fromBuffer + fromNormal;
    }
    public long removeBuffer(AEKey key, long amount) {
        long taken = buffer.extract(key, amount, false);
        if (taken > 0) changed();
        return taken;
    }
    public java.util.Map<AEKey, Long> bufferContents() { return buffer.snapshot(); }
    @Override public void getAvailableStacks(KeyCounter out) {
        normal.snapshot().forEach(out::add); buffer.snapshot().forEach(out::add);
    }
    private void changed() {
        persist();
        if (save != null) save.saveChanges();
    }
    @Override public void persist() {
        var cell = new CompoundTag();
        cell.putInt("version", 1);
        cell.put("normal", encode(normal, unknownNormal));
        cell.put("buffer", encode(buffer, unknownBuffer));
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.put(DATA, cell); stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }
    private ListTag encode(CellAmounts<AEKey> values, List<CompoundTag> unknown) {
        var list = new ListTag();
        values.snapshot().forEach((key, amount) -> {
            var entry = new CompoundTag(); entry.put("key", key.toTagGeneric(registries)); entry.putLong("amount", amount); list.add(entry);
        });
        unknown.forEach(entry -> list.add(entry.copy()));
        return list;
    }
}
