package dev.recursivecraft.content;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** The real tools and permanent growth upgrades live on the mimetic tool stack. */
public final class MimeticToolData {
    private static volatile HolderLookup.Provider delegateRegistries;
    private static final java.util.Map<CustomData, ItemStack> DELEGATES = new java.util.WeakHashMap<>();
    public static synchronized ItemStack selectedDelegate(ItemStack host) {
        CustomData custom = host.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        ItemStack cached = DELEGATES.get(custom);
        if (cached != null) return cached;
        if (delegateRegistries == null) return ItemStack.EMPTY;
        var root = custom.copyTag().getCompound(ROOT);
        var entries = root.getList("tools", Tag.TAG_COMPOUND);
        int selected = root.contains("selected") ? root.getInt("selected") : -1;
        ItemStack tool = selected >= 0 && selected < entries.size()
                ? ItemStack.parseOptional(delegateRegistries, entries.getCompound(selected)) : ItemStack.EMPTY;
        DELEGATES.put(custom, tool);
        return tool;
    }
    public static final String ROOT = "recursivecraft_mimetic_tool";
    public static final int BASE_CAPACITY = 9, GROWN_CAPACITY = 18;
    public enum Upgrade {
        GROWTH("容腔增殖"), CARE("共生养护"), SYNTHESIS("取长补短"), PRESERVATION("无损拟态"),
        CHAIN_ONE("连锁攻击 I", 1), CHAIN_TWO("连锁攻击 II", 2), CHAIN_THREE("连锁攻击 III", 3),
        CHAIN_FOUR("连锁攻击 IV", 4), TRAVEL("旅行");
        public final String title;
        public final int chainStage;
        Upgrade(String title) { this(title, 0); }
        Upgrade(String title, int chainStage) { this.title = title; this.chainStage = chainStage; }
        public String id() { return name().toLowerCase(java.util.Locale.ROOT); }
        public int bit() { return 1 << ordinal(); }
    }

    public UUID id = UUID.randomUUID();
    public int upgrades, enabledUpgrades, selected = -1, miningPriority = 4, combatPriority;
    public int[] miningOrder = {4, 0, 1, 2, 3}, combatOrder = {0, 1, 2};
    public int[] useOrder = {0, 1, 2, 3, 4}; // hoe, shovel, axe, ignition, other
    public final ArrayList<String> silkOnly = new ArrayList<>();
    public final ArrayList<String> inheritedAttributes = new ArrayList<>();
    public boolean auto = true, protect = true, combatLock = true;
    public final ArrayList<ItemStack> tools = new ArrayList<>();
    public final ArrayList<Boolean> marked = new ArrayList<>();
    public boolean marked(int index) { return index >= 0 && index < marked.size() && marked.get(index); }
    public MimeticToolData() {
        for (int i = 0; i < GROWN_CAPACITY; i++) { tools.add(ItemStack.EMPTY); marked.add(false); }
    }
    public int toolCount() { return (int) tools.stream().filter(tool -> !tool.isEmpty()).count(); }
    public boolean hasOverflow() { return tools.subList(BASE_CAPACITY, GROWN_CAPACITY).stream().anyMatch(tool -> !tool.isEmpty()); }
    public int addTool(ItemStack tool) {
        for (int i = 0; i < capacity(); i++) if (tools.get(i).isEmpty()) {
            replaceTool(i, tool); return i;
        }
        return -1;
    }
    public ItemStack removeTool(int index) {
        if (selected == index) selected = -1;
        return replaceTool(index, ItemStack.EMPTY);
    }
    public ItemStack replaceTool(int index, ItemStack tool) { marked.set(index, false); return tools.set(index, tool); }

