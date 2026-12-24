package dev.recursivecraft.content;

import appeng.api.stacks.GenericStack;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.SlotItemHandler;

/** Slot positions follow Lightning Tech's 176x245 overloaded pattern provider. */
public final class ManualPatternProviderMenu extends AbstractContainerMenu {
    private static final int PATTERN_SLOTS = 36;
    private static final int RETURN_SLOTS = 9;
    private static final int PLAYER_START = PATTERN_SLOTS + RETURN_SLOTS;
    private final ManualPatternProviderBlockEntity provider;
    private final SimpleContainer preview = new SimpleContainer(RETURN_SLOTS);
    private final ContainerData state = new SimpleContainerData(7);

    public ManualPatternProviderMenu(int id, Inventory inv, RegistryFriendlyByteBuf buf) {
        this(id, inv, (ManualPatternProviderBlockEntity) inv.player.level().getBlockEntity(buf.readBlockPos()));
    }

    public ManualPatternProviderMenu(int id, Inventory inv, ManualPatternProviderBlockEntity provider) {
        super(ModContent.MANUAL_PROVIDER_MENU.get(), id);
        this.provider = provider;
        for (int i = 0; i < PATTERN_SLOTS; i++) {
            int x = 8 + i % 9 * 18, y = 42 + i / 9 * 18;
            addSlot(new SlotItemHandler(provider.patterns, i, x, y) {
                @Override public boolean mayPlace(ItemStack stack) { return !configurationLocked() && super.mayPlace(stack); }
                @Override public boolean mayPickup(Player player) { return !configurationLocked(); }
            });
        }
        for (int i = 0; i < RETURN_SLOTS; i++) addSlot(new Slot(preview, i, 8 + i * 18, 127) {
            @Override public boolean mayPlace(ItemStack stack) { return false; }
            @Override public boolean mayPickup(Player player) { return false; }
        });
        for (int row = 0; row < 3; row++) for (int col = 0; col < 9; col++)
            addSlot(new Slot(inv, col + row * 9 + 9, 8 + col * 18, 161 + row * 18));
        for (int col = 0; col < 9; col++) addSlot(new Slot(inv, col, 8 + col * 18, 219));
        for (int i = 0; i < 3; i++) addSlot(new SlotItemHandler(provider.upgrades, i, 175, 6 + i * 18) {
            @Override public boolean mayPlace(ItemStack stack) { return !configurationLocked() && super.mayPlace(stack); }
            @Override public boolean mayPickup(Player player) { return !configurationLocked(); }
        });
        addDataSlots(state);
    }

    public boolean bound() { return state.get(0) != 0; }
    public int availableTargets() { return state.get(4); }
    public boolean busy() { return state.get(1) != 0; }
    public boolean retained() { return state.get(2) != 0; }
    public boolean blocking() { return state.get(3) != 0; }
    public boolean canFlush() { return state.get(6) != 0; }
    public int batchLimit() { return Math.max(16, state.get(5)); }
    public boolean configurationLocked() {
        return provider.getLevel().isClientSide ? busy() || retained() : provider.configurationLocked();
    }

    @Override public void broadcastChanges() {
        if (!provider.getLevel().isClientSide) {
            for (int i = 0; i < RETURN_SLOTS; i++) preview.setItem(i, GenericStack.wrapInItemStack(provider.returns.getStack(i)));
            state.set(0, provider.bound() ? 1 : 0); state.set(1, provider.busy() ? 1 : 0);
            state.set(2, provider.awaitingReturns() ? 1 : 0);
            state.set(3, provider.blocking() ? 1 : 0);
            state.set(4, provider.availableTargets());
            state.set(5, (int) Math.min(32767, provider.batchLimit()));
            state.set(6, provider.canFlush() ? 1 : 0);
        }
        super.broadcastChanges();
    }

    @Override public boolean clickMenuButton(Player player, int button) {
        if (!stillValid(player) || !(player instanceof ServerPlayer server) || !provider.canUse(player)) return false;
        switch (button) {
            case 0 -> provider.flush(server);
            case 1 -> provider.toggleBlocking();
            default -> { return false; }
        }
        broadcastChanges();
        return true;
    }

    @Override public ItemStack quickMoveStack(Player player, int index) {
        if (index < 0 || index >= slots.size() || index >= PATTERN_SLOTS && index < PLAYER_START) return ItemStack.EMPTY;
        var slot = slots.get(index); if (!slot.hasItem() || !slot.mayPickup(player)) return ItemStack.EMPTY;
        var stack = slot.getItem(); var copy = stack.copy();
        if (index < PATTERN_SLOTS || index >= PLAYER_START + 36) {
            if (!moveItemStackTo(stack, PLAYER_START, PLAYER_START + 36, true)) return ItemStack.EMPTY;
        } else {
            // Accepted machine items keep their route even when those slots are full or locked.
            if (provider.patterns.isItemValid(0, stack)) {
                if (!moveItemStackTo(stack, 0, PATTERN_SLOTS, false)) return ItemStack.EMPTY;
            } else if (provider.upgrades.isItemValid(0, stack)) {
                if (!moveItemStackTo(stack, PLAYER_START + 36, slots.size(), false)) return ItemStack.EMPTY;
            } else if (index < PLAYER_START + 27) {
                if (!moveItemStackTo(stack, PLAYER_START + 27, PLAYER_START + 36, false)) return ItemStack.EMPTY;
            } else if (!moveItemStackTo(stack, PLAYER_START, PLAYER_START + 27, false)) return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY); else slot.setChanged();
        return copy;
    }

    @Override public boolean stillValid(Player player) {
        return !provider.isRemoved() && provider.canUse(player) && player.level() == provider.getLevel()
                && player.distanceToSqr(provider.getBlockPos().getCenter()) <= 64;
    }
}
