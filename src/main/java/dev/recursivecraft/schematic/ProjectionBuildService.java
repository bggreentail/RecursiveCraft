package dev.recursivecraft.schematic;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.network.ProjectionPayloads;
import dev.recursivecraft.config.RecursiveCraftConfig;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.data.ProjectionHistorySavedData;
import dev.recursivecraft.data.ProjectionTaskSavedData;
import dev.recursivecraft.runtime.MachineRefunds;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Atomic AE material reservation plus ordered, animated schematic placement jobs. */
public final class ProjectionBuildService {
    private static final int ANIMATION_TICKS = 6;
    private static final int QUIET_PLACEMENT_FLAGS =
            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final List<Job> JOBS = new ArrayList<>();
    private static final List<UndoJob> UNDO_JOBS = new ArrayList<>();
    private static final Set<UUID> DEBUG_PLAYERS = new HashSet<>();
    private static MinecraftServer taskServer;
    private static final org.slf4j.Logger LOGGER=org.slf4j.LoggerFactory.getLogger(ProjectionBuildService.class);

    private ProjectionBuildService() {
    }

    /** Reserves available materials and queues only blocks that can actually be paid for. */
    public static BuildSummary enqueue(
            ServerLevel level, ServerPlayer player, BlockPos anchor,
            Schematic schematic, IGrid grid) {
        return enqueue(level, player, anchor, schematic, grid, "蓝图", false);
    }

    public static BuildSummary enqueue(
            ServerLevel level, ServerPlayer player, BlockPos anchor,
            Schematic schematic, IGrid grid, String name, boolean free) {
        return enqueue(level,player,anchor,schematic,grid,name,free,ProjectionPlacementPolicy.LEGACY);
    }
    public static BuildSummary enqueue(ServerLevel level, ServerPlayer player, BlockPos anchor,
            Schematic schematic, IGrid grid, String name, boolean free, ProjectionPlacementPolicy policy) {
        ensureTasks(player.server);
        boolean debug = isDebug(player);
        Map<Item, Long> reserved = debug || free ? Map.of() : reserveAvailable(player, schematic, grid);
        Map<Item, Long> remaining = new HashMap<>(reserved);
        boolean queued=false;
        try {
        Map<BlockPos, CompoundTag> blockEntities = new HashMap<>();
        for (Schematic.BlockEntity entry : schematic.blockEntities()) {
            blockEntities.put(entry.pos(), entry.nbt());
        }
        List<Placement> placements = new ArrayList<>();
        int placed = 0;
        int cleared = 0;
        int skipped = 0;
        // Stable build order: bottom to top, then row by row, left to right on X.
        for (int y = 0; y < schematic.height(); y++) {
            for (int z = 0; z < schematic.length(); z++) {
                for (int x = 0; x < schematic.width(); x++) {
                    BlockState state = schematic.palette().get(schematic.blockAt(x, y, z));
                    BlockPos relative = new BlockPos(x, y, z);
                    if (state.is(Blocks.STRUCTURE_VOID) || state.is(ModContent.PROJECTION_AIR.get())) {
                        skipped++;
                        continue;
                    }
                    BlockPos targetPos=anchor.offset(relative);
                    if (!level.hasChunkAt(targetPos) || level.isOutsideBuildHeight(targetPos)) { skipped++; continue; }
                    BlockState current=level.getBlockState(targetPos);
                    if (!policy.allows(current.isAir(),state.isAir()) || current==state && !blockEntities.containsKey(relative)) {
                        skipped++; continue;
                    }
                    if (state.isAir()) {
                        // Air is meaningful blueprint data: it clears the corresponding
                        // world cell and never costs an AE material.
                        BlockPos target = anchor.offset(relative);
                        if (!level.getBlockState(target).isAir()) {
                            placements.add(new Placement(target, state, null));
                            cleared++;
                        }
                        continue;
                    }
                    if (!debug && !free) {
                        Item item = state.getBlock().asItem();
                        if (new ItemStack(item).isEmpty()) {
                            skipped++;
                            continue;
                        }
                        long available = remaining.getOrDefault(item, 0L);
                        if (available <= 0) {
                            skipped++;
                            continue;
                        }
                        remaining.put(item, available - 1);
                    }
                    placements.add(new Placement(anchor.offset(relative), state, blockEntities.get(relative)));
                    placed++;
                }
            }
        }
        if (!placements.isEmpty()) {
            ProjectionHistorySavedData.get(player.server).clearRedo(player.getUUID());
            addJob(new Job(level, player.getUUID(), grid, debug, !debug && !free, placements, placed, cleared,
                    name, anchor, policy));
            queued=true;
            sendProgress(player);
        }
        // Reservation covers the blueprint; return everything excluded by the replacement policy.
        if (!debug && !free) remaining.forEach((item,amount)->refundUnused(player,grid,item,amount));
        return new BuildSummary(placed, cleared, skipped, debug);
        } catch(RuntimeException failure) {
            if(!queued)reserved.forEach((item,amount)->refundUnused(player,grid,item,amount));
            throw failure;
        }
    }

    private static void refundUnused(ServerPlayer player,IGrid grid,Item item,long amount) {
        if(amount<=0)return;
        long left=amount;
        while(left>0) { var stack=new ItemStack(item,(int)Math.min(left,item.getDefaultMaxStackSize()));
            MachineRefunds.projectionReturn(player,stack);left-=stack.getCount(); }
    }

    public static void setDebug(ServerPlayer player, boolean enabled) {
        if (enabled) DEBUG_PLAYERS.add(player.getUUID());
        else DEBUG_PLAYERS.remove(player.getUUID());
    }

    public static boolean isDebug(ServerPlayer player) {
        return DEBUG_PLAYERS.contains(player.getUUID());
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        ensureTasks(event.getServer());
        java.util.Set<ServerPlayer> owners=new java.util.HashSet<>();
        for(Job job:JOBS){var player=job.level.getServer().getPlayerList().getPlayer(job.owner);if(player!=null)owners.add(player);}
        for(UndoJob job:UNDO_JOBS){var player=job.level.getServer().getPlayerList().getPlayer(job.owner);if(player!=null)owners.add(player);}
        Iterator<Job> iterator = JOBS.iterator();
        while (iterator.hasNext()) {
            Job job = iterator.next();
            try {
                if (job.tick()) { ProjectionTaskSavedData.get(job.level.getServer()).remove(job.historyId);iterator.remove(); }
            } catch (RuntimeException error) {
                if(job.stopping && job.stopCursor>=job.placements.size()) {
                    if(!job.wireInitializations.isEmpty())job.wireInitializations.removeFirst();
                    else if(job.neighbourCursor<job.placements.size())job.neighbourCursor++;
                }
                job.stopping=true;
                if(!job.changes.isEmpty())job.persistHistory();
                job.message("投影搭建中止，正在返还剩余材料：" + error.getMessage(), false);
            }
        }
        Iterator<UndoJob> undoIterator = UNDO_JOBS.iterator();
        while (undoIterator.hasNext()) {
            UndoJob job = undoIterator.next();
            try {
                if (job.tick()) { ProjectionTaskSavedData.get(job.level.getServer()).remove(job.entry.id());undoIterator.remove(); }
            } catch (RuntimeException error) {
                job.interrupt();
                job.message("撤销中断，正在保存未完成部分：" + error.getMessage(), false);
            }
        }
        ProjectionTaskSavedData.get(event.getServer()).checkpoint();
        for(var player:owners)if(player.level().getGameTime()%5==0
                ||JOBS.stream().noneMatch(j->j.owner.equals(player.getUUID()))
                &&UNDO_JOBS.stream().noneMatch(j->j.owner.equals(player.getUUID())))sendProgress(player);
    }

