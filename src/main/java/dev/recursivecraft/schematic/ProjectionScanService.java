package dev.recursivecraft.schematic;

import dev.recursivecraft.network.ProjectionPayloads;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-thread snapshots, bounded scanning and asynchronous compression of the finished snapshot. */
@EventBusSubscriber(modid="recursivecraft")
public final class ProjectionScanService {
    private static final Map<UUID,Job> JOBS=new LinkedHashMap<>();
    private ProjectionScanService() {}
    public static void start(ServerPlayer player,BlockPos clicked,List<BoundingBox> pieces,BoundingBox box,Path path,String name) {
        start(player,clicked,pieces,box,path,name,null);
    }
    public static void start(ServerPlayer player,BlockPos clicked,List<BoundingBox> pieces,BoundingBox box,Path path,String name,ProjectionStructureMask mask) {
        cancel(player);
        var job=new Job(player,clicked,pieces,box,path,name,mask);JOBS.put(player.getUUID(),job);
        status(player,true,0,job.blocks.length,List.of());
    }
    public static void cancel(ServerPlayer player) {
        if(JOBS.remove(player.getUUID())!=null)status(player,false,0,0,List.of());
    }
    static void status(ServerPlayer p,boolean active,int done,int total,List<Long> positions) {
        PacketDistributor.sendToPlayer(p,new ProjectionPayloads.ScanProgress(active,done,total,positions));
    }
    @SubscribeEvent public static void stopping(ServerStoppingEvent e) { JOBS.clear(); }
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        long deadline=System.nanoTime()+3_000_000;
        var iterator=JOBS.values().iterator();
        while(iterator.hasNext()) {
            Job job=iterator.next();
            try { if(job.step(deadline))iterator.remove(); }
            catch(Exception error) {
                status(job.player,false,job.done,job.blocks.length,List.of());
                ProjectionPayloads.sendResult(job.player,false,"结构扫描失败："+error.getMessage());iterator.remove();
            }
            if(System.nanoTime()>=deadline)break;
        }
    }
    private static final class Job {
        final ServerPlayer player;
        final net.minecraft.server.level.ServerLevel level;
        final List<BoundingBox> pieces;
        final BoundingBox box;
        final Path path;
        final String name;
        final int width,height,length;
        final int originX,originY,originZ;
        final int[] blocks;
        final ProjectionScanOrder order;
        final ProjectionStructureMask mask;
        final List<BlockState> palette=new ArrayList<>();
        final Map<BlockState,Integer> indices=new HashMap<>();
        final Map<Item,Long> materials=new HashMap<>();
        final List<Schematic.BlockEntity> entities=new ArrayList<>();
        int done;
        Job(ServerPlayer player,BlockPos clicked,List<BoundingBox> pieces,BoundingBox box,Path path,String name,ProjectionStructureMask mask) {
            this.mask=mask;
            this.player=player;this.level=player.serverLevel();this.pieces=List.copyOf(pieces);this.box=box;this.path=path;this.name=name;
            width=box.getXSpan();height=box.getYSpan();length=box.getZSpan();
            originX=clicked.getX()-box.minX();originY=clicked.getY()-box.minY();originZ=clicked.getZ()-box.minZ();
            blocks=new int[Math.toIntExact((long)width*height*length)];
            palette.add(Blocks.STRUCTURE_VOID.defaultBlockState());indices.put(palette.getFirst(),0);
            order=new ProjectionScanOrder(width,height,length,clicked.getX()-box.minX(),clicked.getY()-box.minY(),clicked.getZ()-box.minZ());
        }
        boolean step(long deadline) {
            if(player.hasDisconnected()||player.serverLevel()!=level) { status(player,false,done,blocks.length,List.of());return true; }
            if(mask!=null&&!mask.advance(deadline))return false;
            List<Long> animation=new ArrayList<>();int cells=0;
            int shell=order.hasNext()?distance(order.peek()):0;
            while(order.hasNext()&&cells++<4096&&animation.size()<512) {
                if((cells&31)==0&&System.nanoTime()>=deadline)break;
                // At most one spatial shell per tick: small structures visibly spread too.
                if(distance(order.peek())>shell)break;
                int index=order.next(),x=index%width,z=index/width%length,y=index/(width*length);done++;
                var pos=new BlockPos(box.minX()+x,box.minY()+y,box.minZ()+z);
                boolean inside=false;for(var piece:pieces)if(piece.isInside(pos)){inside=true;break;}
                if(!inside)continue;
                if(!level.hasChunkAt(pos))throw new IllegalStateException("结构包含未加载的区块，请靠近后重试");
                var state=ProjectionLootrCapture.block(level.getBlockState(pos));
                if(mask!=null&&!mask.captures(index,state))continue;
                blocks[index]=indices.computeIfAbsent(state,s->{palette.add(s);return palette.size()-1;});
                if(state.isAir())continue;
                var item=state.getBlock().asItem();
                if(item!=net.minecraft.world.item.Items.AIR)materials.merge(item,1L,Long::sum);
                var entity=level.getBlockEntity(pos);
                if(entity!=null) {
                    var tag=ProjectionLootrCapture.blockEntity(entity.saveWithFullMetadata(level.registryAccess()),state);
                    tag.putInt("x",x);tag.putInt("y",y);tag.putInt("z",z);
                    entities.add(new Schematic.BlockEntity(new BlockPos(x,y,z),tag));
                }
                animation.add(pos.asLong());
            }
            boolean running=order.hasNext();status(player,running,done,blocks.length,animation);
            if(running)return false;
            // Everything below operates on immutable snapshots, never on world/chunk/entity APIs.
            var snapshot=new Schematic(width,height,length,palette,blocks,materials,entities);
            java.util.concurrent.CompletableFuture.runAsync(()->{
                try {
                    java.nio.file.Files.createDirectories(path.getParent());SchematicWriter.write(snapshot,path);
                    player.server.execute(()->ProjectionPayloads.sendResult(player,true,"已扫描结构："+name+"（"+width+"×"+height+"×"+length+"）"));
                } catch(Exception error) {
                    player.server.execute(()->ProjectionPayloads.sendResult(player,false,"结构保存失败："+error.getMessage()));
                }
            },net.minecraft.Util.ioPool());
            return true;
        }
        private int distance(int index) {
            return Math.abs(index%width-originX)+Math.abs(index/width%length-originZ)+Math.abs(index/(width*length)-originY);
        }
    }
}
