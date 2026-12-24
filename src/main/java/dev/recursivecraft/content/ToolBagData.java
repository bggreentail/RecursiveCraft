package dev.recursivecraft.content;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/** Persistent variable-length contents and preferences for a tool bag stack. */
public final class ToolBagData {
    public static final int FIXED_SLOTS = 5;
    public static final int MAX_FAVORITES = 10;
    private static final String ROOT = "recursivecraft_tool_bag";
    private static final String ID = "id";
    private static final String ITEMS = "items";
    private static final String SLOT = "slot";
    private static final String STACK = "stack";
    private static final String FAVORITES = "favorites";
    private static final String SELECTED = "selected";
    private static final String AUTO = "auto_switch";
    private static final String PRIORITY = "enchantment_priority";

    private UUID id;
    private final ArrayList<ItemStack> fixed;
    private final ArrayList<ItemStack> extras;
    private final LinkedHashSet<Integer> favorites;
    private int selected;
    private boolean autoSwitch;
    private int priority;

    private ToolBagData(
            UUID id,
            ArrayList<ItemStack> fixed,
            ArrayList<ItemStack> extras,
            LinkedHashSet<Integer> favorites,
            int selected,
            boolean autoSwitch,
            int priority) {
        this.id = id;
        this.fixed = fixed;
        this.extras = extras;
        this.favorites = favorites;
        this.selected = selected;
        this.autoSwitch = autoSwitch;
        this.priority = Math.max(0, Math.min(2, priority));
        normalize();
    }

    public static ToolBagData load(ItemStack bag, HolderLookup.Provider registries) {
        CompoundTag custom = bag.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag root = custom.getCompound(ROOT);
        UUID id = root.hasUUID(ID) ? root.getUUID(ID) : UUID.randomUUID();
        ArrayList<ItemStack> fixed = new ArrayList<>(FIXED_SLOTS);
        for (int index = 0; index < FIXED_SLOTS; index++) fixed.add(ItemStack.EMPTY);
        ArrayList<ItemStack> extras = new ArrayList<>();
        ListTag values = root.getList(ITEMS, Tag.TAG_COMPOUND);
        for (int index = 0; index < values.size(); index++) {
            CompoundTag value = values.getCompound(index);
            int slot = value.getInt(SLOT);
            ItemStack stored = ItemStack.parseOptional(registries, value.getCompound(STACK));
            if (stored.isEmpty() || stored.is(ModContent.TOOL_BAG.get())) continue;
            if (slot >= 0 && slot < FIXED_SLOTS) {
                fixed.set(slot, stored);
            } else if (slot >= FIXED_SLOTS) {
                int extra = slot - FIXED_SLOTS;
                while (extras.size() <= extra) extras.add(ItemStack.EMPTY);
                extras.set(extra, stored);
            }
        }
        LinkedHashSet<Integer> favorites = new LinkedHashSet<>();
        for (int value : root.getIntArray(FAVORITES)) favorites.add(value);
        return new ToolBagData(id, fixed, extras, favorites,
                root.contains(SELECTED, Tag.TAG_INT) ? root.getInt(SELECTED) : -1,
                root.getBoolean(AUTO), root.getInt(PRIORITY));
    }

    public void save(ItemStack bag, HolderLookup.Provider registries) {
        normalize();
        CompoundTag custom = bag.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag root = new CompoundTag();
        root.putUUID(ID, id);
        ListTag values = new ListTag();
        for (int index = 0; index < FIXED_SLOTS; index++) {
            append(values, registries, index, fixed.get(index));
        }
        for (int index = 0; index < extras.size(); index++) {
            append(values, registries, FIXED_SLOTS + index, extras.get(index));
        }
        root.put(ITEMS, values);
        root.putIntArray(FAVORITES, favorites.stream().mapToInt(Integer::intValue).toArray());
        root.putInt(SELECTED, selected);
        root.putBoolean(AUTO, autoSwitch);
        root.putInt(PRIORITY, priority);
        custom.put(ROOT, root);
        bag.set(DataComponents.CUSTOM_DATA, CustomData.of(custom));

        ItemStack active = selected();
        bag.set(DataComponents.CONTAINER, active.isEmpty()
                ? ItemContainerContents.EMPTY
                : ItemContainerContents.fromItems(List.of(active)));
        bag.set(DataComponents.ENCHANTMENTS, active.isEmpty()
                ? ItemEnchantments.EMPTY
                : active.getOrDefault(DataComponents.ENCHANTMENTS, ItemEnchantments.EMPTY));
    }

