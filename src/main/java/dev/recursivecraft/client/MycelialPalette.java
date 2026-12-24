package dev.recursivecraft.client;

import com.mojang.blaze3d.platform.NativeImage;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.data.ModelData;

/** Cached, face-aware host palette. Never samples the screen or reads pixels back from the GPU. */
final class MycelialPalette {
    private record Key(BlockState state,Direction face,ModelData data){}
    private static final Map<Key,Integer> COLORS=new LinkedHashMap<>(64,.75f,true);
    private static final Map<ResourceLocation,int[]> PIXELS=new HashMap<>();
    static int color(BlockPos pos,Direction face){
        var mc=Minecraft.getInstance();var level=mc.level;if(level==null)return 0x70857F;
        var state=level.getBlockState(pos);var model=mc.getBlockRenderer().getBlockModel(state);
        try{
            var supplied=level.getModelDataManager().getAt(pos);
            var data=model.getModelData(level,pos,state,supplied==null?ModelData.EMPTY:supplied);
            var key=new Key(state,face,data);var cached=COLORS.get(key);if(cached!=null)return cached;
            var histogram=new double[512];var random=RandomSource.create(42);boolean tinted=false;
            for(var layer:model.getRenderTypes(state,random,data)){
                var quads=new ArrayList<>(model.getQuads(state,face,RandomSource.create(42),data,layer));
                for(var q:model.getQuads(state,null,RandomSource.create(42),data,layer))if(q.getDirection()==face)quads.add(q);
                for(var q:quads){
                    tinted|=q.isTinted();
                    int tint=q.isTinted()?mc.getBlockColors().getColor(state,level,pos,q.getTintIndex()):0xFFFFFF;
                    add(histogram,pixels(q.getSprite()),tint,area(q.getVertices()));
                }
            }
            if(Arrays.stream(histogram).sum()==0)add(histogram,pixels(model.getParticleIcon(data)),0xFFFFFF,1);
            int value=dominant(histogram);if(COLORS.size()>=512)COLORS.remove(COLORS.keySet().iterator().next());
            // Tinted blocks can depend on biome/position; do not cache their final color globally.
            if(!tinted)COLORS.put(key,value);return value;
        }catch(RuntimeException ignored){return 0x70857F;}
    }
    private static double area(int[] v){
        int stride=v.length/4;if(stride<3)return 1;
        double ax=Float.intBitsToFloat(v[stride])-Float.intBitsToFloat(v[0]),ay=Float.intBitsToFloat(v[stride+1])-Float.intBitsToFloat(v[1]),az=Float.intBitsToFloat(v[stride+2])-Float.intBitsToFloat(v[2]);
        double bx=Float.intBitsToFloat(v[3*stride])-Float.intBitsToFloat(v[0]),by=Float.intBitsToFloat(v[3*stride+1])-Float.intBitsToFloat(v[1]),bz=Float.intBitsToFloat(v[3*stride+2])-Float.intBitsToFloat(v[2]);
        return Math.max(.001,Math.sqrt(Math.pow(ay*bz-az*by,2)+Math.pow(az*bx-ax*bz,2)+Math.pow(ax*by-ay*bx,2)));
    }
    private static int[] pixels(TextureAtlasSprite sprite){
        return PIXELS.computeIfAbsent(sprite.contents().name(),id->{
            var path=id.withPath("textures/"+id.getPath()+".png");
            try(var in=Minecraft.getInstance().getResourceManager().open(path);var image=NativeImage.read(in)){
                int w=Math.min(image.getWidth(),sprite.contents().width()),h=Math.min(image.getHeight(),sprite.contents().height());
                var result=new ArrayList<Integer>();int step=Math.max(1,Math.max(w,h)/24);
                for(int y=0;y<h;y+=step)for(int x=0;x<w;x+=step){int c=image.getPixelRGBA(x,y);if((c>>>24)>=192)result.add((c&255)<<16|(c>>>8&255)<<8|(c>>>16&255));}
                return result.stream().mapToInt(Integer::intValue).toArray();
            }catch(Exception ignored){return new int[0];}
        });
    }
    static void add(double[] bins,int[] pixels,int tint,double area){
        for(int c:pixels){int r=(c>>16&255)*(tint>>16&255)/255,g=(c>>8&255)*(tint>>8&255)/255,b=(c&255)*(tint&255)/255;
            int max=Math.max(r,Math.max(g,b)),min=Math.min(r,Math.min(g,b));
            double weight=max>230&&max-min>85?.15:1; // Small bright status lamps should not dominate the shell.
            if(max<22)weight*=.25;
            bins[(r>>5)*64+(g>>5)*8+(b>>5)]+=area*weight/Math.max(1,pixels.length);
        }
    }
    static int dominant(double[] bins){
        int best=-1;double score=0;
        for(int i=0;i<bins.length;i++)if(bins[i]>score){score=bins[i];best=i;}
        return best<0?0x70857F:((best/64*32+16)<<16)|((best/8%8*32+16)<<8)|(best%8*32+16);
    }
    static int blend(int a,int b,double amount){
        int r=(int)((a>>16&255)*(1-amount)+(b>>16&255)*amount),g=(int)((a>>8&255)*(1-amount)+(b>>8&255)*amount),blue=(int)((a&255)*(1-amount)+(b&255)*amount);
        return r<<16|g<<8|blue;
    }
    static void release(){COLORS.clear();PIXELS.clear();}
    private MycelialPalette(){}
}
