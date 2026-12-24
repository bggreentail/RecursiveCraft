package dev.recursivecraft.runtime;

import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.integration.ae2.ExperienceFluidCompat;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.fml.ModList;

/** Low-budget server tick effects for passive linker upgrades. */
public final class NetworkLinkerUpgradeService {
    private static final int FLUID_RADIUS = 5;
    private static final int FLUID_DIAMETER = FLUID_RADIUS * 2 + 1;
    private static final int FLUID_VOLUME = FLUID_DIAMETER * FLUID_DIAMETER * FLUID_DIAMETER;
    private static final int FLUID_DRAIN_PER_TICK = FluidVisitOrder.VOLUME;
    private static long fluidDeadline;
    private static int fluidScansRemaining;
    private static int fluidChangesRemaining;
    private static int firstPlayer;
    private static final java.util.Map<NetworkLinkerUpgradeData, FluidVisitOrder> FLUID_CURSORS = new java.util.WeakHashMap<>();
    private static final java.util.Map<net.minecraft.world.item.crafting.RecipeManager,
            java.util.Map<CraftResource, net.minecraft.world.item.crafting.RecipeHolder<net.minecraft.world.item.crafting.SmeltingRecipe>>>
            SMELTING_RECIPES = new java.util.WeakHashMap<>();

    private NetworkLinkerUpgradeService() { }

    public static void onServerTick(ServerTickEvent.Post event) {
        fluidScansRemaining = 512;
        fluidChangesRemaining = FluidVisitOrder.VOLUME * 4;
        // Start the fluid budget at its first actual use, not before other upgrades run.
        fluidDeadline=0L;
        FluidDrainGuard.clean();
        var players = event.getServer().getPlayerList().getPlayers();
        if (players.isEmpty()) return;
        firstPlayer = Math.floorMod(firstPlayer + 1, players.size());
        for (int i = 0; i < players.size(); i++) tick(players.get((firstPlayer + i) % players.size()));
    }