    public static boolean busy(ServerPlayer player) {
        ensureTasks(player.server);
        return JOBS.stream().anyMatch(j->j.owner.equals(player.getUUID()))
                || UNDO_JOBS.stream().anyMatch(j->j.owner.equals(player.getUUID()));
    }

    /** A cut is an air placement with a durable before-image, sharing normal undo. */
    public static void enqueueCut(ServerPlayer player,BlockPos a,BlockPos b,IGrid grid,String name) {
        ensureTasks(player.server);
        var level=player.serverLevel();
        List<Placement> placements=new ArrayList<>();
        Map<BlockPos,ProjectionHistorySavedData.Change> expected=new HashMap<>();
        for(BlockPos cursor:BlockPos.betweenClosed(a,b)) {
            BlockPos pos=cursor.immutable();var state=level.getBlockState(pos);
            if(state.isAir())continue;
            var entity=level.getBlockEntity(pos);
            var nbt=entity==null?null:entity.saveWithFullMetadata(level.registryAccess());
            placements.add(new Placement(pos,Blocks.AIR.defaultBlockState(),null));
            expected.put(pos,new ProjectionHistorySavedData.Change(pos,state,nbt,Blocks.AIR.defaultBlockState()));
        }
        if(placements.isEmpty())return;
        var job=new Job(level,player.getUUID(),grid,false,false,placements,0,placements.size(),
                "剪切 · "+name,a,ProjectionPlacementPolicy.LEGACY);
        job.cutting=true;job.cutExpected.putAll(expected);
        for(var pos:expected.keySet())job.cutEntities.put(pos,level.getBlockEntity(pos));
        ProjectionHistorySavedData.get(player.server).clearRedo(player.getUUID());
        addJob(job);sendProgress(player);
    }

    public static boolean enqueueUndo(ServerPlayer player, UUID historyId, IGrid grid) {
        if (busy(player)) return false;
        ProjectionHistorySavedData data = ProjectionHistorySavedData.get(player.server);
        ProjectionHistorySavedData.Entry entry = historyId == null
                ? data.latest(player.getUUID()) : data.find(player.getUUID(), historyId);
        if (entry == null) return false;
        if(UNDO_JOBS.stream().anyMatch(job->job.owner.equals(player.getUUID())&&job.entry.id().equals(entry.id())))return false;
        ServerLevel level = player.server.getLevel(entry.dimension());
        if (level == null) return false;
        addUndo(new UndoJob(level, player.getUUID(), grid, entry));
        sendProgress(player);
        return true;
    }

    /** Null means queued; otherwise leave the redo record intact and explain why. */
    public static String enqueueRedo(ServerPlayer player,IGrid grid) {
        ensureTasks(player.server);
        UUID owner=player.getUUID();
        if(UNDO_JOBS.stream().anyMatch(job->job.owner.equals(owner))||JOBS.stream().anyMatch(job->job.owner.equals(owner)))
            return "请等待当前建造或撤回完成";
        var data=ProjectionHistorySavedData.get(player.server);var entry=data.redo(owner);
        if(entry==null)return "没有可重建的撤回记录";
        var level=player.server.getLevel(entry.dimension());if(level==null)return "原建筑维度不可用";
        for(var change:entry.changes())if(!level.hasChunkAt(change.position())||!redoMatches(level,change))
            return "原位置未加载或已被修改，暂不能重建";
        boolean debug=isDebug(player);Map<Item,Long> required=new HashMap<>(),reserved=new HashMap<>();
        for(var change:entry.changes()) {
            Item item=change.after().getBlock().asItem();
            if(item!=net.minecraft.world.item.Items.AIR)required.merge(item,1L,Long::sum);
        }
        if(!debug) {
            if(grid==null&&!required.isEmpty())return "请连接有建筑材料的 AE 网络";
            for(var material:required.entrySet())if(AeStorageAccess.extract(grid,AEItemKey.of(material.getKey()),material.getValue(),true,player)<material.getValue())
                return "AE 中的重建材料不足";
            try {
                for(var material:required.entrySet()) {
                    long extracted=AeStorageAccess.extract(grid,AEItemKey.of(material.getKey()),material.getValue(),false,player);
                    reserved.put(material.getKey(),extracted);
                    if(extracted<material.getValue()) {
                        reserved.forEach((item,count)->refundUnused(player,grid,item,count));return "AE 中的重建材料不足";
                    }
                }
            } catch(RuntimeException error) {
                reserved.forEach((item,count)->refundUnused(player,grid,item,count));return "AE 网络暂时无法提供重建材料";
            }
        }
        List<Placement> placements=entry.changes().stream().sorted(java.util.Comparator
                .comparingInt((ProjectionHistorySavedData.Change change)->change.position().getY())
                .thenComparingInt(change->change.position().getZ()).thenComparingInt(change->change.position().getX()))
                .map(change->new Placement(change.position(),change.after(),change.afterBlockEntity())).toList();
        int cleared=(int)placements.stream().filter(p->p.state().isAir()).count();
        Job job=new Job(level,owner,grid,debug,!debug,placements,placements.size()-cleared,cleared,
                entry.name(),entry.anchor(),ProjectionPlacementPolicy.LEGACY);
        job.redoSource=entry;for(var change:entry.changes())job.redoExpected.put(change.position(),change);
        addJob(job);sendProgress(player);return null;
    }

    private static boolean redoMatches(ServerLevel level,ProjectionHistorySavedData.Change change) {
        if(change==null)return false;
        if(!ProjectionUndoPolicy.matches(level.getBlockState(change.position()),change.before()))return false;
        BlockEntity entity=level.getBlockEntity(change.position());
        CompoundTag nbt=entity==null?null:entity.saveWithFullMetadata(level.registryAccess());
        return java.util.Objects.equals(nbt,change.beforeBlockEntity());
    }

