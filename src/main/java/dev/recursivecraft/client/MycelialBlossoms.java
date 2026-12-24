package dev.recursivecraft.client;

import com.mojang.blaze3d.vertex.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.*;
import net.minecraft.core.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.*;
import net.minecraft.world.phys.*;

/** Actual vanilla flower baked models and atlas UVs, batched without entities or replacement blocks. */
final class MycelialBlossoms {
    record Flower(Vec3 base,Vec3 normal,long seed,long born,double scale,boolean grass){
        Flower(Vec3 base,Vec3 normal,long seed,long born,double scale){this(base,normal,seed,born,scale,false);}
    }
    static final RenderType LAYER=RenderType.entityCutoutNoCull(TextureAtlas.LOCATION_BLOCKS);
    private static final Block[] TYPES={Blocks.AZURE_BLUET,Blocks.PINK_TULIP,Blocks.ALLIUM,Blocks.LILY_OF_THE_VALLEY,Blocks.CORNFLOWER,Blocks.OXEYE_DAISY,Blocks.BLUE_ORCHID,Blocks.WHITE_TULIP,Blocks.ORANGE_TULIP,Blocks.RED_TULIP,Blocks.POPPY,Blocks.DANDELION,Blocks.TORCHFLOWER};
    private static final Block[] GRASSES={Blocks.SHORT_GRASS,Blocks.SHORT_GRASS,Blocks.FERN};
    private static final Map<BlockPos,Tile> TILES=new HashMap<>();
    private static final class Tile {
        final BlockPos origin;final List<Flower> flowers;final AABB bounds;VertexBuffer buffer;
        List<Integer> lights=List.of();int count=-1;long checked=Long.MIN_VALUE;
        Tile(BlockPos origin,List<Flower> flowers){this.origin=origin;this.flowers=flowers;bounds=new AABB(origin).inflate(9);}
        void close(){if(buffer!=null)buffer.close();}
        void update(double now){
            int visible=0;for(var f:flowers)if(f.born<=now)visible++;
            if(count==visible&&now-checked<20)return;
            checked=(long)now;var level=Minecraft.getInstance().level;if(level==null)return;
            var next=new ArrayList<Integer>();for(var f:flowers)if(f.born<=now)next.add(LevelRenderer.getLightColor(level,BlockPos.containing(f.base.add(f.normal.scale(.15)))));
            if(count==visible&&next.equals(lights))return;count=visible;lights=next;
            if(count==0)return;
            try(var bytes=new ByteBufferBuilder(Math.max(4096,count*1024))){
                var out=new BufferBuilder(bytes,LAYER.mode(),LAYER.format());var pose=new PoseStack();pose.translate(-origin.getX(),-origin.getY(),-origin.getZ());
                int i=0;for(var f:flowers)if(f.born<=now)emit(out,pose,f,next.get(i++));
                var mesh=out.build();if(mesh==null)return;if(buffer==null)buffer=new VertexBuffer(VertexBuffer.Usage.STATIC);
                buffer.bind();buffer.upload(mesh);VertexBuffer.unbind();
            }
        }
    }
    static void replace(List<Flower> flowers){
        var groups=new HashMap<BlockPos,List<Flower>>();
        for(var f:flowers){var p=BlockPos.containing(f.base);var tile=new BlockPos(Math.floorDiv(p.getX(),8)*8,Math.floorDiv(p.getY(),8)*8,Math.floorDiv(p.getZ(),8)*8);groups.computeIfAbsent(tile,k->new ArrayList<>()).add(f);}
        var it=TILES.entrySet().iterator();while(it.hasNext()){var e=it.next();if(!groups.containsKey(e.getKey())){e.getValue().close();it.remove();}}
        groups.forEach((pos,list)->{var old=TILES.get(pos);if(old!=null&&old.flowers.equals(list))return;if(old!=null)old.close();TILES.put(pos,new Tile(pos,List.copyOf(list)));});
    }
    static void draw(PoseStack pose,Frustum frustum,Vec3 camera,double now){
        LAYER.setupRenderState();try{for(var tile:TILES.values()){
            if(!frustum.isVisible(tile.bounds)||tile.bounds.distanceToSqr(camera)>96*96)continue;tile.update(now);if(tile.buffer==null||tile.count==0)continue;
            pose.pushPose();pose.translate(tile.origin.getX(),tile.origin.getY(),tile.origin.getZ());MycelialGpuMesh.drawBuffer(tile.buffer,pose);pose.popPose();
        }}finally{VertexBuffer.unbind();LAYER.clearRenderState();}
    }
    static void emit(VertexConsumer out,PoseStack pose,Flower f,int light){
        var variants=f.grass?GRASSES:TYPES;var state=variants[Math.floorMod(f.seed,variants.length)].defaultBlockState();var model=Minecraft.getInstance().getBlockRenderer().getBlockModel(state);
        var quads=new ArrayList<>(model.getQuads(state,null,RandomSource.create(f.seed)));
        for(var face:Direction.values())quads.addAll(model.getQuads(state,face,RandomSource.create(f.seed)));
        var u=Math.abs(f.normal.x)>.5?new Vec3(0,0,1):new Vec3(1,0,0);var v=u.cross(f.normal);
        for(var q:quads){var vertices=q.getVertices();int stride=vertices.length/4;
            int tint=q.isTinted()?Minecraft.getInstance().getBlockColors().getColor(state,null,null,q.getTintIndex()):0xFFFFFF;
            if(tint==-1)tint=0xFFFFFF;
            var normal=u.scale(q.getDirection().getStepX()).add(f.normal.scale(q.getDirection().getStepY())).add(v.scale(q.getDirection().getStepZ()));
            for(int i=0;i<4;i++){int at=i*stride;double x=Float.intBitsToFloat(vertices[at])-.5,y=Float.intBitsToFloat(vertices[at+1]),z=Float.intBitsToFloat(vertices[at+2])-.5;
                var p=f.base.add(u.scale(x*f.scale)).add(f.normal.scale(y*f.scale)).add(v.scale(z*f.scale));
                out.addVertex(pose.last(),(float)p.x,(float)p.y,(float)p.z).setColor(tint>>16&255,tint>>8&255,tint&255,255)
                    .setUv(Float.intBitsToFloat(vertices[at+4]),Float.intBitsToFloat(vertices[at+5])).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light)
                    .setNormal(pose.last(),(float)normal.x,(float)normal.y,(float)normal.z);
            }
        }
    }
    static void release(){TILES.values().forEach(Tile::close);TILES.clear();}
    private MycelialBlossoms(){}
}
