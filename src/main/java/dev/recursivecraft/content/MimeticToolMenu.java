package dev.recursivecraft.content;

import java.util.UUID;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/** Real item-owned container. Slot identities are stable, including empty cells. */
public final class MimeticToolMenu extends AbstractContainerMenu {
    public static final int TOOL_SLOTS = 18;
    private final Inventory inventory;
    private final int hostSlot;
    private final UUID identity;
    private ItemStack snapshot;
    private MimeticToolData data;
    private boolean loading;
    private int page = -1;
    private int layoutY = -1, layoutPage = Integer.MIN_VALUE;
    private final SimpleContainer contents = new SimpleContainer(TOOL_SLOTS) {
        @Override public void setChanged() {
            super.setChanged();
            if (!loading && inventory != null && !inventory.player.level().isClientSide && stillValid(inventory.player)) {
                data = MimeticToolData.load(host(), inventory.player.registryAccess());
                for (int i = 0; i < TOOL_SLOTS; i++) {
                    ItemStack tool = getItem(i);
                    if (!ItemStack.isSameItemSameComponents(data.tools.get(i), tool)) data.marked.set(i, false);
                    data.tools.set(i, tool.copy());
                }
                if (data.selected().isEmpty()) data.selected = -1;
                dev.recursivecraft.runtime.MimeticToolRuntime.saveAndRefresh(inventory.player, host(), data);
            }
        }
    };

    public MimeticToolMenu(int id, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(id, inventory, buffer.readVarInt(), buffer.readUUID(), ItemStack.STREAM_CODEC.decode(buffer));
    }
    public MimeticToolMenu(int id, Inventory inventory, int hostSlot, UUID identity, ItemStack snapshot) {
        super(ModContent.MIMETIC_TOOL_MENU.get(), id);
        this.inventory = inventory; this.hostSlot = hostSlot; this.identity = identity; this.snapshot = snapshot;
        data = MimeticToolData.load(snapshot, inventory.player.registryAccess());
        loadContents();
        for (int i = 0; i < TOOL_SLOTS + 36; i++) addSlot(createSlot(i, -1, inventoryY()));
    }
    public boolean matches(UUID id) { return identity.equals(id); }
    public ItemStack host() { return inventory.getItem(hostSlot); }
    public MimeticToolData configuration() {
        ItemStack source = host().is(ModContent.MIMETIC_TOOL.get()) ? host() : snapshot;
        MimeticToolData result = MimeticToolData.load(source, inventory.player.registryAccess());
        for (int i = 0; i < TOOL_SLOTS; i++) result.tools.set(i, contents.getItem(i));
        data = result;
        return result;
    }
    public void updateSnapshot(ItemStack host) { snapshot = host; data = MimeticToolData.load(host, inventory.player.registryAccess()); }
    public void refreshFromHost() {
        data = MimeticToolData.load(host(), inventory.player.registryAccess());
        loadContents();
    }
    private void loadContents() {
        loading = true;
        try { for (int i = 0; i < TOOL_SLOTS; i++) contents.setItem(i, data.tools.get(i).copy()); }
        finally { loading = false; }
    }
    private int inventoryY() {
        return MimeticToolLayout.inventoryY(data.displayedUpgrades().size(),data.capacity());
    }
    /** Client geometry only; server permissions never depend on page visibility. */
    public void layout(int page, int inventoryY) {
        this.page = page;
        if (layoutPage == page && layoutY == inventoryY) return;
        layoutPage = page; layoutY = inventoryY;
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = createSlot(i, page, inventoryY); slot.index = i; slots.set(i, slot);
        }
    }
    private Slot createSlot(int index, int currentPage, int inventoryY) {
        if (index < TOOL_SLOTS) return new Slot(contents, index,
                MimeticToolLayout.TOOL_SLOT_X + index % 9 * 18, MimeticToolLayout.TOOL_SLOT_Y + index / 9 * 18) {
            @Override public boolean mayPlace(ItemStack stack) { return index < capacity() && MimeticToolItem.accepts(stack); }
            @Override public int getMaxStackSize() { return 1; }
            @Override public boolean isActive() { return page < 0 && index < capacity(); }
            @Override public boolean mayPickup(Player player) { return index < capacity(); }
        };
        int inv = index - TOOL_SLOTS;
        int row = inv < 9 ? 3 : (inv - 9) / 9, col = inv < 9 ? inv : (inv - 9) % 9;
        int x = (currentPage == 3 ? 25 : 105) + col * 18;
        int y = (currentPage == 3 ? 144 : inventoryY + 1) + row * 18;
        return new Slot(inventory, inv, x, y) {
            @Override public boolean mayPlace(ItemStack stack) { return inv != hostSlot; }
            @Override public boolean mayPickup(Player player) { return inv != hostSlot; }
            @Override public boolean isActive() { return page < 0 || page == 3; }
        };
    }
    private int capacity() { return data.capacity(); }
    @Override public boolean stillValid(Player player) {
        if (player != inventory.player || inventory.selected != hostSlot || !host().is(ModContent.MIMETIC_TOOL.get())) return false;
        var root = host().getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.EMPTY).copyTag().getCompound(MimeticToolData.ROOT);
        return root.hasUUID("id") && root.getUUID("id").equals(identity);
    }
    @Override public void clicked(int slot, int button, ClickType type, Player player) {
        if (!stillValid(player)) return;
        // Block hotbar/offhand swaps that could move the containing item into its own warehouse.
        if (type == ClickType.SWAP && button == hostSlot || slot == TOOL_SLOTS + hostSlot) return;
        super.clicked(slot, button, type, player);
    }
    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (!stillValid(player) || index < 0 || index >= slots.size()) return ItemStack.EMPTY;
        Slot slot = slots.get(index);
        if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), copy = stack.copy();
        if (index < TOOL_SLOTS) {
            if (!moveItemStackTo(stack, TOOL_SLOTS, TOOL_SLOTS + 36, true)) return ItemStack.EMPTY;
        } else if (!MimeticToolItem.accepts(stack) || !moveItemStackTo(stack, 0, data.capacity(), false)) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY); else slot.setChanged();
        slot.onTake(player, stack);
        return copy;
    }
    @Override public boolean clickMenuButton(Player player, int button) {
        if (!stillValid(player) || button < 100 || button >= 100 + slots.size()) return false;
        int index = button - 100;
        Slot source = slots.get(index);
        if (!source.hasItem() || !source.mayPickup(player)) return false;
        ItemStack one = source.getItem().copyWithCount(1);
        if (index < TOOL_SLOTS) {
            if (!moveItemStackTo(one, TOOL_SLOTS, TOOL_SLOTS + 36, true)) return false;
        } else if (!MimeticToolItem.accepts(one) || !moveItemStackTo(one, 0, data.capacity(), false)) return false;
        source.getItem().shrink(1); source.setChanged(); broadcastChanges();
        return true;
    }
}