    private static void sendProgress(ServerPlayer player) {
        var jobs=JOBS.stream().filter(job->job.owner.equals(player.getUUID())).toList();
        var undos=UNDO_JOBS.stream().filter(job->job.owner.equals(player.getUUID())).toList();
        long total=0,done=0;
        // Placement and neighbour settlement are both real work. Previously the
        // entire second pass was hidden behind a client-side 99% clamp.
        for(var job:jobs){total+=2L*job.placements.size();done+=Math.min(job.placements.size(),job.changes.size()+job.dependencySkipped)+job.neighbourCursor;}
        for(var job:undos){total+=3L*job.changes.size();done+=job.cursor-job.pending.size()+job.fluidCleanupCursor+job.neighbourCursor+2L*job.conflicts;}
        String name=undos.isEmpty()?"建造中 · "+(jobs.size()==1?jobs.getFirst().name:jobs.size()+" 个投影")
                :jobs.isEmpty()?"撤回中 · "+(undos.size()==1?undos.getFirst().entry.name():undos.size()+" 个投影")
                :"建造 / 撤回中 · "+(jobs.size()+undos.size())+" 个投影";
        if(undos.stream().anyMatch(job->job.storageBlocked))name="撤回暂停 · 等待容器物品可提取";
        if(jobs.stream().anyMatch(job->job.cutting))name="剪切中";
        PacketDistributor.sendToPlayer(player,new ProjectionPayloads.BuildProgress(name,Math.min(done,total),total,!jobs.isEmpty()||!undos.isEmpty()));
    }

    private static Map<Item, Long> reserveAvailable(
            ServerPlayer player, Schematic schematic, IGrid grid) {
        if (grid == null) return Map.of();
        Map<Item, Long> stock = AeStorageAccess.snapshotItems(grid);
        Map<Item, Long> reserved = new HashMap<>();
        try {
        for (Map.Entry<Item, Long> entry : schematic.materials().entrySet()) {
            ItemStack stack = new ItemStack(entry.getKey());
            AEItemKey key = AEItemKey.of(stack);
            if (key == null) continue;
            long amount = Math.min(entry.getValue(), stock.getOrDefault(entry.getKey(), 0L));
            if (amount <= 0) continue;
            long extracted = AeStorageAccess.extract(grid, key, amount, false, player);
            if (extracted > 0) reserved.put(entry.getKey(), extracted);
        }
        } catch(RuntimeException failure) {
            reserved.forEach((item,amount)->refundUnused(player,grid,item,amount));
            throw failure;
        }
        return Map.copyOf(reserved);
    }

    public record BuildSummary(int placed, int cleared, int skipped, boolean debug) {
    }

    private record Placement(BlockPos pos, BlockState state, CompoundTag blockEntity) {
        Placement {
            pos = pos.immutable();
            blockEntity = blockEntity == null ? null : blockEntity.copy();
        }
    }

    private record Pending(Placement placement, int dueTick) {
    }