    public boolean has(Upgrade upgrade) { return (upgrades & upgrade.bit()) != 0; }
    public boolean active(Upgrade upgrade) { return has(upgrade) && (enabledUpgrades & upgrade.bit()) != 0; }
    public int chainLevel() {
        if (!has(Upgrade.CHAIN_ONE)) return 0;
        if (!has(Upgrade.CHAIN_TWO)) return 1;
        if (!has(Upgrade.CHAIN_THREE)) return 2;
        return has(Upgrade.CHAIN_FOUR) ? 4 : 3;
    }
    public boolean chainEnabled() { return chainLevel() > 0 && active(Upgrade.CHAIN_ONE); }
    public boolean canUnlock(Upgrade upgrade) {
        return !has(upgrade) && (upgrade.chainStage == 0 || chainLevel() == upgrade.chainStage - 1);
    }
    public List<Upgrade> displayedUpgrades() {
        return java.util.Arrays.stream(Upgrade.values()).filter(upgrade -> has(upgrade) && upgrade.chainStage <= 1).toList();
    }
    public String upgradeTitle(Upgrade upgrade) {
        return upgrade == Upgrade.CHAIN_ONE ? "连锁攻击 " + new String[]{"", "I", "II", "III", "IV"}[chainLevel()] : upgrade.title;
    }
    public int capacity() { return active(Upgrade.GROWTH) ? GROWN_CAPACITY : BASE_CAPACITY; }
    public ItemStack selected() {
        return selected >= 0 && selected < tools.size() ? tools.get(selected) : ItemStack.EMPTY;
    }
    public static MimeticToolData load(ItemStack host, HolderLookup.Provider registries) {
        if (delegateRegistries != registries) {
            synchronized (MimeticToolData.class) { DELEGATES.clear(); delegateRegistries = registries; }
        }
        var root = host.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getCompound(ROOT);
        var result = new MimeticToolData();
        if (root.hasUUID("id")) result.id = root.getUUID("id");
        int upgradeMask = 0;
        for (Upgrade upgrade : Upgrade.values()) upgradeMask |= upgrade.bit();
        result.upgrades = root.getInt("upgrades") & upgradeMask;
        result.enabledUpgrades = (root.contains("enabledUpgrades") ? root.getInt("enabledUpgrades") : result.upgrades) & result.upgrades;
        result.selected = root.contains("selected") ? root.getInt("selected") : -1;
        result.auto = true;
        result.protect = !root.contains("protect") || root.getBoolean("protect");
        result.combatLock = !root.contains("combatLock") || root.getBoolean("combatLock");
        result.miningPriority = Math.clamp(root.getInt("miningPriority"), 0, 4);
        result.combatPriority = Math.clamp(root.getInt("combatPriority"), 0, 1);
        result.miningOrder = dev.recursivecraft.runtime.ToolPriorities.miningOrder(
                root.getIntArray("miningOrder"), result.miningPriority);
        result.combatOrder = dev.recursivecraft.runtime.ToolPriorities.normalize(
                root.getIntArray("combatOrder"), 3, result.combatPriority);
        int[] oldUseOrder = root.getIntArray("useOrder");
        if (oldUseOrder.length == 6 && java.util.Arrays.stream(oldUseOrder).distinct().count() == 6
                && java.util.Arrays.stream(oldUseOrder).allMatch(value -> value >= 0 && value < 6))
            result.useOrder = java.util.Arrays.stream(oldUseOrder).filter(value -> value != 5).toArray();
        else if (oldUseOrder.length == 3 && java.util.Arrays.stream(oldUseOrder).distinct().count() == 3
                && java.util.Arrays.stream(oldUseOrder).allMatch(value -> value >= 0 && value < 3))
            result.useOrder = new int[]{oldUseOrder[0], oldUseOrder[1], oldUseOrder[2], 3, 4};
        else result.useOrder = dev.recursivecraft.runtime.ToolPriorities.normalize(oldUseOrder, 5, 0);
        for (Tag value : root.getList("silkOnly", Tag.TAG_STRING)) {
            String id = value.getAsString();
            if (ResourceLocation.tryParse(id) != null && !result.silkOnly.contains(id) && result.silkOnly.size() < 128)
                result.silkOnly.add(id);
        }
        for (Tag value : root.getList("inheritedAttributes", Tag.TAG_STRING)) {
            String id = value.getAsString();
            if (ResourceLocation.tryParse(id) != null && !result.inheritedAttributes.contains(id)
                    && result.inheritedAttributes.size() < 64) result.inheritedAttributes.add(id);
        }
        result.miningPriority = result.miningOrder[0];
        result.combatPriority = result.combatOrder[0];
        ListTag entries = root.getList("tools", Tag.TAG_COMPOUND);
        byte[] marks = root.getByteArray("marked");
        for (int i = 0; i < Math.min(entries.size(), GROWN_CAPACITY); i++) {
            ItemStack tool = ItemStack.parseOptional(registries, entries.getCompound(i));
            if (!tool.isEmpty() && !tool.is(ModContent.MIMETIC_TOOL.get())) {
                result.tools.set(i, tool.copyWithCount(1));
                result.marked.set(i, i < marks.length && marks[i] != 0);
            }
        }
        if (result.selected < 0 || result.selected >= result.tools.size() || result.selected().isEmpty()) result.selected = -1;
        return result;
    }
    public void save(ItemStack host, HolderLookup.Provider registries) {
        saveContents(host, registries);
        ItemStack active = selected();
        if (active.isEmpty()) {
            host.remove(DataComponents.TOOL);
            host.remove(DataComponents.ATTRIBUTE_MODIFIERS);
            host.remove(DataComponents.ENCHANTMENTS);
        } else {
            copyComponent(host, active, DataComponents.TOOL);
            copyComponent(host, active, DataComponents.ATTRIBUTE_MODIFIERS);
            copyComponent(host, active, DataComponents.ENCHANTMENTS);
        }
    }
    public void saveContents(ItemStack host, HolderLookup.Provider registries) {
        CompoundTag custom = host.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        CompoundTag root = new CompoundTag();
        root.putUUID("id", id);
        root.putInt("upgrades", upgrades);
        root.putInt("enabledUpgrades", enabledUpgrades & upgrades);
        root.putInt("selected", selected);
        root.putBoolean("auto", auto);
        root.putBoolean("protect", protect);
        root.putBoolean("combatLock", combatLock);
        root.putInt("slotVersion", 1);
        root.putInt("miningPriority", miningPriority);
        root.putInt("combatPriority", combatPriority);
        root.putIntArray("miningOrder", miningOrder);
        root.putIntArray("combatOrder", combatOrder);
        root.putIntArray("useOrder", useOrder);
        ListTag silk = new ListTag();
        for (String id : silkOnly) silk.add(StringTag.valueOf(id));
        root.put("silkOnly", silk);
        ListTag attributes = new ListTag();
        for (String id : inheritedAttributes) attributes.add(StringTag.valueOf(id));
        root.put("inheritedAttributes", attributes);
        ListTag entries = new ListTag();
        for (ItemStack tool : tools) entries.add(tool.saveOptional(registries));
        root.put("tools", entries);
        byte[] marks = new byte[tools.size()];
        for (int i = 0; i < marks.length; i++) marks[i] = (byte)(marked(i) ? 1 : 0);
        root.putByteArray("marked", marks);
        custom.put(ROOT, root);
        host.set(DataComponents.CUSTOM_DATA, CustomData.of(custom));
        dev.recursivecraft.runtime.MimeticTravel.refreshMarker(host, active(Upgrade.TRAVEL));
    }
    private static <T> void copyComponent(ItemStack to, ItemStack from, net.minecraft.core.component.DataComponentType<T> type) {
        T value = from.get(type);
        if (value == null) to.remove(type); else to.set(type, value);
    }
    /** One point per tool per server tick, without inputs or energy. */
    public boolean repairTick() {
        if (!active(Upgrade.CARE)) return false;
        boolean changed = false;
        for (ItemStack tool : tools) if (tool.isDamageableItem() && tool.isDamaged()) {
            tool.setDamageValue(tool.getDamageValue() - 1);
            changed = true;
        }
        return changed;
    }
    public List<ItemStack> view() { return tools.stream().map(ItemStack::copy).toList(); }
}