    private static void append(
            ListTag values, HolderLookup.Provider registries, int slot, ItemStack stack) {
        if (stack.isEmpty()) return;
        CompoundTag value = new CompoundTag();
        value.putInt(SLOT, slot);
        value.put(STACK, stack.saveOptional(registries));
        values.add(value);
    }

    private void normalize() {
        while (fixed.size() < FIXED_SLOTS) fixed.add(ItemStack.EMPTY);
        while (fixed.size() > FIXED_SLOTS) fixed.remove(fixed.size() - 1);
        for (int index = extras.size() - 1; index >= 0; index--) {
            if (!extras.get(index).isEmpty()) break;
            extras.remove(index);
        }
        favorites.removeIf(index -> index < 0 || index >= extras.size()
                || extras.get(index).isEmpty());
        while (favorites.size() > MAX_FAVORITES) {
            favorites.remove(favorites.iterator().next());
        }
        if (selected < 0 || selected >= FIXED_SLOTS + extras.size()
                || get(selected).isEmpty()) selected = -1;
    }

    public UUID id() { return id; }
    public List<ItemStack> fixed() { return fixed.stream().map(ItemStack::copy).toList(); }
    public List<ItemStack> extras() { return extras.stream().map(ItemStack::copy).toList(); }
    public Set<Integer> favorites() { return Set.copyOf(favorites); }
    public int selectedIndex() { return selected; }
    public boolean autoSwitch() { return autoSwitch; }
    public int priority() { return priority; }

    public ItemStack get(int fullIndex) {
        if (fullIndex >= 0 && fullIndex < FIXED_SLOTS) return fixed.get(fullIndex);
        int extra = fullIndex - FIXED_SLOTS;
        return extra >= 0 && extra < extras.size() ? extras.get(extra) : ItemStack.EMPTY;
    }

    public ItemStack selected() {
        return get(selected).copy();
    }

    public void select(int fullIndex) {
        selected = get(fullIndex).isEmpty() ? -1 : fullIndex;
    }

    public void setSelected(ItemStack updated) {
        if (selected < 0) return;
        if (updated.isEmpty()) {
            remove(selected);
            return;
        }
        updated = updated.copy();
        if (selected < FIXED_SLOTS) fixed.set(selected, updated);
        else extras.set(selected - FIXED_SLOTS, updated);
    }

    public boolean insert(ItemStack inserted, int fixedSlot) {
        if (inserted.isEmpty()) return false;
        ItemStack stored = inserted.copy();
        if (fixedSlot >= 0 && fixedSlot < FIXED_SLOTS && fixed.get(fixedSlot).isEmpty()) {
            fixed.set(fixedSlot, stored);
            if (selected < 0) selected = fixedSlot;
        } else {
            extras.add(stored);
            if (selected < 0) selected = FIXED_SLOTS + extras.size() - 1;
        }
        return true;
    }

    public ItemStack remove(int fullIndex) {
        if (fullIndex >= 0 && fullIndex < FIXED_SLOTS) {
            ItemStack removed = fixed.get(fullIndex);
            fixed.set(fullIndex, ItemStack.EMPTY);
            if (selected == fullIndex) selected = -1;
            return removed;
        }
        int extra = fullIndex - FIXED_SLOTS;
        if (extra < 0 || extra >= extras.size()) return ItemStack.EMPTY;
        ItemStack removed = extras.remove(extra);
        LinkedHashSet<Integer> shifted = new LinkedHashSet<>();
        for (int favorite : favorites) {
            if (favorite < extra) shifted.add(favorite);
            else if (favorite > extra) shifted.add(favorite - 1);
        }
        favorites.clear();
        favorites.addAll(shifted);
        if (selected == fullIndex) selected = -1;
        else if (selected > fullIndex) selected--;
        normalize();
        return removed;
    }

    public boolean toggleFavorite(int extraIndex) {
        if (extraIndex < 0 || extraIndex >= extras.size() || extras.get(extraIndex).isEmpty()) return false;
        if (favorites.remove(extraIndex)) return true;
        if (favorites.size() >= MAX_FAVORITES) return false;
        favorites.add(extraIndex);
        return true;
    }

    public void toggleAutoSwitch() { autoSwitch = !autoSwitch; }
    public void setPriority(int value) { priority = Math.max(0, Math.min(2, value)); }
    public void cyclePriority() { priority = (priority + 1) % 3; }

    public static ItemStack selectedShadow(ItemStack bag) {
        return bag.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).copyOne();
    }
}
