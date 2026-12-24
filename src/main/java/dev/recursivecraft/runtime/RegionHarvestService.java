package dev.recursivecraft.runtime;

import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.saveddata.SavedData;

/** Region-authorized harvest/replant; captured trees are authorized by their planted root. */
public final class RegionHarvestService extends SavedData {
    private static final int MAX_TREE_CELLS=4096;
    private static final ThreadLocal<Capture> CAPTURE=new ThreadLocal<>();
    private final LinkedHashMap<GlobalPos,Harvest> pending=new LinkedHashMap<>();
    private record Cell(BlockPos pos,BlockState grown,BlockState replanted) { }
    private static final class Harvest {
        final UUID owner;final GlobalPos root;final List<Cell> cells;
        final boolean tree;
        List<ItemStack> loot;long nextAttempt;
        Harvest(UUID owner,GlobalPos root,List<Cell> cells){
            this.owner=owner;this.root=root;this.cells=List.copyOf(cells);
            // Derive from recorded before/after states so old pending tree records
            // gain the same rule after reload, without guessing from nearby logs.
            this.tree=cells.stream().anyMatch(cell->sapling(cell.replanted)&&wood(cell.grown));
        }
    }
    private static final class Capture {
        final ServerLevel level;final Map<BlockPos,BlockState> before=new LinkedHashMap<>();boolean overflow;
        Capture(ServerLevel level){this.level=level;}
    }
    public static void beforeTreeWrite(Level level,BlockPos pos) {
        Capture capture=CAPTURE.get();if(capture==null||capture.level!=level)return;
        if(capture.before.containsKey(pos))return;
        if(capture.before.size()>=MAX_TREE_CELLS){capture.overflow=true;return;}
        capture.before.putIfAbsent(pos.immutable(),level.getBlockState(pos));
    }
    private static RegionHarvestService get(MinecraftServer server){return server.overworld().getDataStorage().computeIfAbsent(
            new Factory<>(RegionHarvestService::new,RegionHarvestService::load),"recursivecraft_region_harvest");}
    private static boolean sapling(BlockState state){return state.getBlock() instanceof SaplingBlock||state.is(BlockTags.SAPLINGS);}
    private static boolean wood(BlockState state){return state.is(BlockTags.LOGS)||state.is(BlockTags.LEAVES)
            ||state.is(Blocks.MANGROVE_ROOTS)||state.is(Blocks.MUDDY_MANGROVE_ROOTS);}
    private static IntegerProperty age(BlockState state) {
        for(var property:state.getProperties())if(property instanceof IntegerProperty number
                &&dev.recursivecraft.content.FarmPlantDetection.growthProperty(property.getName()))return number;
        return null;
    }
    private static boolean fieldCrop(BlockState state) {
        return state.getBlock() instanceof CropBlock||state.getBlock() instanceof NetherWartBlock
                ||state.getBlock() instanceof CocoaBlock||state.getBlock() instanceof SweetBerryBushBlock
                ||state.is(BlockTags.CROPS)&&!(state.getBlock() instanceof StemBlock)&&!(state.getBlock() instanceof AttachedStemBlock);
    }
    private static boolean columnCrop(BlockState state) {
        return state.getBlock() instanceof SugarCaneBlock||state.getBlock() instanceof CactusBlock
                ||state.getBlock() instanceof BambooStalkBlock||state.getBlock() instanceof BambooSaplingBlock
                ||state.getBlock() instanceof KelpBlock||state.getBlock() instanceof KelpPlantBlock;
    }
    private static boolean sameColumn(BlockState a,BlockState b) {
        if(a.getBlock()==b.getBlock())return true;
        return (a.is(Blocks.BAMBOO)||a.is(Blocks.BAMBOO_SAPLING))&&(b.is(Blocks.BAMBOO)||b.is(Blocks.BAMBOO_SAPLING))
                ||(a.is(Blocks.KELP)||a.is(Blocks.KELP_PLANT))&&(b.is(Blocks.KELP)||b.is(Blocks.KELP_PLANT));
    }
    private static BlockPos columnRoot(ServerLevel level,BlockPos pos,BlockState state) {
        for(int i=0;i<64&&sameColumn(state,level.getBlockState(pos.below()));i++)pos=pos.below();
        return pos.immutable();
    }
    /** Leaves are harvested with their captured tree; accelerating decay could lose that harvest. */
    static boolean candidate(BlockState state) {
        return !state.is(BlockTags.LEAVES)&&(state.isRandomlyTicking()||harvestable(state));
    }
    public static boolean harvestable(BlockState state) {
        if(columnCrop(state)||state.getBlock() instanceof AttachedStemBlock)return true;
        if(!fieldCrop(state))return false;
        var age=age(state);return age!=null&&state.getValue(age).equals(Collections.max(age.getPossibleValues()));
    }
    private static BlockState young(BlockState state) {
        if(sapling(state)&&state.hasProperty(SaplingBlock.STAGE))return state.setValue(SaplingBlock.STAGE,0);
        var age=age(state);return age==null?state:state.setValue(age,Collections.min(age.getPossibleValues()));
    }
    static BooleanSupplier resolve(ServerPlayer player,ServerLevel level,BlockPos pos) {
        var original=MachineAccelerationRunner.resolve(player,level,pos);
        var state=level.getBlockState(pos);var key=GlobalPos.of(level.dimension(),pos);
        if(columnCrop(state))key=GlobalPos.of(level.dimension(),columnRoot(level,pos,state));
        if(get(player.server).pending.containsKey(key))return null;
        if(!fieldCrop(state)&&!sapling(state)&&!columnCrop(state)
                &&!(state.getBlock() instanceof StemBlock)&&!(state.getBlock() instanceof AttachedStemBlock))return original;
        if(!level.hasChunkAt(pos)||!level.getChunkSource().isPositionTicking(new net.minecraft.world.level.ChunkPos(pos).toLong())
                ||!player.mayBuild()||!level.mayInteract(player,pos))return null;
        if(original==null&&!harvestable(state))return null;
        return ()->{
            var current=level.getBlockState(pos);
            if(columnCrop(current)) {
                var root=columnRoot(level,pos,current);
                if(get(player.server).pending.containsKey(GlobalPos.of(level.dimension(),root)))return false;
                if(queueColumn(player,level,root,current))return false;
                if(original==null)return false;
                boolean result=original.getAsBoolean();
                return !queueColumn(player,level,root,level.getBlockState(root))&&result;
            }
            if(current.getBlock() instanceof StemBlock||current.getBlock() instanceof AttachedStemBlock) {
                if(queueFruit(player,level,pos,current))return false;
                if(original==null)return false;
                boolean result=original.getAsBoolean();
                return !queueFruit(player,level,pos,level.getBlockState(pos))&&result;
            }
            if(harvestable(current)) {
                queue(player,level,pos,List.of(new Cell(pos.immutable(),current,young(current))));return false;
            }
            if(original==null)return false;
            Capture capture=sapling(current)?new Capture(level):null;
            if(capture!=null)CAPTURE.set(capture);
            boolean result;
            try {result=original.getAsBoolean();}finally{if(capture!=null)CAPTURE.remove();}
            if(capture!=null&&!capture.overflow&&!sapling(level.getBlockState(pos))) {
                List<Cell> cells=new ArrayList<>();
                for(var entry:capture.before.entrySet()) {
                    var after=level.getBlockState(entry.getKey());var before=entry.getValue();
                    if(wood(after)&&!wood(before)&&!after.hasBlockEntity())
                        cells.add(new Cell(entry.getKey(),after,sapling(before)?young(before):before));
                }
                if(!cells.isEmpty()) {queue(player,level,pos,cells);return false;}
            }
            if(harvestable(level.getBlockState(pos))) {
                var grown=level.getBlockState(pos);queue(player,level,pos,List.of(new Cell(pos.immutable(),grown,young(grown))));return false;
            }
            return result;
        };
    }
    private static boolean queueColumn(ServerPlayer player,ServerLevel level,BlockPos root,BlockState base) {
        if(!columnCrop(base))return false;
        List<Cell> cells=new ArrayList<>();
        // Preserve the planted base, and remove the top first so ordinary support updates cannot drop it twice.
        for(int i=1;i<=64;i++) {
            var pos=root.above(i);var state=level.getBlockState(pos);
            if(!sameColumn(base,state))break;
            if(i==64)return false;
            cells.add(new Cell(pos,state,state.getFluidState().createLegacyBlock()));
        }
        if(cells.isEmpty())return false;
        Collections.reverse(cells);
        if(base.is(Blocks.KELP_PLANT))cells.add(new Cell(root,base,Blocks.KELP.defaultBlockState()));
        queue(player,level,root,cells);return true;
    }
    private static boolean queueFruit(ServerPlayer player,ServerLevel level,BlockPos stem,BlockState state) {
        if(!(state.getBlock() instanceof AttachedStemBlock))return false;
        var pos=stem.relative(state.getValue(AttachedStemBlock.FACING));var fruit=level.getBlockState(pos);
        if(!(state.is(Blocks.ATTACHED_MELON_STEM)&&fruit.is(Blocks.MELON))
                &&!(state.is(Blocks.ATTACHED_PUMPKIN_STEM)&&fruit.is(Blocks.PUMPKIN)))return false;
        queue(player,level,stem,List.of(new Cell(pos,fruit,fruit.getFluidState().createLegacyBlock())));return true;
    }
    private static void queue(ServerPlayer player,ServerLevel level,BlockPos pos,List<Cell> cells) {
        var data=get(player.server);var root=GlobalPos.of(level.dimension(),pos);
        if(data.pending.size()>=8192||data.pending.containsKey(root))return;
        data.pending.put(root,new Harvest(player.getUUID(),root,cells));data.setDirty();
    }
    public static void tick(MinecraftServer server) {
        var data=get(server);int count=Math.min(8,data.pending.size());long deadline=System.nanoTime()+2_000_000;
        for(int i=0;i<count&&System.nanoTime()<deadline;i++) {
            var entry=data.pending.pollFirstEntry();if(entry==null)break;
            var harvest=entry.getValue();long now=server.overworld().getGameTime();boolean finished=false;
            if(now>=harvest.nextAttempt) {
                harvest.nextAttempt=now+20;
                try{finished=data.harvest(server,harvest);}catch(RuntimeException error){
                    dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("选区收获暂缓：{}",harvest.root,error);
                }
            }
            if(finished)data.setDirty();else data.pending.put(entry.getKey(),harvest);
        }
    }
    private boolean harvest(MinecraftServer server,Harvest harvest) {
        var player=server.getPlayerList().getPlayer(harvest.owner);var level=server.getLevel(harvest.root.dimension());
        if(player==null||level==null||!player.mayBuild())return false;
        var handle=NetworkLinkerAccess.first(player);if(handle==null)return false;
        var upgrades=NetworkLinkerUpgradeRuntime.get(player,handle.stack());
        if(!upgrades.has(NetworkLinkerUpgradeData.Upgrade.ACCELERATION))return false;
        var regions=upgrades.accelRegions();
        if(harvest.tree&&!AccelerationRegionService.contains(regions,level,harvest.root.pos()))return false;
        for(var cell:harvest.cells) {
            if(!level.hasChunkAt(cell.pos)||!level.mayInteract(player,cell.pos))return false;
            if(!harvest.tree&&!AccelerationRegionService.contains(regions,level,cell.pos))return false;
            // A player changed the plant: abandon this harvest without touching it.
            var current=level.getBlockState(cell.pos);
            if(current.getBlock() instanceof LeavesBlock&&cell.grown.getBlock()==current.getBlock())
                current=current.setValue(LeavesBlock.DISTANCE,cell.grown.getValue(LeavesBlock.DISTANCE));
            if(!current.equals(cell.grown))return true;
        }
        var network=AeNetworkLink.resolve(server,handle.stack()).filter(n->AeNetworkLink.canAccess(player,n.grid())).orElse(null);
        if(network==null)return false;
        if(harvest.loot==null) {
            harvest.loot=new ArrayList<>();
            for(var cell:harvest.cells)harvest.loot.addAll(Block.getDrops(cell.grown,level,cell.pos,null,player,ItemStack.EMPTY));
            setDirty();
        }
        var output=new LinkedHashMap<AEItemKey,Long>();
        for(var stack:harvest.loot)if(!stack.isEmpty())output.merge(AEItemKey.of(stack),(long)stack.getCount(),Long::sum);
        var seeds=new LinkedHashMap<AEItemKey,Long>();
        for(var cell:harvest.cells)if(sapling(cell.replanted)||fieldCrop(cell.replanted)) {
            var seed=cell.replanted.getBlock().getCloneItemStack(level,cell.pos,cell.replanted);
            if(seed.isEmpty()||!cell.replanted.canSurvive(level,cell.pos))return false;
            seeds.merge(AEItemKey.of(seed),1L,Long::sum);
        }
        var externalSeeds=new LinkedHashMap<AEItemKey,Long>();
        for(var seed:seeds.entrySet()) {
            long fromDrops=Math.min(seed.getValue(),output.getOrDefault(seed.getKey(),0L));
            output.computeIfPresent(seed.getKey(),(k,v)->v-fromDrops);
            long missing=seed.getValue()-fromDrops;
            if(missing>0)externalSeeds.put(seed.getKey(),missing);
        }
        for(var seed:externalSeeds.entrySet())if(AeStorageAccess.extract(network.grid(),seed.getKey(),seed.getValue(),true,player)<seed.getValue())return false;
        for(var drop:output.entrySet())if(drop.getValue()>0&&AeStorageAccess.insert(network.grid(),drop.getKey(),drop.getValue(),true,player)<drop.getValue())return false;
        var taken=new LinkedHashMap<AEItemKey,Long>();
        try {
            for(var seed:externalSeeds.entrySet()) {
                long amount=AeStorageAccess.extract(network.grid(),seed.getKey(),seed.getValue(),false,player);taken.put(seed.getKey(),amount);
                if(amount<seed.getValue()){taken.forEach((key,n)->MachineRefunds.giveBack(player,network.grid(),network.anchor(),key,n));return false;}
            }
        }catch(RuntimeException error){taken.forEach((key,n)->MachineRefunds.giveBack(player,network.grid(),network.anchor(),key,n));return false;}
        List<Cell> applied=new ArrayList<>();
        try {
            // Quiet whole-tree replacement avoids leaf decay/drop duplication
            // while supports and the replanted 2x2 saplings are being restored.
            for(var cell:harvest.cells) {
                if(!level.setBlock(cell.pos,cell.replanted,Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE|Block.UPDATE_SUPPRESS_DROPS))
                    throw new IllegalStateException("无法更新收获位置 "+cell.pos);
                applied.add(cell);
            }
        } catch(RuntimeException error) {
            Collections.reverse(applied);for(var cell:applied)level.setBlock(cell.pos,cell.grown,18);
            taken.forEach((key,n)->MachineRefunds.giveBack(player,network.grid(),network.anchor(),key,n));throw error;
        }
        output.forEach((key,n)->MachineRefunds.giveBack(player,network.grid(),network.anchor(),key,n));
        for(var cell:harvest.cells) {
            cell.replanted.updateNeighbourShapes(level,cell.pos,Block.UPDATE_ALL|Block.UPDATE_SUPPRESS_DROPS);
            level.blockUpdated(cell.pos,cell.replanted.getBlock());
        }
        return true;
    }
    private static RegionHarvestService load(CompoundTag tag,HolderLookup.Provider registries) {
        var result=new RegionHarvestService();var list=tag.getList("harvests",Tag.TAG_COMPOUND);
        for(int i=0;i<list.size();i++)try {
            var entry=list.getCompound(i);var dimension=ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(entry.getString("dimension")));
            var cells=new ArrayList<Cell>();var saved=entry.getList("cells",Tag.TAG_COMPOUND);
            if(saved.size()>MAX_TREE_CELLS)continue;
            for(int c=0;c<saved.size();c++){var cell=saved.getCompound(c);cells.add(new Cell(BlockPos.of(cell.getLong("pos")),
                    NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK),cell.getCompound("grown")),
                    NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK),cell.getCompound("replanted"))));}
            var harvest=new Harvest(entry.getUUID("owner"),GlobalPos.of(dimension,BlockPos.of(entry.getLong("root"))),cells);
            if(entry.contains("loot",Tag.TAG_LIST)){harvest.loot=new ArrayList<>();for(var item:entry.getList("loot",Tag.TAG_COMPOUND))ItemStack.parse(registries,item).ifPresent(harvest.loot::add);}
            if(!cells.isEmpty())result.pending.put(harvest.root,harvest);
        } catch(RuntimeException ignored) { }
        return result;
    }
    @Override public CompoundTag save(CompoundTag tag,HolderLookup.Provider registries) {
        var list=new ListTag();for(var harvest:pending.values()) {
            var entry=new CompoundTag();entry.putUUID("owner",harvest.owner);entry.putString("dimension",harvest.root.dimension().location().toString());entry.putLong("root",harvest.root.pos().asLong());
            var cells=new ListTag();for(var cell:harvest.cells){var value=new CompoundTag();value.putLong("pos",cell.pos.asLong());value.put("grown",NbtUtils.writeBlockState(cell.grown));value.put("replanted",NbtUtils.writeBlockState(cell.replanted));cells.add(value);}entry.put("cells",cells);
            if(harvest.loot!=null){var loot=new ListTag();for(var stack:harvest.loot)if(!stack.isEmpty())loot.add(stack.save(registries));entry.put("loot",loot);}
            list.add(entry);
        }tag.put("harvests",list);return tag;
    }
}
