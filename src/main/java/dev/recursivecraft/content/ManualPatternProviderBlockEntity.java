package dev.recursivecraft.content;

import appeng.api.config.Actionable;
import appeng.api.networking.GridFlags;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.IManagedGridNode;
import appeng.api.util.AECableType;
import appeng.core.definitions.AEItems;
import appeng.me.helpers.IGridConnectedBlockEntity;
import appeng.api.networking.security.IActionSource;
import appeng.helpers.externalstorage.*;
import appeng.api.stacks.GenericStack;
import dev.recursivecraft.data.*;
import dev.recursivecraft.integration.ae2.*;
import dev.recursivecraft.runtime.*;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.items.ItemStackHandler;

public final class ManualPatternProviderBlockEntity extends BlockEntity implements ConnectorBindable, MenuProvider, IGridConnectedBlockEntity {
    private static final String GRID_NODE_TAG = "provider_grid_node";
    private final IManagedGridNode mainNode = GridHelper.createManagedNode(this, (host, node) -> {
        host.refresh = true;
        host.setChanged();
    }).setInWorldNode(true).setFlags(GridFlags.REQUIRE_CHANNEL).setIdlePowerUsage(1.0)
            .setTagName(GRID_NODE_TAG);
    private UUID owner, bindingId = UUID.randomUUID();
    private GlobalPos anchor;
    private boolean refresh = true;
    private boolean awaitingReturns;
    private boolean blocking;
    private int roundRobin;
    public final ItemStackHandler patterns = new ItemStackHandler(36) {
        @Override public int getSlotLimit(int slot) { return 1; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return ManualPatternItem.snapshot(stack, level) != null; }
        @Override public void setStackInSlot(int slot, ItemStack stack) {
            super.setStackInSlot(slot, stack.isEmpty() ? stack : ManualPatternItem.convert(stack, ModContent.MANUAL_PATTERN.get()));
        }
        @Override protected void onContentsChanged(int slot) { refresh = true; setChanged(); }
    };
    public final ItemStackHandler upgrades = new ItemStackHandler(3) {
        @Override public int getSlotLimit(int slot) { return 1; }
        @Override public boolean isItemValid(int slot, ItemStack stack) { return stack.is(AEItems.CAPACITY_CARD.asItem()); }
        @Override protected void onContentsChanged(int slot) { setChanged(); }
    };
    /** Upgrade cards increase one dispatch's input queue, never the logic matrix execution or recovery rate. */
    public long batchLimit() {
        long limit = 16;
        for (int i = 0; i < upgrades.getSlots(); i++) if (!upgrades.getStackInSlot(i).isEmpty()) limit *= 4;
        return limit;
    }
    public final GenericStackInv returns = new GenericStackInv(this::setChanged, 9) {
        @Override public boolean canExtract() { return false; }
    };
    public final GenericStackItemStorage itemReturns = new GenericStackItemStorage(returns);
    public final GenericStackFluidStorage fluidReturns = new GenericStackFluidStorage(returns);
    public ManualPatternProviderBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.MANUAL_PROVIDER_ENTITY.get(), pos, state); returns.useRegisteredCapacities();
        mainNode.setVisualRepresentation(ModContent.MANUAL_PROVIDER_ITEM.get());
    }
    @Override public IGridNode getGridNode(Direction side) { return mainNode.getNode(); }
    @Override public IManagedGridNode getMainNode() { return mainNode; }
    @Override public void saveChanges() { setChanged(); }
    @Override public AECableType getCableConnectionType(Direction side) { return AECableType.SMART; }
    public boolean online() { return mainNode.isOnline() && mainNode.getGrid() != null; }
    public int availableTargets() {
        if (!(level instanceof ServerLevel sl) || !online()) return 0;
        int result = 0;
        for (Direction side : Direction.values()) {
            BlockPos target = worldPosition.relative(side);
            if (!sl.isLoaded(target)) continue;
            var neighbor = AeNetworkLink.gridNode(sl, target);
            if (neighbor != null && neighbor.getGrid() == mainNode.getGrid()) continue;
            if (appeng.helpers.patternprovider.PatternProviderTarget.get(sl, target, sl.getBlockEntity(target), side.getOpposite(), source()) != null) result++;
        }
        return result;
    }
    public void setOwner(Player player) {
        if (owner == null) { owner = player.getUUID(); mainNode.setOwningPlayer(player); setChanged(); }
    }
    public Direction facing() { return getBlockState().getValue(BlockStateProperties.FACING); }
    public IActionSource source() {
        var player = level instanceof ServerLevel sl && owner != null ? sl.getServer().getPlayerList().getPlayer(owner) : null;
        return player == null ? IActionSource.empty() : IActionSource.ofPlayer(player);
    }
    public boolean canUse(Player player) { return owner == null || owner.equals(player.getUUID()) || player.hasPermissions(2); }
    @Override public boolean bindConnector(ServerPlayer player, ItemStack linker) {
        player.displayClientMessage(Component.literal("苔晶样板供应器通过 AE 线缆连接，无需链接器绑定"), true);
        return false;
    }
    @Override public boolean unbindConnector(ServerPlayer player) {
        return false;
    }
    public boolean busy() {
        if (!(level instanceof ServerLevel sl)) return false;
        return CraftlineSavedData.get(sl.getServer()).ordersToTick().stream().flatMap(o -> o.machineWaits().stream())
                .anyMatch(w -> w.dimension().equals(sl.dimension()) && w.position().equals(worldPosition));
    }
    public boolean bound() { return online(); }
    public boolean configurationLocked() { return busy() || awaitingReturns; }
    public boolean canFlush() { return online() && !busy() && (awaitingReturns || !returns.isEmpty()); }
    public boolean awaitingReturns() { return awaitingReturns; }
    public void awaitingReturns(boolean value) { awaitingReturns = value; setChanged(); }
    public boolean blocking() { return blocking; }
    public void toggleBlocking() { if (!configurationLocked()) { blocking = !blocking; setChanged(); } }
    public int roundRobin() { return roundRobin; }
    public void nextTarget(int index) { roundRobin = (index + 1) % Direction.values().length; setChanged(); }
    public void flush(ServerPlayer player) {
        if (!canUse(player) || !canFlush() || anchor == null) return;
        AeNetworkLink.resolve(player.server, anchor).filter(n -> AeNetworkLink.canAccess(player, n.grid())).ifPresent(n -> {
            for (int i = 0; i < returns.size(); i++) {
                var s = returns.getStack(i); if (s == null) continue;
                long moved = AeStorageAccess.insert(n.grid(), s.what(), s.amount(), false, player);
                if (moved > 0) returns.setStack(i, moved == s.amount() ? null : new GenericStack(s.what(), s.amount() - moved));
            }
            if (returns.isEmpty()) awaitingReturns(false);
        });
    }
    private void registerRecipes() {
        if (!(level instanceof ServerLevel sl) || !online() || owner == null) return;
        var recipes = new ArrayList<ExternalRecipeSnapshot>();
        for (int i = 0; i < patterns.getSlots(); i++) {
            var stack = patterns.getStackInSlot(i);
            if (!stack.isEmpty() && !stack.is(ModContent.MANUAL_PATTERN.get())) patterns.setStackInSlot(i, stack);
            var recipe = ManualPatternItem.snapshot(patterns.getStackInSlot(i), level); if (recipe != null) recipes.add(recipe);
        }
        CraftlineSavedData.get(sl.getServer()).putBinding(new MachineBinding(bindingId, owner, anchor, sl.dimension(), worldPosition,
                BuiltInRegistries.BLOCK.getKey(getBlockState().getBlock()), Set.of(), recipes.stream().map(ExternalRecipeSnapshot::family).collect(java.util.stream.Collectors.toSet()), recipes, sl.getGameTime()));
        // Terminal anchors differ from this cable-connected provider's own position.
        PlanningSessionService.invalidateAll(); refresh = false;
    }
    private void unregister() {
        if (level instanceof ServerLevel sl) { CraftlineSavedData.get(sl.getServer()).removeBinding(sl.dimension(), worldPosition); if (anchor != null) PlanningSessionService.invalidateAll(); }
    }
    public static void tick(Level level, BlockPos p, BlockState s, ManualPatternProviderBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) return;
        GlobalPos self = GlobalPos.of(sl.dimension(), p);
        if (be.online()) {
            if (!self.equals(be.anchor)) {
                be.unregister(); be.anchor = self; be.refresh = true; be.setChanged();
            }
            if (be.refresh) be.registerRecipes();
        } else if (be.anchor != null && (sl.getGameTime() % 20 == 0)) {
            be.unregister(); be.anchor = null; be.refresh = true; be.setChanged();
        }
    }
    @Override public void clearRemoved() {
        super.clearRemoved();
        GridHelper.onFirstTick(this, be -> be.mainNode.create(be.getLevel(), be.getBlockPos()));
    }
    @Override public void setRemoved() { mainNode.destroy(); super.setRemoved(); }
    public void dropContents() {
        unregister();
        var drops = new ArrayList<ItemStack>();
        for (int i = 0; i < patterns.getSlots(); i++) drops.add(patterns.getStackInSlot(i));
        for (int i = 0; i < upgrades.getSlots(); i++) drops.add(upgrades.getStackInSlot(i));
        for (var stack : returns.toList()) if (stack != null) stack.what().addDrops(stack.amount(), drops, level, worldPosition);
        for (var stack : drops) net.minecraft.world.level.block.Block.popResource(level, worldPosition, stack);
    }
    @Override public Component getDisplayName() { return Component.translatable("block.recursivecraft.manual_pattern_provider"); }
    @Override public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) { return new ManualPatternProviderMenu(id, inventory, this); }
    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries); tag.put("patterns", patterns.serializeNBT(registries));
        tag.put("upgrades", upgrades.serializeNBT(registries)); returns.writeToChildTag(tag, "returns", registries);
        CompoundTag node = new CompoundTag(); mainNode.saveToNBT(node); tag.put(GRID_NODE_TAG, node);
        tag.putBoolean("awaiting_returns", awaitingReturns);
        tag.putBoolean("blocking", blocking); tag.putInt("round_robin", roundRobin);
        tag.putUUID("binding", bindingId); if (owner != null) tag.putUUID("owner", owner);
        if (anchor != null) { tag.putString("dimension", anchor.dimension().location().toString()); tag.putLong("anchor", anchor.pos().asLong()); }
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains(GRID_NODE_TAG)) mainNode.loadFromNBT(tag.getCompound(GRID_NODE_TAG));
        var savedPatterns = tag.getCompound("patterns");
        var loadedPatterns = new ItemStackHandler(Math.max(1, savedPatterns.getInt("Size")));
        loadedPatterns.deserializeNBT(registries, savedPatterns);
        for (int i = 0; i < Math.min(patterns.getSlots(), loadedPatterns.getSlots()); i++)
            patterns.setStackInSlot(i, loadedPatterns.getStackInSlot(i));
        if (tag.contains("upgrades")) upgrades.deserializeNBT(registries, tag.getCompound("upgrades"));
        returns.readFromChildTag(tag, "returns", registries);
        awaitingReturns = tag.getBoolean("awaiting_returns");
        blocking = tag.getBoolean("blocking");
        // Older saves may contain "directional"; all providers now scan every adjacent side.
        roundRobin = Math.floorMod(tag.getInt("round_robin"), Direction.values().length);
        if (tag.hasUUID("binding")) bindingId = tag.getUUID("binding"); owner = tag.hasUUID("owner") ? tag.getUUID("owner") : null;
        anchor = tag.contains("dimension") ? GlobalPos.of(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(tag.getString("dimension"))), BlockPos.of(tag.getLong("anchor"))) : null;
        refresh = true;
    }
}
