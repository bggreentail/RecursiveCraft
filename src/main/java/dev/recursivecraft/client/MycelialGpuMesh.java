package dev.recursivecraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import java.util.*;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** Retained, local-coordinate GPU batches. Unchanged spatial tiles keep their buffers. */
final class MycelialGpuMesh implements AutoCloseable {
    private static final int SIZE=8;
    private static final class Tile {
        final BlockPos origin;
        final AABB bounds;
        final List<MycelialRenderer.Piece> pieces;
        VertexBuffer buffer;
        long uploadTick=Long.MIN_VALUE;
        int visible=-1;long lightTick=Long.MIN_VALUE;boolean lightDirty;
        final Map<BlockPos,Integer> light=new HashMap<>();
        static BlockPos lightPos(MycelialRenderer.Piece p){return BlockPos.containing(p.a().lerp(p.b(),.5).add(p.normal().scale(.1)));}
        Tile(BlockPos origin,List<MycelialRenderer.Piece> pieces){
            this.origin=origin;this.pieces=pieces;for(var p:pieces)light.put(lightPos(p),0);bounds=new AABB(Vec3.atLowerCornerOf(origin),Vec3.atLowerCornerOf(origin.offset(SIZE,SIZE,SIZE))).inflate(.2);
        }
        void close(){if(buffer!=null){buffer.close();buffer=null;}}
        int update(double now,boolean canUpload){
            var level=net.minecraft.client.Minecraft.getInstance().level;
            if(level!=null&&(lightTick==Long.MIN_VALUE||now-lightTick>=20)){
                lightTick=(long)now;
                for(var entry:light.entrySet()){int value=net.minecraft.client.renderer.LevelRenderer.getLightColor(level,entry.getKey());if(value!=entry.getValue()){lightDirty=true;entry.setValue(value);}}
            }
            int count=pieces.size();
            if(count>0&&pieces.get(count-1).born()>now){
                int lo=0,hi=count;while(lo<hi){int mid=(lo+hi)>>>1;if(pieces.get(mid).born()<=now)lo=mid+1;else hi=mid;}count=lo;
            }
            if(count==visible&&!lightDirty)return 0;
            if(count==0){visible=0;return 0;}
            // During growth coalesce several arrivals, but always submit the final state.
            if(!canUpload||(visible>0&&count<pieces.size()&&now-uploadTick<3))return 0;
            uploadTick=(long)now;
            visible=count;lightDirty=false;
            try(var bytes=new ByteBufferBuilder(Math.max(4096,count*320))){
                var builder=new BufferBuilder(bytes,VertexFormat.Mode.QUADS,DefaultVertexFormat.NEW_ENTITY);
                var pose=new PoseStack();pose.translate(-origin.getX(),-origin.getY(),-origin.getZ());
                for(int i=0;i<count;i++){var p=pieces.get(i);MycelialRenderer.box(pose,builder,p,p.color(),1,false,light.get(lightPos(p)));}
                var mesh=builder.build();if(mesh==null)return 0;
                if(buffer==null)buffer=new VertexBuffer(VertexBuffer.Usage.STATIC);
                buffer.bind();buffer.upload(mesh);VertexBuffer.unbind();
            }
            return count;
        }
    }
    private final Map<BlockPos,Tile> tiles=new HashMap<>();
    record Batch(Map<BlockPos,Tile> tiles){}
    // Group and sort on the CPU worker. Only the render thread ever owns a VertexBuffer.
    static Batch prepare(List<MycelialRenderer.Piece> pieces,boolean machines){
        var grouped=new HashMap<BlockPos,List<MycelialRenderer.Piece>>();
        for(var p:pieces){
            if((p.height()==MycelialWeave.HOST_LIFT)!=machines)continue;
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
            var a=p.a();var key=new BlockPos((int)Math.floor(a.x/SIZE)*SIZE,(int)Math.floor(a.y/SIZE)*SIZE,(int)Math.floor(a.z/SIZE)*SIZE);
            grouped.computeIfAbsent(key,k->new ArrayList<>()).add(p);
        }
        var ready=new HashMap<BlockPos,Tile>();
        grouped.forEach((key,list)->{
            list.sort(Comparator.comparingLong(MycelialRenderer.Piece::born));
            ready.put(key,new Tile(key,list));
        });
        return new Batch(ready);
    }
    void replace(Batch batch){
        var it=tiles.entrySet().iterator();
        while(it.hasNext()){var e=it.next();if(!batch.tiles.containsKey(e.getKey())){e.getValue().close();it.remove();}}
        batch.tiles.forEach((key,tile)->{
            var old=tiles.get(key);
            if(old!=null&&old.pieces.equals(tile.pieces))return;
            if(old!=null)old.close();tiles.put(key,tile);
        });
    }
    void draw(PoseStack pose,RenderType type,Frustum frustum,Vec3 camera,double now){
        int uploadBudget=12000;
        type.setupRenderState();
        try{for(var tile:tiles.values()){
            if(tile.bounds.distanceToSqr(camera)>96*96||!frustum.isVisible(tile.bounds))continue;
            uploadBudget-=tile.update(now,uploadBudget>0);if(tile.buffer==null||tile.visible==0)continue;
            pose.pushPose();pose.translate(tile.origin.getX(),tile.origin.getY(),tile.origin.getZ());
            drawBuffer(tile.buffer,pose);pose.popPose();
        }}finally{VertexBuffer.unbind();type.clearRenderState();}
    }
    static void drawBuffer(VertexBuffer buffer,PoseStack pose){
        var matrix=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
        buffer.bind();buffer.drawWithShader(matrix,RenderSystem.getProjectionMatrix(),RenderSystem.getShader());
    }
    @Override public void close(){tiles.values().forEach(Tile::close);tiles.clear();}
}
