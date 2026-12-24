package dev.recursivecraft.content;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import dev.recursivecraft.data.EntityScanSavedData;
import dev.recursivecraft.data.ScannedLootTable;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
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
import net.minecraft.util.Mth;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;

public final class LootFabricatorBlockEntity extends BlockEntity implements MenuProvider {
    /** FE 缓存容量。原值 100000000，配置默认 200000000（2 倍）。 */
    public static int energyCapacity() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineLootEnergyCapacity();
    }
    /** 每轮生成耗电（FE）。成本类数值，默认维持原值。 */
    public static int energyPerRoll() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineLootEnergyPerRoll();
    }
    /** 一轮生成的基础周期刻数。原值 400，配置默认 200（速度 2 倍）。 */
    public static int cycleTicks() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineLootCycleTicks();
    }
    /** 升级槽只有 2 格，加速/增收按卡片等级生效，其他卡保留原堆叠（见 {@link #CARD_LIMIT}）。 */
    public static final int UPGRADE_SLOTS = 2;

    /** 同一种卡最多生效 / 堆叠的数量。 */
    public static final int CARD_LIMIT = ModContent.UPGRADE_CARD_LIMIT;
    private static final int MAX_BUFFER_STACKS = 4_096;
    /**
     * 每刻最多回传 AE 的产出组数：配置基准 × **加速卡加成**（{@code 1 << 加速卡数}，与制造周期
     * 提速用的是同一个倍率）。逻辑矩阵加成留给自动合成里的工作机器。
     */
    public int flushStacksPerTick() {
        return dev.recursivecraft.config.RecursiveCraftConfig.machineLootFlushStacks()
                * (1 << Math.min(20, installedSpeedCards()));
    }
    private static final ResourceLocation AE_SPEED_CARD =
            ResourceLocation.fromNamespaceAndPath("ae2", "speed_card");

    private UUID owner;
    private GlobalPos networkAnchor;
    private String selectedLootKey = "";
    private boolean running;
    private boolean structureMode,matrixPaid,legacyPartsRemoved;
    private boolean loadingStructure;
    private Boolean queuedMode;
    private String queuedLootKey;
    private final CompoundTag lootPreviews = new CompoundTag();
    private final java.util.ArrayDeque<ItemStack> pendingDrops=new java.util.ArrayDeque<>();
    private dev.recursivecraft.schematic.InferenceProgram structure,pendingStructure,queuedStructure;
    private int materialCursor,chestCursor;
    private long materialDone;
    private final SimpleContainer matrix=new SimpleContainer(1);
    private ItemStack visualIcon=net.minecraft.world.item.Items.CHEST.getDefaultInstance();
    private CompoundTag visualPreview=new CompoundTag();
    private boolean visualRunning;
    private int visualRevision;
    SimpleContainer matrix(){return matrix;}
    public boolean structureMode(){return structureMode;}
    public boolean visualRunning(){return level!=null&&level.isClientSide?visualRunning:running;}
    public ItemStack visualIcon(){return visualIcon;}
    public CompoundTag visualPreview(){return visualPreview;}
    public int visualRevision(){return visualRevision;}
    public CompoundTag inferenceState() {
        var tag=new CompoundTag();tag.putBoolean("structure_mode",queuedMode==null?structureMode:queuedMode);tag.putBoolean("loading",loadingStructure);tag.put("loot_previews",lootPreviews.copy());
        if(queuedStructure!=null)tag.put("program",queuedStructure.save());
        else if(structure!=null)tag.put("program",structure.save());
        tag.putBoolean("queued_structure",queuedStructure!=null||queuedMode!=null||queuedLootKey!=null);
        var names=new ListTag();dev.recursivecraft.schematic.InferenceProgram.available().forEach(n->names.add(net.minecraft.nbt.StringTag.valueOf(n)));tag.put("structures",names);
        tag.putInt("energy",energy.getEnergyStored());tag.putInt("capacity",energyCapacity());tag.putInt("cost",effectiveEnergyPerRoll());return tag;
    }
    private boolean busyCycle(){return matrixPaid||cycleProgress>0||pendingStructure!=null||pendingRolls>0||!pendingDrops.isEmpty();}
    public boolean toggleMode(Player player) {
        if(!canConfigure(player))return false;
        boolean next=!(queuedMode==null?structureMode:queuedMode);
        if(busyCycle()||loadingStructure)queuedMode=next;else structureMode=next;
        sync();return true;
    }
    public boolean previewLoot(ServerPlayer player,String table) {
        if(!canConfigure(player))return false;
        var id=ResourceLocation.tryParse(table);if(id==null)return false;
        var program=queuedStructure==null?structure:queuedStructure;
        if(program==null||!program.chests().contains(id))return false;
        if(!lootPreviews.contains(table)){
            var entries=new ListTag();
            for(var drop:EntityScanSavedData.sampleContainerLoot(player,player.serverLevel(),worldPosition.getCenter(),ResourceKey.create(Registries.LOOT_TABLE,id))){
                var entry=new CompoundTag();entry.put("stack",drop.stack().save(player.registryAccess()));entry.putInt("chance",drop.probabilityPpm());entries.add(entry);
            }
            lootPreviews.put(table,entries);
        }
        return true;
    }
    public boolean selectStructure(ServerPlayer player,String name) {
        if(!canConfigure(player)||loadingStructure)return false;
        loadingStructure=true;
        queuedMode=true;
        var registries=player.registryAccess();var selectedLevel=level;var server=player.server;
        // Decode/count only immutable file and registry data off-thread. The
        // actual selection and all machine/world mutations stay on the server.
        java.util.concurrent.CompletableFuture.supplyAsync(()->{
            try{return dev.recursivecraft.schematic.InferenceProgram.read(name,registries);}
            catch(Exception error){throw new java.util.concurrent.CompletionException(error);}
        },net.minecraft.Util.backgroundExecutor()).whenComplete((program,error)->server.execute(()->{
            loadingStructure=false;
            if(isRemoved()||level!=selectedLevel||!canConfigure(player))return;
            if(error!=null)player.displayClientMessage(Component.literal("无法读取结构记录，请检查文件"),true);
            else {
                if(busyCycle()){queuedStructure=program;}
                else {structure=program;structureMode=queuedMode==null||queuedMode;queuedStructure=null;queuedMode=null;}
                sync();
            }
            if(player.connection!=null&&player.distanceToSqr(worldPosition.getCenter())<=64)
                dev.recursivecraft.network.LootFabricatorPayloads.send(player,worldPosition);
        }));
        return true;
    }
    private boolean outputAdjacent;
    private int cycleProgress;
    private long completedRolls;
    private FabricatorStatus status = FabricatorStatus.UNBOUND;
    private EnergySource lastEnergySource = EnergySource.NONE;
    private int lastFeUsed;
    private int lastAeUsed;
    private final FabricatorEnergyStorage energy = new FabricatorEnergyStorage();
    private final SimpleContainer upgrades = watchedUpgrades();
    private final List<ItemStack> outputBuffer = new ArrayList<>();
    private IGrid cachedGrid;
    private long nextNetworkResolveTick;

    private final ContainerData menuData = new ContainerData() {
        @Override public int get(int index) {
            return switch (index) {
                case 0 -> running ? 1 : 0;
                case 1 -> status.ordinal();
                case 2 -> (int)((long)energy.getEnergyStored()*10_000/Math.max(1,energy.getMaxEnergyStored()));
                case 3 -> 10_000;
                case 4 -> cycleProgress;
                case 5 -> effectiveCycleTicks();
                case 6 -> effectiveEnergyPerRoll();
                case 7 -> installedSpeedCards();
                case 8 -> installedFortuneCards();
                case 9 -> installedSilkCards();
                case 10 -> installedEfficiencyCards();
                case 11 -> outputBuffer.size();
                case 12 -> clampLong(bufferedItemCount());
                case 13 -> lastEnergySource.ordinal();
                case 14 -> clampLong(completedRolls);
                case 15 -> lastFeUsed;
                case 16 -> lastAeUsed;
                case 17 -> outputAdjacent ? 1 : 0;
                default -> 0;
            };
        }
        @Override public void set(int index, int value) { }
        @Override public int getCount() { return LootFabricatorMenu.DATA_COUNT; }
    };

    public LootFabricatorBlockEntity(BlockPos pos, BlockState state) {
        super(ModContent.LOOT_FABRICATOR_ENTITY.get(), pos, state);
        matrix.addListener(ignored->setChanged());
    }

    public IEnergyStorage energyStorage() { return energy; }
    SimpleContainer upgrades() { return upgrades; }
    ContainerData menuData() { return menuData; }
    public String selectedLootKey() { return queuedLootKey==null?selectedLootKey:queuedLootKey; }

    public void setOwner(UUID owner) {
        this.owner = owner;
        setChanged();
    }

    public boolean bind(ServerPlayer player, GlobalPos anchor) {
        if (!canConfigure(player)) return false;
        owner = player.getUUID();
        networkAnchor = anchor;
        invalidateNetworkCache();
        status = FabricatorStatus.IDLE;
        sync();
        return true;
    }

    public boolean unbind(ServerPlayer player) {
        if (!canConfigure(player)) return false;
        running = false;
        networkAnchor = null;
        invalidateNetworkCache();
        status = FabricatorStatus.UNBOUND;
        sync();
        return true;
    }

    public boolean selectLoot(ServerPlayer player, String key) {
        if (!canConfigure(player)) return false;
        ScannedLootTable scan = EntityScanSavedData.get(player.getServer()).findLoot(key);
        if (scan == null) return false;
        if(busyCycle()||loadingStructure){queuedLootKey=scan.key();queuedMode=false;}
        else {selectedLootKey=scan.key();structureMode=false;visualIcon=scan.icon();}
        status = networkAnchor == null ? FabricatorStatus.UNBOUND : FabricatorStatus.IDLE;
        sync();
        return true;
    }

    public boolean toggleRunning(Player player) {
        if (!canConfigure(player)) return false;
        running = !running;
        if (!running) status = networkAnchor == null
                ? FabricatorStatus.UNBOUND : FabricatorStatus.IDLE;
        sync();
        return true;
    }

    public boolean toggleAdjacentOutput(Player player) {
        if (!canConfigure(player)) return false;
        outputAdjacent = !outputAdjacent;
        status = FabricatorStatus.IDLE;
        sync();
        return true;
    }

    public boolean acceptsUpgrade(ItemStack stack) {
        return isSpeedCard(stack)
                || TieredUpgradeCards.isFortune(stack)
                || stack.is(ModContent.SILK_TOUCH_CARD.get())
                || stack.is(ModContent.ENERGY_EFFICIENCY_CARD.get());
    }

    public boolean tryInsertUpgrade(Player player, ItemStack held) {
        if (!canConfigure(player) || !acceptsUpgrade(held)) return false;
        if (!TieredUpgradeCards.canInsert(upgrades,held)) return false;
        // 等级卡每类只装一张；其他升级保留原有堆叠。
        for (int slot = 0; slot < upgrades.getContainerSize(); slot++) {
            ItemStack existing = upgrades.getItem(slot);
            if (existing.isEmpty() || existing.getCount() >= TieredUpgradeCards.slotLimit(held,CARD_LIMIT)) continue;
            if (!ItemStack.isSameItemSameComponents(existing, held)) continue;
            existing.grow(1);
            upgrades.setChanged();
            if (!player.getAbilities().instabuild) held.shrink(1);
            sync();
            return true;
        }
        for (int slot = 0; slot < upgrades.getContainerSize(); slot++) {
            if (!upgrades.getItem(slot).isEmpty()) continue;
            upgrades.setItem(slot, held.copyWithCount(1));
            if (!player.getAbilities().instabuild) held.shrink(1);
            sync();
            return true;
        }
        return false;
    }

    private boolean canConfigure(Player player) {
        return owner == null || owner.equals(player.getUUID())
                || player instanceof ServerPlayer serverPlayer && serverPlayer.hasPermissions(2);
    }

    public static void serverTick(
            Level ignored, BlockPos pos, BlockState state, LootFabricatorBlockEntity fabricator) {
        if (fabricator.level instanceof ServerLevel serverLevel) {
            if(!fabricator.legacyPartsRemoved&&LargeMachineStructure.loaded(serverLevel,pos)) {
                LargeMachineStructure.removeParts(serverLevel,pos);fabricator.legacyPartsRemoved=true;
            }
            SmallMachineBlock.setLit(serverLevel,pos,fabricator.status==FabricatorStatus.RUNNING);
            if (fabricator.running || !fabricator.outputBuffer.isEmpty() || !fabricator.matrix.getItem(0).isEmpty()
                    || fabricator.queuedMode != null || fabricator.queuedStructure != null || fabricator.queuedLootKey != null)
                dev.recursivecraft.runtime.PerformanceWorkScheduler.submit(fabricator, () -> {
                    fabricator.tickServer(serverLevel);
                });
            else dev.recursivecraft.runtime.PerformanceWorkScheduler.cancel(fabricator);
        }
    }

    private ResourceLocation pendingLoot;
    private int pendingRolls;
    private int pendingLuck;
    private int pendingAttempts = 1;

    private void tickServer(ServerLevel level) {
        IGrid grid = resolveGrid(level);
        var legacyMatrix=matrix.getItem(0);
        if(grid!=null&&!legacyMatrix.isEmpty()){
            int returned=(int)AeStorageAccess.insertUnpowered(grid,appeng.api.stacks.AEItemKey.of(legacyMatrix),legacyMatrix.getCount(),false,IActionSource.empty());
            if(returned>0){matrix.removeItem(0,returned);setChanged();}
        }
        if (!outputBuffer.isEmpty()) {
            if (!outputAdjacent && grid == null) {
                setStatus(networkAnchor == null
                        ? FabricatorStatus.UNBOUND : FabricatorStatus.PAUSED_NETWORK);
                return;
            }
            FlushResult result = outputAdjacent
                    ? flushBufferToAdjacent(level) : flushBuffer(grid);
            if (result == FlushResult.BLOCKED) {
                setStatus(FabricatorStatus.PAUSED_STORAGE);
                return;
            }
        }
        if(!busyCycle()&&!loadingStructure&&(queuedMode!=null||queuedStructure!=null||queuedLootKey!=null)) {
            if(queuedStructure!=null){structure=queuedStructure;queuedStructure=null;}
            if(queuedLootKey!=null){selectedLootKey=queuedLootKey;queuedLootKey=null;var scan=EntityScanSavedData.get(level.getServer()).findLoot(selectedLootKey);if(scan!=null)visualIcon=scan.icon();}
            if(queuedMode!=null){structureMode=queuedMode;queuedMode=null;}
            sync();
        }
        if (!running || loadingStructure) return;
        if(!pendingDrops.isEmpty()) {
            for(int i=0;i<16&&!pendingDrops.isEmpty()&&outputBuffer.size()<MAX_BUFFER_STACKS-1;i++) {
                var next=pendingDrops.peekFirst();int amount=Math.min(next.getCount(),next.getMaxStackSize());
                enqueue(next.copyWithCount(amount));next.shrink(amount);if(next.isEmpty())pendingDrops.removeFirst();
            }
            setChanged();return;
        }
        if(pendingStructure!=null) {
            if(outputBuffer.size()>MAX_BUFFER_STACKS-128)return;
            for(int n=0;n<16&&materialCursor<pendingStructure.materials().size();n++) {
                var entry=pendingStructure.materials().get(materialCursor);
                int count=(int)Math.min(entry.item().getDefaultInstance().getMaxStackSize(),entry.amount()-materialDone);
                enqueue(new ItemStack(entry.item(),count));materialDone+=count;
                if(materialDone>=entry.amount()){materialCursor++;materialDone=0;}
            }
            if(materialCursor==pendingStructure.materials().size()) {
                if(chestCursor<pendingStructure.chests().size()) {
                    pendingLuck=0;pendingAttempts=1;
                    for(var drop:rollLoot(level,pendingStructure.chests().get(chestCursor++)))if(!drop.isEmpty())pendingDrops.add(drop.copy());
                }else {pendingStructure=null;completedRolls++;matrixPaid=false;}
            }
            setChanged();return;
        }
        if (pendingRolls > 0 && pendingLoot != null) {
            if (outputBuffer.size() >= MAX_BUFFER_STACKS - 128) return;
            for (ItemStack drop : rollLoot(level, pendingLoot)) if(!drop.isEmpty())pendingDrops.add(drop.copy());
            if (--pendingRolls == 0) { completedRolls++; pendingLoot = null;matrixPaid=false; }
            setChanged();
            return;
        }
        if (structureMode?structure==null:selectedLootKey.isBlank()) {
            setStatus(FabricatorStatus.NO_SELECTION);
            return;
        }
        ScannedLootTable scan = EntityScanSavedData.get(level.getServer()).findLoot(selectedLootKey);
        if (!structureMode&&scan == null) {
            setStatus(FabricatorStatus.INVALID_TABLE);
            return;
        }
        if (!outputAdjacent && grid == null) {
            setStatus(networkAnchor == null
                    ? FabricatorStatus.UNBOUND : FabricatorStatus.PAUSED_NETWORK);
            return;
        }
        if (outputBuffer.size() >= MAX_BUFFER_STACKS - 128) {
            setStatus(FabricatorStatus.PAUSED_STORAGE);
            return;
        }

        int duration = effectiveCycleTicks();
        int energyPerTick = Math.max(1, (effectiveEnergyPerRoll() + duration - 1) / duration);
        if (!hasPower(grid, energyPerTick)) {
            setStatus(FabricatorStatus.PAUSED_POWER);
            return;
        }
        if(!matrixPaid) {
            var needed=structureMode?ModContent.STRUCTURE_MATRIX.get():ModContent.MATTER_MATRIX.get();
            if(grid!=null&&AeStorageAccess.extract(grid,appeng.api.stacks.AEItemKey.of(needed),1,false,IActionSource.empty())==1)matrixPaid=true;
            else {setStatus(FabricatorStatus.PAUSED_MATRIX);return;}
        }
        consumePower(grid, energyPerTick);
        cycleProgress++;
        setStatus(FabricatorStatus.RUNNING);
        if (cycleProgress < duration) {
            if ((cycleProgress & 15) == 0) setChanged();
            return;
        }

        if(structureMode) {pendingStructure=structure;materialCursor=0;materialDone=0;chestCursor=0;cycleProgress=0;setChanged();return;}
        pendingLoot = scan.lootTable();
        pendingRolls = 1 << installedFortuneCards();
        pendingLuck = installedFortuneCards();
        pendingAttempts = 1 + installedSilkCards() * 2;
        cycleProgress = 0;
        setChanged();
    }

    private List<ItemStack> rollLoot(ServerLevel level, ResourceLocation tableId) {
        ResourceKey<LootTable> tableKey = ResourceKey.create(Registries.LOOT_TABLE, tableId);
        LootTable table = level.getServer().reloadableRegistries().getLootTable(tableKey);
        int rolls = 1;
        int attempts = pendingAttempts;
        ArrayList<ItemStack> combined = new ArrayList<>();
        for (int roll = 0; roll < rolls; roll++) {
            List<ItemStack> result = List.of();
            for (int attempt = 0; attempt < attempts && result.isEmpty(); attempt++) {
                LootParams.Builder builder = new LootParams.Builder(level)
                        .withParameter(LootContextParams.ORIGIN, Vec3.atCenterOf(worldPosition))
                        .withLuck(pendingLuck);
                Entity contextEntity = owner == null ? null : level.getPlayerByUUID(owner);
                if (contextEntity != null) {
                    builder.withOptionalParameter(LootContextParams.THIS_ENTITY, contextEntity);
                }
                result = dev.recursivecraft.integration.spawner.LootRollContext.roll(table,
                        builder.create(LootContextParamSets.CHEST),tableId,level.random);
            }
            combined.addAll(result);
        }
        return combined;
    }

    private IGrid resolveGrid(ServerLevel level) {
        if (networkAnchor == null) return null;
        long now = level.getGameTime();
        if (now < nextNetworkResolveTick) return cachedGrid;
        cachedGrid = AeNetworkLink.resolve(level.getServer(), networkAnchor)
                .map(AeNetworkLink.ResolvedNetwork::grid).orElse(null);
        nextNetworkResolveTick = now + 20;
        return cachedGrid;
    }

    private void invalidateNetworkCache() {
        cachedGrid = null;
        nextNetworkResolveTick = 0L;
    }

    private boolean hasPower(@Nullable IGrid grid, int amount) {
        int fromFe = Math.min(amount, energy.getEnergyStored());
        double neededAe = amount - fromFe;
        return neededAe <= 0 || grid != null && grid.getEnergyService().extractAEPower(
                neededAe, Actionable.SIMULATE, PowerMultiplier.CONFIG) + 0.0001 >= neededAe;
    }

    private void consumePower(@Nullable IGrid grid, int amount) {
        int fromFe = Math.min(amount, energy.getEnergyStored());
        double neededAe = amount - fromFe;
        lastFeUsed = fromFe;
        lastAeUsed = (int) Math.ceil(neededAe);
        lastEnergySource = fromFe > 0 && neededAe > 0 ? EnergySource.HYBRID
                : fromFe > 0 ? EnergySource.FE : neededAe > 0 ? EnergySource.AE : EnergySource.NONE;
        energy.consume(fromFe);
        dev.recursivecraft.runtime.AePowerTelemetry.feUsed(this, fromFe);
        if (neededAe > 0 && grid != null) {
            dev.recursivecraft.runtime.AePowerTelemetry.extract(this, grid.getEnergyService(),
                    neededAe, Actionable.MODULATE, PowerMultiplier.CONFIG);
        }
    }

    private SimpleContainer watchedUpgrades() {
        SimpleContainer container = new SimpleContainer(UPGRADE_SLOTS);
        container.addListener(ignored -> {
            cycleProgress = Math.min(cycleProgress, effectiveCycleTicks() - 1);
            setChanged();
            if (level != null && !level.isClientSide) sync();
        });
        return container;
    }

    private int countUpgrade(Predicate<ItemStack> predicate) {
        int count = 0;
        for (int slot = 0; slot < upgrades.getContainerSize(); slot++) {
            ItemStack stack = upgrades.getItem(slot);
            if (predicate.test(stack)) count += stack.getCount();
        }
        return Mth.clamp(count, 0, CARD_LIMIT);
    }

    private boolean isSpeedCard(ItemStack stack) {
        return TieredUpgradeCards.isSpeed(stack);
    }
    private int installedSpeedCards() { return TieredUpgradeCards.installedLevel(upgrades,TieredUpgradePolicy.Kind.SPEED); }
    private int installedFortuneCards() {
        return TieredUpgradeCards.installedLevel(upgrades,TieredUpgradePolicy.Kind.FORTUNE);
    }
    private int installedSilkCards() {
        return countUpgrade(stack -> stack.is(ModContent.SILK_TOUCH_CARD.get()));
    }
    private int installedEfficiencyCards() {
        return countUpgrade(stack -> stack.is(ModContent.ENERGY_EFFICIENCY_CARD.get()));
    }
    private int effectiveCycleTicks() {
        return Math.max(20, cycleTicks() >> installedSpeedCards());
    }
    private int effectiveEnergyPerRoll() {
        int perRoll = Math.max(250_000, energyPerRoll() >> installedEfficiencyCards());
        if(structureMode&&structure!=null)return (int)Math.min(Integer.MAX_VALUE/2,Math.max(perRoll,structure.itemCount()*200L));
        return perRoll * (1 << installedFortuneCards());
    }

    private void enqueue(ItemStack incoming) {
        if (incoming.isEmpty()) return;
        ItemStack remaining = incoming.copy();
        for (ItemStack existing : outputBuffer) {
            if (!ItemStack.isSameItemSameComponents(existing, remaining)) continue;
            int moved = Math.min(remaining.getCount(), existing.getMaxStackSize() - existing.getCount());
            if (moved <= 0) continue;
            existing.grow(moved);
            remaining.shrink(moved);
            if (remaining.isEmpty()) return;
        }
        while (!remaining.isEmpty() && outputBuffer.size() < MAX_BUFFER_STACKS) {
            int moved = Math.min(remaining.getCount(), remaining.getMaxStackSize());
            outputBuffer.add(remaining.copyWithCount(moved));
            remaining.shrink(moved);
        }
    }

    private FlushResult flushBuffer(IGrid grid) {
        int visited = 0;
        boolean changed = false;
        for (int index = 0; index < outputBuffer.size()
                && visited < flushStacksPerTick(); visited++) {
            ItemStack stack = outputBuffer.get(index);
            long inserted = AeStorageAccess.insert(
                    grid, stack, stack.getCount(), false, IActionSource.empty());
            if (inserted <= 0) {
                if (changed) setChanged();
                return FlushResult.BLOCKED;
            }
            changed = true;
            if (inserted >= stack.getCount()) outputBuffer.remove(index);
            else {
                stack.shrink((int) inserted);
                setChanged();
                return FlushResult.BLOCKED;
            }
        }
        if (changed) setChanged();
        return outputBuffer.isEmpty() ? FlushResult.EMPTY : FlushResult.PROGRESS;
    }

    private FlushResult flushBufferToAdjacent(ServerLevel level) {
        int visited = 0;
        boolean changed = false;
        for (int index = 0; index < outputBuffer.size()
                && visited < flushStacksPerTick(); visited++) {
            ItemStack stack = outputBuffer.get(index);
            ItemStack remaining = stack.copy();
            for (Direction direction : Direction.values()) {
                IItemHandler target = level.getCapability(
                        Capabilities.ItemHandler.BLOCK,
                        worldPosition.relative(direction), direction.getOpposite());
                if (target == null) continue;
                for (int slot = 0; slot < target.getSlots() && !remaining.isEmpty(); slot++) {
                    remaining = target.insertItem(slot, remaining, false);
                }
                if (remaining.isEmpty()) break;
            }
            int inserted = stack.getCount() - remaining.getCount();
            if (inserted <= 0) {
                if (changed) setChanged();
                return FlushResult.BLOCKED;
            }
            changed = true;
            if (remaining.isEmpty()) outputBuffer.remove(index);
            else {
                outputBuffer.set(index, remaining);
                setChanged();
                return FlushResult.BLOCKED;
            }
        }
        if (changed) setChanged();
        return outputBuffer.isEmpty() ? FlushResult.EMPTY : FlushResult.PROGRESS;
    }

    private long bufferedItemCount() {
        long count = 0;
        for (ItemStack stack : outputBuffer) count += stack.getCount();
        return count;
    }

    private static int clampLong(long value) {
        return (int) Mth.clamp(value, 0L, Integer.MAX_VALUE);
    }

    public void dropContents(ServerLevel level) {
        while(!pendingDrops.isEmpty())Block.popResource(level,worldPosition,pendingDrops.removeFirst());
        if(!matrix.getItem(0).isEmpty())Block.popResource(level,worldPosition,matrix.removeItemNoUpdate(0));
        for (ItemStack stack : outputBuffer) Block.popResource(level, worldPosition, stack.copy());
        outputBuffer.clear();
        for (int slot = 0; slot < upgrades.getContainerSize(); slot++) {
            ItemStack stack = upgrades.removeItemNoUpdate(slot);
            if (!stack.isEmpty()) Block.popResource(level, worldPosition, stack);
        }
        setChanged();
    }

    private void setStatus(FabricatorStatus next) {
        if (status == next) return;
        status = next;
        setChanged();
    }

    private void sync() {
        setChanged();
        if (level != null) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override public Component getDisplayName() {
        return Component.translatable("block.recursivecraft.loot_fabricator");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return new LootFabricatorMenu(containerId, inventory, this);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        pendingDrops.clear();for(var value:tag.getList("pending_drops",Tag.TAG_COMPOUND))ItemStack.parse(registries,value).filter(s->!s.isEmpty()).ifPresent(pendingDrops::add);
        queuedMode=tag.contains("queued_mode")?tag.getBoolean("queued_mode"):null;
        queuedLootKey=tag.contains("queued_loot")?tag.getString("queued_loot"):null;
        queuedStructure=tag.contains("queued_structure")?dev.recursivecraft.schematic.InferenceProgram.load(tag.getCompound("queued_structure")):null;
        structureMode=tag.getBoolean("structure_mode");matrixPaid=tag.getBoolean("matrix_paid");
        structure=tag.contains("inference_program")?dev.recursivecraft.schematic.InferenceProgram.load(tag.getCompound("inference_program")):null;
        pendingStructure=tag.contains("pending_structure")?dev.recursivecraft.schematic.InferenceProgram.load(tag.getCompound("pending_structure")):null;
        materialCursor=tag.getInt("material_cursor");materialDone=tag.getLong("material_done");chestCursor=tag.getInt("chest_cursor");
        loadContainer(tag,"matrix",matrix,registries);
        visualIcon=ItemStack.parseOptional(registries,tag.getCompound("visual_icon"));if(visualIcon.isEmpty())visualIcon=net.minecraft.world.item.Items.CHEST.getDefaultInstance();
        pendingLoot = ResourceLocation.tryParse(tag.getString("pending_loot"));
        pendingRolls = pendingLoot == null ? 0 : Mth.clamp(tag.getInt("pending_rolls"), 0, 16);
        pendingLuck = Mth.clamp(tag.getInt("pending_luck"), 0, 4);
        pendingAttempts = Mth.clamp(tag.getInt("pending_attempts"), 1, 9);
        if (tag.hasUUID("owner")) owner = tag.getUUID("owner");
        if (tag.contains("network_dimension", Tag.TAG_STRING)
                && tag.contains("network_position", Tag.TAG_LONG)) {
            ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("network_dimension"));
            if (dimension != null) networkAnchor = GlobalPos.of(
                    ResourceKey.create(Registries.DIMENSION, dimension),
                    BlockPos.of(tag.getLong("network_position")));
        }
        selectedLootKey = tag.getString("selected_loot");
        running = tag.getBoolean("running");
        outputAdjacent = tag.getBoolean("output_adjacent");
        cycleProgress = Math.max(0, tag.getInt("cycle_progress"));
        completedRolls = tag.getLong("completed_rolls");
        status = FabricatorStatus.values()[Mth.clamp(
                tag.getInt("status"), 0, FabricatorStatus.values().length - 1)];
        lastEnergySource = EnergySource.values()[Mth.clamp(
                tag.getInt("last_energy_source"), 0, EnergySource.values().length - 1)];
        lastFeUsed = tag.getInt("last_fe_used");
        lastAeUsed = tag.getInt("last_ae_used");
        energy.setEnergy(tag.getInt("energy"));
        if(!tag.getBoolean("tiered_upgrade_cards"))TieredUpgradeCards.loadLegacy(tag,"upgrades",upgrades,registries,true);
        else loadContainer(tag, "upgrades", upgrades, registries);
        outputBuffer.clear();
        ListTag buffer = tag.getList("output_buffer", Tag.TAG_COMPOUND);
        for (int index = 0; index < buffer.size() && index < MAX_BUFFER_STACKS; index++) {
            ItemStack.parse(registries, buffer.getCompound(index)).ifPresent(stack -> {
                if (!stack.isEmpty()) outputBuffer.add(stack);
            });
        }
        invalidateNetworkCache();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        var drops=new ListTag();for(var stack:pendingDrops)drops.add(stack.save(registries));tag.put("pending_drops",drops);
        tag.putBoolean("structure_mode",structureMode);tag.putBoolean("matrix_paid",matrixPaid);
        if(structure!=null)tag.put("inference_program",structure.save());
        if(pendingStructure!=null)tag.put("pending_structure",pendingStructure.save());
        if(queuedStructure!=null)tag.put("queued_structure",queuedStructure.save());
        if(queuedMode!=null)tag.putBoolean("queued_mode",queuedMode);
        if(queuedLootKey!=null)tag.putString("queued_loot",queuedLootKey);
        tag.putInt("material_cursor",materialCursor);tag.putLong("material_done",materialDone);tag.putInt("chest_cursor",chestCursor);
        saveContainer(tag,"matrix",matrix,registries);if(!visualIcon.isEmpty())tag.put("visual_icon",visualIcon.save(registries));
        if (pendingLoot != null) tag.putString("pending_loot", pendingLoot.toString());
        tag.putInt("pending_rolls", pendingRolls);
        tag.putInt("pending_luck", pendingLuck);
        tag.putInt("pending_attempts", pendingAttempts);
        if (owner != null) tag.putUUID("owner", owner);
        if (networkAnchor != null) {
            tag.putString("network_dimension", networkAnchor.dimension().location().toString());
            tag.putLong("network_position", networkAnchor.pos().asLong());
        }
        tag.putString("selected_loot", selectedLootKey);
        tag.putBoolean("running", running);
        tag.putBoolean("output_adjacent", outputAdjacent);
        tag.putInt("cycle_progress", cycleProgress);
        tag.putLong("completed_rolls", completedRolls);
        tag.putInt("status", status.ordinal());
        tag.putInt("last_energy_source", lastEnergySource.ordinal());
        tag.putInt("last_fe_used", lastFeUsed);
        tag.putInt("last_ae_used", lastAeUsed);
        tag.putInt("energy", energy.getEnergyStored());
        saveContainer(tag, "upgrades", upgrades, registries);
        tag.putBoolean("tiered_upgrade_cards",true);
        ListTag buffer = new ListTag();
        for (ItemStack stack : outputBuffer) buffer.add(stack.save(registries));
        tag.put("output_buffer", buffer);
    }

    private static void loadContainer(
            CompoundTag parent, String key, SimpleContainer container,
            HolderLookup.Provider registries) {
        container.clearContent();
        ListTag list = parent.getList(key, Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++) {
            CompoundTag entry = list.getCompound(index);
            int slot = entry.getInt("slot");
            if (slot < 0 || slot >= container.getContainerSize()) continue;
            ItemStack.parse(registries, entry.getCompound("stack"))
                    .ifPresent(stack -> container.setItem(slot, stack));
        }
    }

    private static void saveContainer(
            CompoundTag parent, String key, SimpleContainer container,
            HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty()) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt("slot", slot);
            entry.put("stack", stack.save(registries));
            list.add(entry);
        }
        parent.put(key, list);
    }

    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        var tag=new CompoundTag();tag.putBoolean("running",running);tag.putBoolean("structure",structureMode);
        if(!visualIcon.isEmpty())tag.put("icon",visualIcon.save(registries));
        if(structure!=null){
            var mesh=structure.preview().copy();
            mesh.remove("block_counts");mesh.remove("containers");
            tag.put("preview",mesh);
        }
        return tag;
    }
    @Override public void handleUpdateTag(CompoundTag tag,HolderLookup.Provider registries) {
        visualRunning=tag.getBoolean("running");structureMode=tag.getBoolean("structure");
        var preview=tag.getCompound("preview");if(!preview.equals(visualPreview)){visualPreview=preview.copy();visualRevision++;}
        visualIcon=ItemStack.parseOptional(registries,tag.getCompound("icon"));
    }
    @Override public void onDataPacket(net.minecraft.network.Connection connection,ClientboundBlockEntityDataPacket packet,HolderLookup.Provider registries){handleUpdateTag(packet.getTag(),registries);}
    @Nullable @Override public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public enum FabricatorStatus {
        UNBOUND, IDLE, NO_SELECTION, PAUSED_NETWORK, PAUSED_POWER,
        PAUSED_STORAGE, RUNNING, INVALID_TABLE, PAUSED_MATRIX
    }
    public enum EnergySource { NONE, FE, AE, HYBRID }
    private enum FlushResult { EMPTY, PROGRESS, BLOCKED }

    private final class FabricatorEnergyStorage implements IEnergyStorage {
        private int stored;
        @Override public int receiveEnergy(int maxReceive, boolean simulate) {
            int accepted = Math.min(Math.max(0, maxReceive), energyCapacity() - stored);
            if (!simulate && accepted > 0) {
                stored += accepted;
                LootFabricatorBlockEntity.this.setChanged();
            }
            if (!simulate && accepted > 0) dev.recursivecraft.runtime.AePowerTelemetry.feInput(LootFabricatorBlockEntity.this, accepted);
            return accepted;
        }
        @Override public int extractEnergy(int maxExtract, boolean simulate) { return 0; }
        @Override public int getEnergyStored() { return stored; }
        @Override public int getMaxEnergyStored() { return energyCapacity(); }
        @Override public boolean canExtract() { return false; }
        @Override public boolean canReceive() { return true; }
        void consume(int amount) { stored = Math.max(0, stored - amount); }
        void setEnergy(int amount) { stored = Mth.clamp(amount, 0, energyCapacity()); }
    }
}