    private static void addJob(Job job) {
        JOBS.add(job);ProjectionTaskSavedData.get(job.level.getServer()).track(job.historyId,job::snapshot);
    }
    private static void addUndo(UndoJob job) {
        UNDO_JOBS.add(job);ProjectionTaskSavedData.get(job.level.getServer()).track(job.entry.id(),job::snapshot);
    }
    private static void ensureTasks(MinecraftServer server) {
        if(taskServer==server)return;
        JOBS.clear();UNDO_JOBS.clear();taskServer=server;
        var data=ProjectionTaskSavedData.get(server);
        for(var saved:data.recovered().values()) {
            try {
            var level=server.getLevel(ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(saved.getString("dimension"))));
            // Leave an unavailable dimension in durable storage, rather than losing its materials.
            if(level==null)continue;
            if(saved.getBoolean("undo"))addUndo(UndoJob.load(level,saved));
            else addJob(Job.load(level,saved));
            } catch(RuntimeException invalid) {
                LOGGER.error("Cannot resume projection task {}; retained its saved checkpoint",saved.getUUID("id"),invalid);
            }
        }
    }
    private static CompoundTag placementTag(Placement placement) {
        CompoundTag tag=new CompoundTag();tag.putLong("pos",placement.pos().asLong());
        tag.put("state",NbtUtils.writeBlockState(placement.state()));
        if(placement.blockEntity()!=null)tag.put("entity",placement.blockEntity().copy());
        return tag;
    }
    private static Placement readPlacement(ServerLevel level,CompoundTag tag) {
        return new Placement(BlockPos.of(tag.getLong("pos")),NbtUtils.readBlockState(level.registryAccess()
                .lookupOrThrow(Registries.BLOCK),tag.getCompound("state")),tag.contains("entity")?tag.getCompound("entity"):null);
    }
    private static ListTag placementList(java.util.Collection<Placement> placements) {
        ListTag list=new ListTag();placements.forEach(p->list.add(placementTag(p)));return list;
    }
    private static List<Placement> readPlacements(ServerLevel level,ListTag tags) {
        List<Placement> placements=new ArrayList<>();for(int i=0;i<tags.size();i++)placements.add(readPlacement(level,tags.getCompound(i)));return placements;
    }
    private static ListTag changeList(java.util.Collection<ProjectionHistorySavedData.Change> changes) {
        ListTag list=new ListTag();changes.forEach(c->list.add(c.save()));return list;
    }
    private static List<ProjectionHistorySavedData.Change> readChanges(ServerLevel level,ListTag tags) {
        List<ProjectionHistorySavedData.Change> changes=new ArrayList<>();
        for(int i=0;i<tags.size();i++)changes.add(ProjectionHistorySavedData.Change.load(tags.getCompound(i),level.registryAccess()));return changes;
    }
    private static void returnStack(ServerLevel level,UUID owner,BlockPos origin,ItemStack stack) {
        MachineRefunds.projectionReturn(level.getServer(),owner,GlobalPos.of(level.dimension(),origin),stack);
    }

    private static final class Job {
        private final ServerLevel level;
        private final UUID owner;
        private final IGrid grid;
        private final boolean debug;
        private final boolean materialPaid;
        private final List<Placement> placements;
        private final int placedBlocks;
        private final int clearedCells;
        private final ArrayDeque<Pending> pending = new ArrayDeque<>();
        private final List<Placement> deferred = new ArrayList<>();
        private final ArrayDeque<Placement> wires = new ArrayDeque<>();
        private final ArrayDeque<BlockPos> wireInitializations = new ArrayDeque<>();
        private int cursor;
        private int tick;
        private int dependencySkipped;
        private final String name;
        private final BlockPos anchor;
        private final ProjectionPlacementPolicy policy;
        private final List<ProjectionHistorySavedData.Change> changes = new ArrayList<>();
        private boolean cutting;
        private UUID historyId=UUID.randomUUID();
        private long createdAt=System.currentTimeMillis();
        private boolean stopping;
        private int stopCursor;
        private boolean recoveredTask;
        private final Set<BlockPos> settled=new HashSet<>();
        private final Map<BlockPos,ProjectionHistorySavedData.Change> expected=new HashMap<>();
        private final Map<BlockPos,ProjectionHistorySavedData.Change> cutExpected=new HashMap<>();
        private final Map<BlockPos,BlockEntity> cutEntities=new HashMap<>();
        private ProjectionHistorySavedData.Entry redoSource;
        private final Map<BlockPos,ProjectionHistorySavedData.Change> redoExpected=new HashMap<>();

        private Job(ServerLevel level, UUID owner, IGrid grid, boolean debug, boolean materialPaid, List<Placement> placements,
                int placedBlocks, int clearedCells, String name, BlockPos anchor, ProjectionPlacementPolicy policy) {
            this(level,owner,grid,debug,materialPaid,placements,placedBlocks,clearedCells,name,anchor,policy,true);
        }
        private Job(ServerLevel level, UUID owner, IGrid grid, boolean debug, boolean materialPaid, List<Placement> placements,
                int placedBlocks, int clearedCells, String name, BlockPos anchor, ProjectionPlacementPolicy policy,boolean captureExpected) {
            this.level = level;
            this.owner = owner;
            this.grid = grid;
            this.debug = debug;
            this.materialPaid = materialPaid;
            this.placements = List.copyOf(placements);
            this.placedBlocks = placedBlocks;
            this.clearedCells = clearedCells;
            this.name = name;
            this.anchor = anchor.immutable();
            this.policy = policy;
            if(captureExpected)for(var placement:placements)if(level.hasChunkAt(placement.pos())) {
                var existing=level.getBlockEntity(placement.pos());
                expected.put(placement.pos(),new ProjectionHistorySavedData.Change(placement.pos(),
                        level.getBlockState(placement.pos()),existing==null?null:existing.saveWithFullMetadata(level.registryAccess()),placement.state()));
            }
        }

        private boolean tick() {
            if(stopping)return stop();
            if(level.getServer().getPlayerList().getPlayer(owner)==null)return false;
            tick++;
            while (!pending.isEmpty() && pending.peekFirst().dueTick() <= tick) {
                if(!level.hasChunkAt(pending.peekFirst().placement().pos()))return false;
                place(pending.peekFirst().placement());pending.removeFirst();
            }
            int started = 0;
            int startsPerTick = RecursiveCraftConfig.PROJECTION_BLOCKS_PER_TICK.get();
            while (cursor < placements.size() && started++ < startsPerTick) {
                Placement placement = placements.get(cursor);
                if(!level.hasChunkAt(placement.pos()))return false;
                cursor++;
                broadcastAnimation(placement);
                pending.addLast(new Pending(placement, tick + ANIMATION_TICKS));
            }
            if (cursor < placements.size() || !pending.isEmpty()) return false;
            if (!deferredFinished) {
                if (!placeDeferred()) return false;
                deferredFinished = true;
            }
            if (!placeWires()) return false;
            if (!finishNeighbourUpdates()) return false;
            if(redoSource!=null)finishRedo();
            if (!changes.isEmpty()) {
                ProjectionHistorySavedData.get(level.getServer()).add(
                        new ProjectionHistorySavedData.Entry(historyId, owner, name,
                                level.dimension(), anchor, createdAt, changes));
            }
            long actualCleared = changes.stream().filter(change -> change.after().isAir()).count();
            long actualPlaced = changes.size() - actualCleared;
            String cleared = actualCleared > 0 ? "，清除 " + actualCleared + " 格" : "";
            String skipped = dependencySkipped > 0
                    ? "，因状态变化或缺少支撑跳过 " + dependencySkipped + " 个" : "";
            String recovery="";
            if(cutting) {
                var player=level.getServer().getPlayerList().getPlayer(owner);
                long waiting=player==null?0:dev.recursivecraft.runtime.MachineRefunds.projectionPending(player);
                recovery=waiting>0?"；"+waiting+" 件回收物等待 AE 接收":"；回收物已存入 AE";
            }
            message((cutting?"剪切完成：":"投影搭建完成：") + actualPlaced
                    + " 个方块" + cleared + skipped + recovery, true);
            return true;
        }

        private void persistHistory() {
            ProjectionHistorySavedData.get(level.getServer()).add(new ProjectionHistorySavedData.Entry(
                    historyId,owner,name,level.dimension(),anchor,createdAt,changes));
        }

        private CompoundTag snapshot() {
            CompoundTag tag=new CompoundTag();
            tag.putUUID("id",historyId);tag.putUUID("owner",owner);tag.putString("dimension",level.dimension().location().toString());
            tag.putString("name",name);tag.putLong("anchor",anchor.asLong());tag.putLong("created",createdAt);
            tag.putBoolean("debug",debug);tag.putBoolean("paid",materialPaid);tag.putBoolean("cutting",cutting);
            tag.putBoolean("replace_blocks",policy.replaceBlocks());tag.putBoolean("replace_air",policy.replaceAir());
            tag.put("placements",placementList(placements));tag.putInt("placed",placedBlocks);tag.putInt("cleared",clearedCells);
            tag.putInt("cursor",cursor);tag.putInt("tick",tick);tag.putInt("skipped",dependencySkipped);
            ListTag wait=new ListTag();pending.forEach(p->{var t=placementTag(p.placement());t.putInt("due",p.dueTick());wait.add(t);});tag.put("pending",wait);
            tag.put("deferred",placementList(deferred));tag.put("wires",placementList(wires));
            tag.putLongArray("wire_init",wireInitializations.stream().mapToLong(BlockPos::asLong).toArray());
            tag.put("changes",changeList(changes));tag.put("expected",changeList(expected.values()));tag.put("cut_expected",changeList(cutExpected.values()));
            tag.putLongArray("settled",settled.stream().mapToLong(BlockPos::asLong).toArray());
            tag.putBoolean("stopping",stopping);tag.putInt("stop_cursor",stopCursor);
            tag.putInt("deferred_cursor",deferredCursor);tag.putBoolean("deferred_progressed",deferredProgressed);
            tag.putBoolean("refund_deferred",refundDeferred);tag.putBoolean("deferred_finished",deferredFinished);tag.putInt("neighbour",neighbourCursor);
            if(redoSource!=null)tag.put("redo",redoSource.save());
            return tag;
        }

        private static Job load(ServerLevel level,CompoundTag tag) {
            var job=new Job(level,tag.getUUID("owner"),null,tag.getBoolean("debug"),tag.getBoolean("paid"),
                    readPlacements(level,tag.getList("placements",Tag.TAG_COMPOUND)),tag.getInt("placed"),tag.getInt("cleared"),
                    tag.getString("name"),BlockPos.of(tag.getLong("anchor")),new ProjectionPlacementPolicy(tag.getBoolean("replace_blocks"),tag.getBoolean("replace_air")),false);
            job.historyId=tag.getUUID("id");job.createdAt=tag.getLong("created");job.cutting=tag.getBoolean("cutting");job.recoveredTask=true;
            job.cursor=tag.getInt("cursor");job.tick=tag.getInt("tick");job.dependencySkipped=tag.getInt("skipped");
            var pending=tag.getList("pending",Tag.TAG_COMPOUND);
            for(int i=0;i<pending.size();i++){var t=pending.getCompound(i);job.pending.add(new Pending(readPlacement(level,t),t.getInt("due")));}
            job.deferred.addAll(readPlacements(level,tag.getList("deferred",Tag.TAG_COMPOUND)));
            job.wires.addAll(readPlacements(level,tag.getList("wires",Tag.TAG_COMPOUND)));
            for(long pos:tag.getLongArray("wire_init"))job.wireInitializations.add(BlockPos.of(pos));
            job.changes.addAll(readChanges(level,tag.getList("changes",Tag.TAG_COMPOUND)));
            job.expected.clear();readChanges(level,tag.getList("expected",Tag.TAG_COMPOUND)).forEach(c->job.expected.put(c.position(),c));
            readChanges(level,tag.getList("cut_expected",Tag.TAG_COMPOUND)).forEach(c->job.cutExpected.put(c.position(),c));
            for(long pos:tag.getLongArray("settled"))job.settled.add(BlockPos.of(pos));
            job.stopping=tag.getBoolean("stopping");job.stopCursor=tag.getInt("stop_cursor");
            job.deferredCursor=tag.getInt("deferred_cursor");job.deferredProgressed=tag.getBoolean("deferred_progressed");
            job.refundDeferred=tag.getBoolean("refund_deferred");job.deferredFinished=tag.getBoolean("deferred_finished");job.neighbourCursor=tag.getInt("neighbour");
            if(tag.contains("redo")){job.redoSource=ProjectionHistorySavedData.Entry.load(tag.getCompound("redo"),level.registryAccess());job.redoSource.changes().forEach(c->job.redoExpected.put(c.position(),c));}
            return job;
        }

        private boolean stop() {
            int budget=32;
            while(stopCursor<placements.size() && budget-->0) {
                var placement=placements.get(stopCursor);
                if(!settled.contains(placement.pos()) && materialPaid && !placement.state().isAir())refundMaterial(placement);
                stopCursor++;
            }
            if(stopCursor<placements.size())return false;
            wires.clear();deferred.clear();pending.clear();
            if(!placeWires() || !finishNeighbourUpdates())return false;
            if(!changes.isEmpty())persistHistory();
            if(redoSource!=null)finishRedo();
            message("投影任务已停止，已建部分可撤销，剩余材料已返还或等待 AE 接收",false);
            return true;
        }

        private void finishRedo() {
            var history=ProjectionHistorySavedData.get(level.getServer());var current=history.redo(owner);
            if(current==null || !current.id().equals(redoSource.id()))return;
            Set<BlockPos> completed=new HashSet<>();changes.forEach(change->completed.add(change.position()));
            var remaining=redoSource.changes().stream().filter(change->!completed.contains(change.position())).toList();
            if(remaining.isEmpty())history.clearRedo(owner);
            else history.setRedo(new ProjectionHistorySavedData.Entry(current.id(),owner,current.name(),current.dimension(),current.anchor(),current.createdAt(),remaining));
        }

        private void broadcastAnimation(Placement placement) {
            if (placement.state().isAir()) return;
            ProjectionPayloads.Animation payload = new ProjectionPayloads.Animation(
                    placement.pos().asLong(), BlockStateParser.serialize(placement.state()),
                    ANIMATION_TICKS, false);
            double range = 192.0 * 192.0;
            for (ServerPlayer viewer : level.players()) {
                if (viewer.distanceToSqr(placement.pos().getCenter()) <= range) {
                    PacketDistributor.sendToPlayer(viewer, payload);
                }
            }
        }

        private void place(Placement placement) {
            if (!level.hasChunkAt(placement.pos())) { placeNow(placement); return; }
            // Wires must follow ALL supports, including deferred rails/attachments.
            if (placement.state().getBlock() instanceof RedStoneWireBlock) {
                wires.addLast(placement);
                return;
            }
            if (!placement.state().isAir()
                    && (placement.state().getBlock() instanceof BaseRailBlock
                    || !placement.state().canSurvive(level, placement.pos()))) {
                deferred.add(placement);
                return;
            }
            placeNow(placement);
        }

        private void placeNow(Placement placement) {
            if(settled.contains(placement.pos()))return;
            // Do not notify neighbours until every support block exists. Immediate
            // updates make redstone dust, torches, repeaters and wall attachments
            // validate against a half-built schematic and pop off as item drops.
            if (!level.hasChunkAt(placement.pos()) || !policy.allows(level.getBlockState(placement.pos()).isAir(),placement.state().isAir())
                    ||redoSource!=null&&!redoMatches(level,redoExpected.get(placement.pos()))
                    ||recoveredTask&&!cutting&&!redoMatches(level,expected.get(placement.pos()))) {
                dependencySkipped++; if(materialPaid && !placement.state().isAir())refundMaterial(placement); return;
            }
            BlockState before = level.getBlockState(placement.pos());
            CompoundTag beforeBlockEntity = null;
            BlockEntity existing = level.getBlockEntity(placement.pos());
            if (existing != null) beforeBlockEntity = existing.saveWithFullMetadata(level.registryAccess());
            if (before == placement.state() && placement.blockEntity() == null) {
                dependencySkipped++;
                if (materialPaid && !placement.state().isAir()) refundMaterial(placement);
                return;
            }
            if (cutting) {
                var player=level.getServer().getPlayerList().getPlayer(owner);
                var expected=cutExpected.get(placement.pos());
                if(player==null || !level.mayInteract(player,placement.pos()) || !player.mayBuild()
                        || !ProjectionUndoPolicy.matches(before,expected.before())
                        || (!recoveredTask && existing!=cutEntities.get(placement.pos()))
                        || (recoveredTask && !java.util.Objects.equals(beforeBlockEntity,expected.beforeBlockEntity()))
                        || net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level,placement.pos(),before,player)).isCanceled()) {
                    dependencySkipped++;return;
                }
                boolean packed=ProjectionDeviceRecovery.needsPacking(level,placement.pos());
                List<ItemStack> recovered=packed?ProjectionDeviceRecovery.capture(level,placement.pos(),player):List.of();
                if(!packed && !ProjectionInventoryRecovery.recoverForCut(level,placement.pos(),player)) {
                    dependencySkipped++;return;
                }
                if(!packed) recovered=ProjectionDeviceRecovery.silkDrops(level,placement.pos(),player);
                // Remove the drained/packed BE before setBlock so onRemove cannot spill it again.
                level.removeBlockEntity(placement.pos());
                level.setBlock(placement.pos(),placement.state(),QUIET_PLACEMENT_FLAGS);
                changes.add(new ProjectionHistorySavedData.Change(placement.pos(),before,beforeBlockEntity,placement.state()));
                settled.add(placement.pos());
                // Cut returns never use the air-replacement drop toggle or spawn item entities.
                // Resolve the live network after removal; it may have just lost its storage/anchor.
                for(var stack:recovered)dev.recursivecraft.runtime.MachineRefunds.projectionReturn(player,stack);
                return;
            }
            if (placement.state().isAir()) dropClearedBlock(placement.pos());
            boolean wire = placement.state().getBlock() instanceof RedStoneWireBlock;
            boolean written;
            try {
                written = wire
                        ? ProjectionWirePlacement.write(() -> level.setBlock(placement.pos(), placement.state(), QUIET_PLACEMENT_FLAGS))
                        : level.setBlock(placement.pos(), placement.state(), QUIET_PLACEMENT_FLAGS);
            } catch(RuntimeException failure) {
                var actual=level.getBlockState(placement.pos());
                if(ProjectionUndoPolicy.matches(actual,placement.state())) {
                    changes.add(new ProjectionHistorySavedData.Change(placement.pos(),before,beforeBlockEntity,actual));
                    settled.add(placement.pos());
                    if(wire)wireInitializations.addLast(placement.pos());
                }
                throw failure;
            }
            if (!written && before != placement.state()) {
                dependencySkipped++;
                if (materialPaid && !placement.state().isAir()) refundMaterial(placement);
                return;
            }
            if (wire) wireInitializations.addLast(placement.pos());
            changes.add(new ProjectionHistorySavedData.Change(
                    placement.pos(), before, beforeBlockEntity, placement.state()));
            settled.add(placement.pos());
            if (placement.blockEntity() == null) return;
            CompoundTag nbt = placement.blockEntity().copy();
            nbt.putInt("x", placement.pos().getX());
            nbt.putInt("y", placement.pos().getY());
            nbt.putInt("z", placement.pos().getZ());
            BlockEntity blockEntity = BlockEntity.loadStatic(
                    placement.pos(), placement.state(), nbt, level.registryAccess());
            if (blockEntity != null) level.setBlockEntity(blockEntity);
        }

        private int deferredCursor;
        private boolean deferredProgressed;
        private boolean refundDeferred;
        private boolean deferredFinished;
        private int neighbourCursor;

        private boolean placeWires() {
            int budget = Math.min(32, RecursiveCraftConfig.PROJECTION_BLOCKS_PER_TICK.get());
            while (!wires.isEmpty() && budget-- > 0) {
                Placement placement = wires.peekFirst();
                if(!level.hasChunkAt(placement.pos()))return false;
                if (!level.hasChunkAt(placement.pos()) || !placement.state().canSurvive(level, placement.pos())) {
                    dependencySkipped++;
                    if (materialPaid) refundMaterial(placement);
                } else placeNow(placement);
                wires.removeFirst();
            }
            if (!wires.isEmpty()) return false;
            // Quiet setBlock flags do NOT suppress RedStoneWireBlock.onPlace.
            // Replay it only after the entire wire network and its supports exist.
            while (!wireInitializations.isEmpty() && budget-- > 0) {
                BlockPos pos = wireInitializations.peekFirst();
                if (!level.hasChunkAt(pos)) return false;
                BlockState state = level.getBlockState(pos);
                if (state.getBlock() instanceof RedStoneWireBlock)
                    state.onPlace(level, pos, Blocks.AIR.defaultBlockState(), false);
                wireInitializations.removeFirst();
            }
            return wireInitializations.isEmpty();
        }

        private boolean placeDeferred() {
            int budget = Math.min(32, RecursiveCraftConfig.PROJECTION_BLOCKS_PER_TICK.get());
            while (!deferred.isEmpty() && budget-- > 0) {
                if (refundDeferred) {
                    Placement placement = deferred.removeLast();
                    dependencySkipped++;
                    if (materialPaid) refundMaterial(placement);
                    continue;
                }
                Placement placement = deferred.get(deferredCursor);
                if(!level.hasChunkAt(placement.pos()))return false;
                if (!level.hasChunkAt(placement.pos()) || placement.state().canSurvive(level, placement.pos())) {
                    placeNow(placement);
                    deferred.remove(deferredCursor);
                    deferredProgressed = true;
                } else deferredCursor++;
                if (deferredCursor >= deferred.size()) {
                    deferredCursor = 0;
                    refundDeferred = !deferredProgressed;
                    deferredProgressed = false;
                }
            }
            return deferred.isEmpty();
        }

        private void dropClearedBlock(BlockPos pos) {
            BlockState oldState = level.getBlockState(pos);
            if (oldState.isAir()) return;
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
            List<ItemStack> drops = Block.getDrops(
                    oldState, level, pos, level.getBlockEntity(pos), player, ItemStack.EMPTY);
            if (drops.isEmpty()) {
                ItemStack fallback = new ItemStack(oldState.getBlock().asItem());
                if (!fallback.isEmpty()) drops = List.of(fallback);
            }
            for (ItemStack drop : drops) routeDrop(pos, drop, player);
        }

        private void refundMaterial(Placement placement) {
            if(settled.contains(placement.pos()))return;
            ItemStack stack = new ItemStack(placement.state().getBlock().asItem());
            if (!stack.isEmpty())returnStack(level,owner,placement.pos(),stack);
            settled.add(placement.pos());
        }

        private void routeDrop(BlockPos pos, ItemStack stack, ServerPlayer player) {
            if (stack.isEmpty()) return;
            if(RecursiveCraftConfig.AIR_REPLACEMENT_DROPS_TO_AE.get()) {
                returnStack(level,owner,pos,stack);return;
            }
            Block.popResource(level, pos, stack.copy());
        }

        private boolean finishNeighbourUpdates() {
            // Once the complete volume (including air) is present, update shapes and
            // circuits in deterministic blueprint order. Valid redstone now sees all
            // of its supports before it receives its first neighbour notification.
            int stop = Math.min(placements.size(), neighbourCursor + Math.min(512, Math.max(32, RecursiveCraftConfig.PROJECTION_BLOCKS_PER_TICK.get())));
            long deadline=System.nanoTime()+2_000_000L;
            while (neighbourCursor < stop) {
                Placement placement = placements.get(neighbourCursor);
                if (!level.hasChunkAt(placement.pos())) return false;
                BlockState state = level.getBlockState(placement.pos());
                state.updateNeighbourShapes(level, placement.pos(),
                        Block.UPDATE_ALL | Block.UPDATE_SUPPRESS_DROPS);
                level.blockUpdated(placement.pos(), state.getBlock());
                neighbourCursor++;
                if(System.nanoTime()>=deadline)break;
            }
            return neighbourCursor >= placements.size();
        }

        private void message(String text, boolean success) {
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
            if (player != null) {
                PacketDistributor.sendToPlayer(player, new ProjectionPayloads.Result(success, text));
            }
        }
    }

    private static final class UndoJob {
        private final ServerLevel level;
        private final UUID owner;
        private final ProjectionHistorySavedData.Entry entry;
        private final List<ProjectionHistorySavedData.Change> changes;
        private final ArrayDeque<UndoPending> pending=new ArrayDeque<>();
        private final ArrayDeque<ProjectionHistorySavedData.Change> restores=new ArrayDeque<>();
        private final List<ProjectionHistorySavedData.Change> deferred=new ArrayList<>();
        private final ArrayDeque<ProjectionHistorySavedData.Change> wires=new ArrayDeque<>();
        private final ArrayDeque<BlockPos> wireInitializations=new ArrayDeque<>();
        private final Map<BlockPos,ProjectionHistorySavedData.Change> removed=new HashMap<>();
        private final List<ProjectionHistorySavedData.Change> restored=new ArrayList<>();
        private int cursor,tick,conflicts,fluidCleanupCursor,neighbourCursor,deferredCursor;
        private boolean restoring,deferredProgressed,deferredFinished,storageBlocked,interrupted;

        UndoJob(ServerLevel level,UUID owner,IGrid grid,ProjectionHistorySavedData.Entry entry) {
            this.level=level;this.owner=owner;this.entry=entry;
            var reversed=new ArrayList<>(entry.changes());java.util.Collections.reverse(reversed);changes=List.copyOf(reversed);
            changes.stream().filter(ProjectionHistorySavedData.Change::evacuated).forEach(c->removed.put(c.position(),c));
        }

        private void interrupt() {
            interrupted=true;
            // Keep the failed cell in history while allowing other already removed cells to restore.
            if(!restoring)return;
            if(!restores.isEmpty())restores.removeFirst();
            else if(!deferred.isEmpty()) {deferred.remove(Math.min(deferredCursor,deferred.size()-1));deferredCursor=0;}
            else if(!wires.isEmpty())wires.removeFirst();
            else if(!wireInitializations.isEmpty())wireInitializations.removeFirst();
            else if(fluidCleanupCursor<restored.size())fluidCleanupCursor++;
            else if(neighbourCursor<restored.size())neighbourCursor++;
        }

        boolean tick() {
            var player=level.getServer().getPlayerList().getPlayer(owner);
            if(player==null)return false;
            tick++;storageBlocked=false;
            int budget=Math.max(1,RecursiveCraftConfig.PROJECTION_BLOCKS_PER_TICK.get());
            if(interrupted)cursor=changes.size();
            while(cursor<changes.size() && budget-->0) {
                var change=changes.get(cursor);
                if(!level.hasChunkAt(change.position())){cursor++;conflicts++;continue;}
                var current=level.getBlockState(change.position());
                if(change.evacuated()) {
                    if(!clearCell(current,change)){cursor++;conflicts++;continue;}
                } else {
                    if(!ProjectionUndoPolicy.matches(current,change.after()) || !level.mayInteract(player,change.position()) || !player.mayBuild()) {
                        cursor++;conflicts++;continue;
                    }
                    boolean packed=ProjectionDeviceRecovery.needsPacking(level,change.position());
                    var recovered=packed?ProjectionDeviceRecovery.capture(level,change.position(),player):List.<ItemStack>of();
                    var live=level.getBlockEntity(change.position());
                    var afterEntity=live==null?null:live.saveWithFullMetadata(level.registryAccess());
                    if(!packed && !ProjectionInventoryRecovery.recoverForCut(level,change.position(),player)) {
                        storageBlocked=true;return false;
                    }
                    if(!current.isAir()) {
                        broadcastReverse(change.position(),current);
                        level.removeBlockEntity(change.position());
                        if(!level.setBlock(change.position(),Blocks.AIR.defaultBlockState(),QUIET_PLACEMENT_FLAGS)) {
                            conflicts++;cursor++;continue;
                        }
                        if(packed)for(var stack:recovered)returnStack(level,owner,change.position(),stack);
                        else returnStack(level,owner,change.position(),new ItemStack(change.after().getBlock().asItem()));
                    }
                    change=new ProjectionHistorySavedData.Change(change.position(),change.before(),change.beforeBlockEntity(),
                            change.after(),afterEntity,true);
                    removed.put(change.position(),change);
                }
                pending.addLast(new UndoPending(change,tick+ANIMATION_TICKS));cursor++;
            }
            if(cursor<changes.size())return false;
            if(!restoring) {
                if(!pending.isEmpty() && pending.peekLast().dueTick()>tick)return false;
                pending.stream().map(UndoPending::change).sorted(java.util.Comparator
                        .comparingInt((ProjectionHistorySavedData.Change c)->c.position().getY())
                        .thenComparingInt(c->c.position().getZ()).thenComparingInt(c->c.position().getX())).forEach(restores::addLast);
                pending.clear();restoring=true;
            }
            budget=Math.max(1,RecursiveCraftConfig.PROJECTION_BLOCKS_PER_TICK.get());
            while(!restores.isEmpty() && budget-->0) {
                var c=restores.peekFirst();
                if(!level.hasChunkAt(c.position()))return false;
                if(c.before().getBlock() instanceof RedStoneWireBlock)wires.addLast(c);
                else if(!c.before().isAir() && (c.before().getBlock() instanceof BaseRailBlock || !c.before().canSurvive(level,c.position())))deferred.add(c);
                else restore(c);
                restores.removeFirst();
            }
            if(!restores.isEmpty())return false;
            budget=32;
            while(!deferredFinished && !deferred.isEmpty() && budget-->0) {
                var c=deferred.get(deferredCursor);
                if(!level.hasChunkAt(c.position()))return false;
                if(c.before().canSurvive(level,c.position())) {restore(c);deferred.remove(deferredCursor);deferredProgressed=true;}
                else deferredCursor++;
                if(deferredCursor>=deferred.size()) {
                    deferredCursor=0;
                    if(!deferredProgressed){conflicts+=deferred.size();deferred.clear();}
                    deferredProgressed=false;
                }
            }
            if(!deferred.isEmpty())return false;
            deferredFinished=true;budget=32;
            while(!wires.isEmpty() && budget-->0) {
                var c=wires.peekFirst();
                if(!level.hasChunkAt(c.position()))return false;
                if(c.before().canSurvive(level,c.position()))restore(c);else conflicts++;
                wires.removeFirst();
            }
            if(!wires.isEmpty())return false;
            while(!wireInitializations.isEmpty() && budget-->0) {
                var pos=wireInitializations.peekFirst();if(!level.hasChunkAt(pos))return false;
                var state=level.getBlockState(pos);
                if(state.getBlock() instanceof RedStoneWireBlock)state.onPlace(level,pos,Blocks.AIR.defaultBlockState(),false);
                wireInitializations.removeFirst();
            }
            if(!wireInitializations.isEmpty())return false;
            int stop=Math.min(restored.size(),fluidCleanupCursor+128);
            while(fluidCleanupCursor<stop) {
                var c=restored.get(fluidCleanupCursor);if(!level.hasChunkAt(c.position()))return false;
                var current=level.getBlockState(c.position());
                if(c.before().isAir() && current.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock
                        && current.getFluidState().getType().isSame(c.after().getFluidState().getType()))
                    level.setBlock(c.position(),c.before(),QUIET_PLACEMENT_FLAGS);
                else if(ProjectionUndoPolicy.matches(current,c.before()) && current.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED))
                    level.setBlock(c.position(),current.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED,
                            c.before().getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)),QUIET_PLACEMENT_FLAGS);
                fluidCleanupCursor++;
            }
            if(fluidCleanupCursor<restored.size())return false;
            stop=Math.min(restored.size(),neighbourCursor+128);
            while(neighbourCursor<stop) {
                var c=restored.get(neighbourCursor);if(!level.hasChunkAt(c.position()))return false;
                var state=level.getBlockState(c.position());
                state.updateNeighbourShapes(level,c.position(),Block.UPDATE_ALL|Block.UPDATE_SUPPRESS_DROPS);
                level.blockUpdated(c.position(),state.getBlock());
                for(var direction:net.minecraft.core.Direction.values()) {
                    var next=c.position().relative(direction);if(!level.hasChunkAt(next))continue;
                    var fluid=level.getFluidState(next);if(!fluid.isEmpty())level.scheduleTick(next,fluid.getType(),fluid.getType().getTickDelay(level));
                }
                neighbourCursor++;
            }
            if(neighbourCursor<restored.size())return false;
            Set<BlockPos> done=new HashSet<>();restored.forEach(c->done.add(c.position()));
            var remaining=changes.stream().filter(c->!done.contains(c.position())).map(c->removed.getOrDefault(c.position(),c)).toList();
            ProjectionHistorySavedData.get(level.getServer()).completeUndo(entry,restored,remaining);
            long waiting=MachineRefunds.projectionPending(player);
            message("已撤销建筑：“"+entry.name()+"”"+(remaining.isEmpty()?"":"；保留 "+remaining.size()+" 格未完成记录，可重试")
                    +(waiting>0?"；"+waiting+" 件回收物等待 AE 接收":"；回收物已存入 AE"),!interrupted);
            return true;
        }

        private static boolean clearCell(BlockState current,ProjectionHistorySavedData.Change c) {
            return current.isAir() || current.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock
                    && current.getFluidState().getType().isSame(c.after().getFluidState().getType());
        }
        private void restore(ProjectionHistorySavedData.Change c) {
            var player=level.getServer().getPlayerList().getPlayer(owner);
            if(player==null || !level.mayInteract(player,c.position()) || !player.mayBuild() || !clearCell(level.getBlockState(c.position()),c)) {conflicts++;return;}
            boolean wire=c.before().getBlock() instanceof RedStoneWireBlock;
            boolean written=wire?ProjectionWirePlacement.write(()->level.setBlock(c.position(),c.before(),QUIET_PLACEMENT_FLAGS))
                    :level.setBlock(c.position(),c.before(),QUIET_PLACEMENT_FLAGS);
            if(!written && !level.getBlockState(c.position()).equals(c.before())){conflicts++;return;}
            if(c.beforeBlockEntity()!=null) {
                var nbt=c.beforeBlockEntity().copy();nbt.putInt("x",c.position().getX());nbt.putInt("y",c.position().getY());nbt.putInt("z",c.position().getZ());
                var entity=BlockEntity.loadStatic(c.position(),c.before(),nbt,level.registryAccess());
                if(entity!=null)level.setBlockEntity(entity);
            }
            restored.add(c);
            if(wire)wireInitializations.addLast(c.position());
        }

        private CompoundTag snapshot() {
            CompoundTag tag=new CompoundTag();tag.putBoolean("undo",true);tag.putUUID("id",entry.id());tag.putUUID("owner",owner);
            tag.putString("dimension",level.dimension().location().toString());tag.put("entry",entry.save());
            tag.putInt("cursor",cursor);tag.putInt("tick",tick);tag.putInt("conflicts",conflicts);
            ListTag wait=new ListTag();pending.forEach(p->{var t=p.change().save();t.putInt("due",p.dueTick());wait.add(t);});tag.put("pending",wait);
            tag.put("restores",changeList(restores));tag.put("deferred",changeList(deferred));tag.put("wires",changeList(wires));
            tag.put("removed",changeList(removed.values()));tag.put("restored",changeList(restored));
            tag.putLongArray("wire_init",wireInitializations.stream().mapToLong(BlockPos::asLong).toArray());
            tag.putInt("fluid",fluidCleanupCursor);tag.putInt("neighbour",neighbourCursor);tag.putInt("deferred_cursor",deferredCursor);
            tag.putBoolean("restoring",restoring);tag.putBoolean("deferred_finished",deferredFinished);
            tag.putBoolean("deferred_progressed",deferredProgressed);tag.putBoolean("interrupted",interrupted);
            return tag;
        }
        private static UndoJob load(ServerLevel level,CompoundTag tag) {
            var job=new UndoJob(level,tag.getUUID("owner"),null,ProjectionHistorySavedData.Entry.load(tag.getCompound("entry"),level.registryAccess()));
            job.cursor=tag.getInt("cursor");job.tick=tag.getInt("tick");job.conflicts=tag.getInt("conflicts");
            var pending=tag.getList("pending",Tag.TAG_COMPOUND);
            for(int i=0;i<pending.size();i++){var t=pending.getCompound(i);job.pending.add(new UndoPending(ProjectionHistorySavedData.Change.load(t,level.registryAccess()),t.getInt("due")));}
            job.restores.addAll(readChanges(level,tag.getList("restores",Tag.TAG_COMPOUND)));
            job.deferred.addAll(readChanges(level,tag.getList("deferred",Tag.TAG_COMPOUND)));job.wires.addAll(readChanges(level,tag.getList("wires",Tag.TAG_COMPOUND)));
            readChanges(level,tag.getList("removed",Tag.TAG_COMPOUND)).forEach(c->job.removed.put(c.position(),c));
            job.restored.addAll(readChanges(level,tag.getList("restored",Tag.TAG_COMPOUND)));
            for(long pos:tag.getLongArray("wire_init"))job.wireInitializations.add(BlockPos.of(pos));
            job.fluidCleanupCursor=tag.getInt("fluid");job.neighbourCursor=tag.getInt("neighbour");job.deferredCursor=tag.getInt("deferred_cursor");
            job.restoring=tag.getBoolean("restoring");job.deferredFinished=tag.getBoolean("deferred_finished");
            job.deferredProgressed=tag.getBoolean("deferred_progressed");job.interrupted=tag.getBoolean("interrupted");return job;
        }
        private void broadcastReverse(BlockPos pos,BlockState state) {
            var payload=new ProjectionPayloads.Animation(pos.asLong(),BlockStateParser.serialize(state),ANIMATION_TICKS,true);
            for(var viewer:level.players())if(viewer.distanceToSqr(pos.getCenter())<=192.0*192.0)PacketDistributor.sendToPlayer(viewer,payload);
        }
        private void message(String text,boolean success) {
            var player=level.getServer().getPlayerList().getPlayer(owner);
            if(player!=null)PacketDistributor.sendToPlayer(player,new ProjectionPayloads.Result(success,text));
        }
    }

    private record UndoPending(ProjectionHistorySavedData.Change change, int dueTick) { }
}