    static void tick(ServerPlayer player) {
        FeedingService.tick(player);
        PowerChargeService.tick(player);
        var processed = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<NetworkLinkerUpgradeData, Boolean>());
        for (NetworkLinkerAccess.Handle handle : NetworkLinkerAccess.all(player)) {
            ItemStack linker = handle.stack();
            NetworkLinkerUpgradeData data = NetworkLinkerUpgradeRuntime.get(player, linker);
            if (!processed.add(data)) continue;
            if (data.transfers().frozen()) continue;
            boolean detector=data.has(NetworkLinkerUpgradeData.Upgrade.DETECTOR)
                    && dev.recursivecraft.content.DetectorSettings.enabled(linker) && (player.tickCount+player.getId())%20==0;
            if (!detector && !data.passiveWorkDue(player.tickCount + player.getId())) continue;
            var network = dev.recursivecraft.integration.ae2.MachineNetworkCache.resolve(player.server, linker).orElse(null);
            if (network == null || !AeNetworkLink.canAccess(player, network.grid())) continue;
            if(detector)ItemDetectorService.tickTerminal(player,linker,network.grid());
            if (data.has(NetworkLinkerUpgradeData.Upgrade.EXPERIENCE) && (player.tickCount + player.getId()) % 20 == 0)
                maintainExperience(player, network.grid(), data);
            if (data.pendingFluidAmount() > 0 || data.has(NetworkLinkerUpgradeData.Upgrade.FLUID) && data.fluidEnabled()) {
                String pendingBefore = data.pendingFluid();
                long amountBefore = data.pendingFluidAmount();
                if (data.pendingFluidAmount() > 0) flushPendingFluid(player, network.grid(), data, handle);
                if (!data.transfers().frozen() && data.pendingFluidAmount() == 0 && data.has(NetworkLinkerUpgradeData.Upgrade.FLUID) && data.fluidEnabled())
                    absorbFluid(player, network.grid(), data, handle);
                // Only exceptional storage remainders touch the held stack; ordinary pickup has no NBT churn.
                if (amountBefore != data.pendingFluidAmount() || !pendingBefore.equals(data.pendingFluid()))
                    NetworkLinkerUpgradeRuntime.save(player, handle, data);
            }
            if (data.transfers().frozen()) { UpgradeAssetTransfers.notice(player); continue; }
            if (data.has(NetworkLinkerUpgradeData.Upgrade.MAGNET) && data.magnetEnabled()
                    && (player.tickCount + player.getId()) % data.magnetInterval() == 0) {
                magnet(player, network.grid(), data);
            }
            if (data.has(NetworkLinkerUpgradeData.Upgrade.FEEDING) && (data.feedEnabled() || data.feedBuffEnabled())
                    && (player.tickCount + player.getId()) % 20 == 0) {
                FeedingService.autoFeed(player, network.grid(), data);
            }
            if (data.has(NetworkLinkerUpgradeData.Upgrade.SMELTING) && data.hasSmeltingWork()) {
                // Commit actual stock/fuel/output transactions; pure progress stays in live state.
                if(smelt(player, network.grid(), data, handle))
                    NetworkLinkerUpgradeRuntime.save(player,handle,data);
            }
            if (data.has(NetworkLinkerUpgradeData.Upgrade.LIGHTING)) TerminalLightingService.tick(player, network.grid(), data);
        }
    }

    private static void maintainExperience(ServerPlayer player, appeng.api.networking.IGrid grid,
                                           NetworkLinkerUpgradeData data) {
        ExperienceFluidCompat.normalizePlayerPoints(player);
        long keep = ExperienceMath.pointsForLevel(data.xpLevel());
        long current = ExperienceFluidCompat.currentPlayerPoints(player);
        if (current > keep) {
            if (!ExperienceFluidCompat.hasCompatibleFluid()) return;
            long accepted = ExperienceFluidCompat.insertPoints(
                    grid, current - keep, false, IActionSource.ofPlayer(player));
            if (accepted > 0) player.giveExperiencePoints(
                    -(int) Math.min(Integer.MAX_VALUE, accepted));
        } else if (current < keep) {
            long extracted = ExperienceFluidCompat.extractPoints(
                    grid, keep - current, IActionSource.ofPlayer(player));
            if (extracted > 0) player.giveExperiencePoints(
                    (int) Math.min(Integer.MAX_VALUE, extracted));
        }
        ExperienceFluidCompat.normalizePlayerPoints(player);
    }

    private static void absorbFluid(ServerPlayer player, appeng.api.networking.IGrid grid,
                                    NetworkLinkerUpgradeData data, NetworkLinkerAccess.Handle handle) {
        CraftResource selected = CraftResource.parse(data.fluidFilter());
        if (selected != null && selected.kind() == CraftResource.Kind.CHEMICAL
                && ModList.get().isLoaded("mekanism") && ModList.get().isLoaded("appmek")) {
            absorbChemicalFromNearbyTank(player, grid, selected, data, handle);
            return;
        }
        if (fluidDeadline==0L) fluidDeadline=System.nanoTime()+1_500_000L;
        var visits=FLUID_CURSORS.computeIfAbsent(data,ignored->new FluidVisitOrder(FLUID_RADIUS));
        visits.center(player.blockPosition(),player.level().dimension());
        FluidDrainGuard.refresh(data,player,FLUID_RADIUS);
        int drained = 0;
        int batch = visits.remainingInBatch();
        for (int step = 0; step < batch && drained < FLUID_DRAIN_PER_TICK
                && fluidScansRemaining > 0 && fluidChangesRemaining > 0 && System.nanoTime()<fluidDeadline; step++) {
            fluidScansRemaining--;
            BlockPos pos=visits.next();
            if (!player.serverLevel().hasChunkAt(pos)) continue;
            FluidState state = player.serverLevel().getFluidState(pos);
            if (state.isEmpty()) continue;
            Fluid fluid = state.getType() instanceof net.minecraft.world.level.material.FlowingFluid flowing
                    ? flowing.getSource() : state.getType();
            CraftResource resource = CraftResource.fluid(fluid);
            if (!data.fluidFilter().isBlank() && !resource.equals(selected)) continue;
            var blockState = player.serverLevel().getBlockState(pos);
            var waterlogged = net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED;
            boolean logged = blockState.hasProperty(waterlogged) && blockState.getValue(waterlogged);
            if (!(blockState.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) && !logged) continue;
            if (!player.serverLevel().mayInteract(player,pos) || !player.mayBuild()) continue;
            var event = new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(player.serverLevel(),pos,blockState,player);
            if (net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event).isCanceled()) continue;
            // Flowing cells carry no independently collectible volume; credit sources only.
            long amount = state.isSource() ? 1000L : 0L;
            AEFluidKey key = AEFluidKey.of(fluid);
            long accepted = AeStorageAccess.insertUnpowered(
                    grid, key, amount, true, IActionSource.ofPlayer(player));
            if (accepted < amount) continue;
            var pickup = FluidPickup.collect(amount,
                    () -> player.serverLevel().setBlock(pos, logged ? blockState.setValue(waterlogged,false)
                            : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
                            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS),
                    value -> AeStorageAccess.insertUnpowered(grid, key, value, false, IActionSource.ofPlayer(player)));
            if (pickup.removed()) {
                FluidDrainGuard.drained(data,pos);
                visits.drained(pos);
                // Quiet updates prevent drained neighbours regenerating between budget slices.
                data.setPendingFluid(resource.wire(), pickup.remaining());
                drained++;
                fluidChangesRemaining--;
                if (data.pendingFluidAmount() > 0) return;
            }
        }
    }

    private static void flushPendingFluid(ServerPlayer player, appeng.api.networking.IGrid grid,
                                          NetworkLinkerUpgradeData data, NetworkLinkerAccess.Handle handle) {
        var resource = CraftResource.parse(data.pendingFluid());
        if (resource == null || resource.kind() != CraftResource.Kind.FLUID && resource.kind() != CraftResource.Kind.CHEMICAL) return;
        var key = AeStorageAccess.key(resource, player.registryAccess());
        if (key == null) return;
        UpgradeAssetTransfers.transfer(data.transfers(), "pending_return", resource.wire(), data.pendingFluidAmount(),
                AeNetworkLink.read(handle.stack()).map(Object::toString).orElse(""),
                amount -> AeStorageAccess.insertUnpowered(grid, key, amount, false, IActionSource.ofPlayer(player)),
                actual -> data.setPendingFluid(data.pendingFluid(), data.pendingFluidAmount() - actual),
                () -> NetworkLinkerUpgradeRuntime.save(player, handle, data));
    }

    /** Chemicals have no world block state, so their nearby representation is a Mekanism tank/capability. */
    private static void absorbChemicalFromNearbyTank(ServerPlayer player, appeng.api.networking.IGrid grid,
                                                     CraftResource selected, NetworkLinkerUpgradeData data,
                                                     NetworkLinkerAccess.Handle handle) {
        int phase = (int) ((player.level().getGameTime() + player.getId() * 13L) % FLUID_VOLUME);
        for (int step = 0; step < 8; step++) {
            int index = (phase + step) % FLUID_VOLUME;
            BlockPos pos = player.blockPosition().offset(index % FLUID_DIAMETER - FLUID_RADIUS,
                    index / FLUID_DIAMETER % FLUID_DIAMETER - FLUID_RADIUS,
                    index / (FLUID_DIAMETER * FLUID_DIAMETER) - FLUID_RADIUS);
            if (!player.serverLevel().hasChunkAt(pos)) continue;
            long available = MekanismMachineAccess.snapshotResources(player.serverLevel(), pos)
                    .getOrDefault(selected, 0L);
            var key = AeStorageAccess.key(selected, player.registryAccess());
            if (available <= 0 || key == null) continue;
            long request = Math.min(available, 1_000L);
            long accepted = AeStorageAccess.insertUnpowered(grid, key, request, true, IActionSource.ofPlayer(player));
            if (accepted <= 0) continue;
            long extracted = UpgradeAssetTransfers.extract(() -> MekanismMachineAccess.canPlayerExtract(player, pos),
                    data.transfers(), "chemical_extract", selected.wire(), accepted,
                    player.level().dimension().location() + "@" + pos.asLong(),
                    amount -> MekanismMachineAccess.extract(player.serverLevel(), pos, selected, amount, false),
                    actual -> data.setPendingFluid(selected.wire(), actual),
                    () -> NetworkLinkerUpgradeRuntime.save(player, handle, data));
            if (extracted > 0) flushPendingFluid(player, grid, data, handle);
            return;
        }
    }

    private static void magnet(ServerPlayer player, appeng.api.networking.IGrid grid,
                               NetworkLinkerUpgradeData data) {
        int radius = data.magnetRadius();
        AABB box = player.getBoundingBox().inflate(radius);
        List<ItemEntity> entities = player.serverLevel().getEntitiesOfClass(ItemEntity.class, box,
                entity -> entity.isAlive() && !entity.getItem().isEmpty()
                        && !WorldInteractionExecutor.isProtectedItem(entity));
        int xpVisited=0;
        for (var orb:player.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.ExperienceOrb.class,box,
                entity -> entity.isAlive())) {
            if(xpVisited++>=32)break;
            if(insideDemagnetizedRegion(player,orb.blockPosition(),data))continue;
            orb.setPos(player.getX(),player.getY()+.25,player.getZ());
            // Vanilla pickup preserves merged-orb counts, Mending and experience hooks.
            orb.playerTouch(player);
        }
        int processed = 0;
        for (ItemEntity entity : entities) {
            if (processed++ >= 48) break;
            if (insideDemagnetizedRegion(player, entity.blockPosition(), data)) continue;
            ItemStack stack = entity.getItem();
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (!data.acceptsMagnet(CraftResource.item(stack).wire(),id.toString())) continue;
            if (!data.magnetNbt() && stack.has(net.minecraft.core.component.DataComponents.CUSTOM_DATA)) continue;
            if (!data.magnetToAe()) {
                entity.setNoPickUpDelay();
                entity.setPos(player.getX(), player.getY() + 0.5D, player.getZ());
                continue;
            }
            AEItemKey key = AEItemKey.of(stack);
            if (key == null) continue;
            long inserted = AeStorageAccess.insertUnpowered(
                    grid, key, stack.getCount(), false, IActionSource.ofPlayer(player));
            if (inserted <= 0) continue;
            stack.shrink((int) inserted);
            if (stack.isEmpty()) entity.discard();
            else entity.setItem(stack);
        }
    }

    private static boolean insideDemagnetizedRegion(ServerPlayer player, BlockPos position,
                                                     NetworkLinkerUpgradeData data) {
        return data.insideDemag(player.level().dimension().location().toString(),position);
    }

    private static boolean smelt(ServerPlayer player, appeng.api.networking.IGrid grid,
                                 NetworkLinkerUpgradeData data, NetworkLinkerAccess.Handle handle) {
        double speed = 1;
        for (String wire : data.smeltHeat()) {
            var resource=CraftResource.parse(wire);
            if(resource!=null&&resource.kind()==CraftResource.Kind.ITEM)
                speed+=dev.recursivecraft.content.SmeltingHeat.bonus(resource.itemStack(player.registryAccess()),player.level());
        }
        boolean changed = false;
        if (data.smeltSend()) {
            for (var buffered : data.smeltOutputs().entrySet()) {
                CraftResource resource = CraftResource.parse(buffered.getKey());
                var key = AeStorageAccess.key(resource, player.registryAccess());
                if (key == null) continue;
                long capacity = AeStorageAccess.insertUnpowered(grid, key, buffered.getValue(), true, IActionSource.ofPlayer(player));
                if (capacity <= 0) continue;
                long inserted = UpgradeAssetTransfers.transfer(data.transfers(), "smelt_output_return", buffered.getKey(),
                        Math.min(capacity, buffered.getValue()), AeNetworkLink.read(handle.stack()).map(Object::toString).orElse(""),
                        amount -> AeStorageAccess.insertUnpowered(grid, key, amount, false, IActionSource.ofPlayer(player)),
                        actual -> data.removeSmeltOutput(buffered.getKey(), actual),
                        () -> NetworkLinkerUpgradeRuntime.save(player, handle, data));
                if (inserted < 0) { UpgradeAssetTransfers.notice(player); return true; }
                changed |= inserted > 0;
            }
        }
        for (int slot = 0; slot < NetworkLinkerUpgradeData.SMELT_SLOT_COUNT; slot++) {
            int stored = data.smeltInputCount(slot);
            if (stored <= 0 && (!data.smeltRefill() || (player.tickCount + player.getId()) % 20 != 0)) continue;
            CraftResource input = CraftResource.parse(data.smeltInput(slot));
            if (input == null || input.kind() != CraftResource.Kind.ITEM) continue;
            ItemStack inputStack = input.itemStack(player.registryAccess());
            var manager = player.serverLevel().getRecipeManager();
            var recipes = SMELTING_RECIPES.computeIfAbsent(manager, ignored -> new java.util.HashMap<>());
            var recipe = recipes.get(input);
            if (recipe == null) {
                recipe = manager.getRecipeFor(RecipeType.SMELTING,
                        new SingleRecipeInput(inputStack), player.serverLevel()).orElse(null);
                if (recipe != null && recipe.value().getClass() == net.minecraft.world.item.crafting.SmeltingRecipe.class) {
                    if (recipes.size() >= 1024) recipes.clear();
                    recipes.put(input, recipe);
                }
            }
            if (recipe == null) continue;
            ItemStack output = recipe.value().getResultItem(player.registryAccess()).copy();
            if (output.isEmpty()) continue;
            CraftResource outputResource = CraftResource.item(output);
            var inputKey = AeStorageAccess.key(input, player.registryAccess());
            var outputKey = AeStorageAccess.key(outputResource, player.registryAccess());
            if (inputKey == null || outputKey == null) continue;
            int topped=dev.recursivecraft.content.SmeltingRefill.fill(stored,inputStack.getMaxStackSize(),data.smeltRefill(),
                    amount->(int)AeStorageAccess.extractUnpowered(grid,inputKey,amount,false,IActionSource.ofPlayer(player)));
            if(topped!=stored){stored=topped;data.setSmeltInputCount(slot,stored);changed=true;}
            if (stored <= 0) continue;
            int cookingTime = Math.max(1, recipe.value().getCookingTime());
            int workStored=stored;
            if(data.smeltSend()) {
                long capacity=AeStorageAccess.insertUnpowered(grid,outputKey,(long)Math.min(stored,64)*output.getCount(),true,
                        IActionSource.ofPlayer(player));
                workStored=(int)Math.min(stored,capacity/output.getCount());
                if(workStored<=0)continue;
            }
            double requested=dev.recursivecraft.content.SmeltingFuelBudget.work(speed,workStored,cookingTime,
                    data.smeltProgress(slot)+data.smeltFraction(slot));
            var fuel=SmeltingFuelService.consume(player,grid,data,requested);
            changed|=fuel.purchased();
            double paid=fuel.work();
            if(paid<=0)continue;
            double advance=paid+data.smeltFraction(slot);
            int whole=(int)Math.floor(advance+1e-9);
            long progress = (long)data.smeltProgress(slot) + whole;
            if (progress < cookingTime) {
                data.setSmeltProgress(slot, (int)progress);
                data.setSmeltFraction(slot,advance-whole);
                continue;
            }
            int completed=(int)Math.min(Math.min(stored,64),progress/cookingTime);
            if(data.smeltSend()) {
                long capacity=AeStorageAccess.insertUnpowered(grid,outputKey,(long)completed*output.getCount(),true,IActionSource.ofPlayer(player));
                completed=(int)Math.min(completed,capacity/output.getCount());
            }
            if(completed<=0)continue;
            long produced=(long)completed*output.getCount();
            if (data.smeltSend()) {
                long inserted=AeStorageAccess.insertUnpowered(grid, outputKey, produced, false,
                        IActionSource.ofPlayer(player));
                if(inserted<produced)data.addSmeltOutput(outputResource.wire(),produced-inserted);
            } else data.addSmeltOutput(outputResource.wire(), produced);
            int remaining = stored - completed;
            // Refill in the same transaction so a stocked recipe never flashes an empty lane.
            remaining=dev.recursivecraft.content.SmeltingRefill.fill(remaining,inputStack.getMaxStackSize(),data.smeltRefill(),
                    amount->(int)AeStorageAccess.extractUnpowered(grid,inputKey,amount,false,IActionSource.ofPlayer(player)));
            data.setSmeltInputCount(slot, remaining);
            // A blocked output or per-tick work cap must not bank unbounded future smelts.
            data.setSmeltProgress(slot, (int)Math.min(cookingTime-1L,Math.max(0, progress - (long)completed*cookingTime)));
            data.setSmeltFraction(slot,advance-whole);
            if (remaining <= 0 && !data.smeltRefill()) data.clearSmeltInput(slot);
            int experience=dev.recursivecraft.content.SmeltingExperience.points(completed,recipe.value().getExperience(),player.getRandom().nextDouble());
            if(experience>0)player.giveExperiencePoints(experience);
            changed = true;
        }
        return changed;
    }

    public static double heatBonus(CraftResource resource) {
        if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return 0;
        return dev.recursivecraft.content.SmeltingHeat.bonus(BuiltInRegistries.ITEM.get(resource.id()).getDefaultInstance());
    }
    public static double heatBonus(CraftResource resource, net.minecraft.world.level.Level level) {
        if (resource == null || resource.kind() != CraftResource.Kind.ITEM || level == null) return heatBonus(resource);
        return dev.recursivecraft.content.SmeltingHeat.bonus(resource.itemStack(level.registryAccess()),level);
    }
}
