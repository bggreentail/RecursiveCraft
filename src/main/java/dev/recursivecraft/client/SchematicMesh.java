package dev.recursivecraft.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import dev.recursivecraft.schematic.Schematic;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;

/** Model work is bounded per frame; completed batches live on the GPU. No world reads. */
final class SchematicMesh implements AutoCloseable {
    private record Batch(RenderType type, VertexBuffer vertices, AABB bounds, boolean missing) {}
    private record Key(RenderType type, boolean missing) {}
    private static final int CELLS_PER_FRAME=8192, MODELS_PER_FRAME=192;
    final Schematic schematic;
    private final boolean[] opaque;
    private final List<Batch> batches=new ArrayList<>();
    private final java.util.function.IntPredicate missing;
    private int cursor, models;
    SchematicMesh(Schematic schematic,java.util.function.IntPredicate missing) {
        this.schematic=schematic; this.missing=missing;
        opaque=new boolean[schematic.palette().size()];
        for(int i=0;i<opaque.length;i++) {
            var state=schematic.palette().get(i);
            opaque[i]=!state.isAir() && state.isSolidRender(EmptyBlockGetter.INSTANCE,BlockPos.ZERO);
        }
    }
    boolean ready() { return cursor >= (long)schematic.width()*schematic.height()*schematic.length(); }
    int models() { return models; }
    void advance() {
        if(ready())return;
        var storage=new LinkedHashMap<Key,ByteBufferBuilder>();
        var builders=new LinkedHashMap<Key,BufferBuilder>();
        var mc=Minecraft.getInstance(); var pose=new PoseStack();
        int cells=0, drawn=0, volume=schematic.width()*schematic.height()*schematic.length();
        int minX=Integer.MAX_VALUE,minY=minX,minZ=minX,maxX=0,maxY=0,maxZ=0;
        long deadline=System.nanoTime()+2_000_000;
        try {
            while(cursor<volume && cells++<CELLS_PER_FRAME && drawn<MODELS_PER_FRAME) {
                if((cells&31)==0 && System.nanoTime()>=deadline)break;
                int index=cursor++,x=index%schematic.width(),z=index/schematic.width()%schematic.length(),y=index/(schematic.width()*schematic.length());
                var state=schematic.palette().get(schematic.blockAt(x,y,z));
                if(state.isAir() || state.is(Blocks.STRUCTURE_VOID) || interior(x,y,z))continue;
                boolean lacks=missing.test(index);
                MultiBufferSource target=type->builders.computeIfAbsent(new Key(type,lacks),key->{
                    var bytes=new ByteBufferBuilder(65536);storage.put(key,bytes);
                    return new BufferBuilder(bytes,type.mode(),type.format());
                });
                pose.pushPose();pose.translate(x,y,z);
                try { mc.getBlockRenderer().renderSingleBlock(state,pose,target,LightTexture.FULL_BRIGHT,OverlayTexture.NO_OVERLAY); }
                finally { pose.popPose(); }
                drawn++;models++;
                minX=Math.min(minX,x);minY=Math.min(minY,y);minZ=Math.min(minZ,z);
                maxX=Math.max(maxX,x+1);maxY=Math.max(maxY,y+1);maxZ=Math.max(maxZ,z+1);
            }
            if(drawn>0)for(var entry:builders.entrySet()) {
                var mesh=entry.getValue().build();if(mesh==null)continue;
                var gpu=new VertexBuffer(VertexBuffer.Usage.STATIC);
                gpu.bind();gpu.upload(mesh);VertexBuffer.unbind();
                batches.add(new Batch(entry.getKey().type(),gpu,new AABB(minX,minY,minZ,maxX,maxY,maxZ),entry.getKey().missing()));
            }
        } finally { storage.values().forEach(ByteBufferBuilder::close); }
    }
    private boolean solid(int x,int y,int z) { return opaque[schematic.blockAt(x,y,z)]; }
    private boolean interior(int x,int y,int z) {
        return x>0 && y>0 && z>0 && x+1<schematic.width() && y+1<schematic.height() && z+1<schematic.length()
                && solid(x-1,y,z) && solid(x+1,y,z) && solid(x,y-1,z) && solid(x,y+1,z) && solid(x,y,z-1) && solid(x,y,z+1);
    }
    void draw(PoseStack pose,boolean ghost,java.util.function.Predicate<AABB> visible) {
        Matrix4f modelView=new Matrix4f(RenderSystem.getModelViewMatrix()).mul(pose.last().pose());
        for(var batch:batches) {
            if(!visible.test(batch.bounds()))continue;
            batch.type().setupRenderState();
            if(ghost) {
                RenderSystem.enableBlend();RenderSystem.defaultBlendFunc();RenderSystem.depthMask(false);
                if(batch.missing())RenderSystem.setShaderColor(1,.28f,.32f,.38f);
                else RenderSystem.setShaderColor(.45f,.85f,1,.3f);
            }
            batch.vertices().bind();
            batch.vertices().drawWithShader(modelView,RenderSystem.getProjectionMatrix(),RenderSystem.getShader());
            VertexBuffer.unbind();
            RenderSystem.setShaderColor(1,1,1,1);
            batch.type().clearRenderState();
        }
        RenderSystem.depthMask(true);
    }
    @Override public void close() { batches.forEach(b->b.vertices().close());batches.clear(); }
}
