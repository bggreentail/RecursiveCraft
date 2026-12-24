package dev.recursivecraft.worldgen;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HugeMushroomBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.*;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

public final class InfectedMushroomFeature extends Feature<NoneFeatureConfiguration>{
    private final boolean gold;
    public InfectedMushroomFeature(boolean gold){super(NoneFeatureConfiguration.CODEC);this.gold=gold;}
    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> c){return grow(c.level(),c.random(),c.origin(),gold);}
    public static boolean grow(WorldGenLevel level,RandomSource random,BlockPos origin,boolean gold){
        if(!level.getBlockState(origin.below()).is(BlockTags.MUSHROOM_GROW_BLOCK))return false;
        var shape=new Shape();int type=random.nextInt(5),h=7+random.nextInt(4);
        Block main=gold?InfectedIsland.GOLD.get():InfectedIsland.GREEN.get();
        if(type==0){
            shape.stem(0,0,h+2,1,2);shape.cap(1,0,h+2,5,4,main,3);
            for(int x=-3;x<=0;x++)shape.put(x,4,0,InfectedIsland.STEM.get());
            shape.stem(-3,0,6,0,1);shape.cap(-3,0,6,3,3,InfectedIsland.GOLD.get(),1);
        }else if(type==1){
            shape.stem(0,-1,h,0,2);shape.cap(0,-1,h,4,4,main,2);
            shape.stem(4,3,5,0,1);shape.cap(4,3,5,3,2,InfectedIsland.GOLD.get(),1);
            shape.stem(-4,3,3,0,1);shape.cap(-4,3,3,2,2,main,1);
        }else{shape.stem(0,0,h,1,2);shape.cap(1,0,h,5+random.nextInt(2),5,main,1);}
        for(var e:shape.blocks.entrySet()){
            var p=origin.offset(e.getKey());
            if(p.getY()>=level.getMaxBuildHeight()-1||!level.ensureCanWrite(p))return false;
            var state=level.getBlockState(p);
            if(!state.isAir()&&!state.canBeReplaced()&&!state.is(BlockTags.LEAVES))return false;
            if(e.getKey().getY()==0&&!level.getBlockState(p.below()).is(BlockTags.MUSHROOM_GROW_BLOCK))return false;
        }
        for(var e:shape.blocks.entrySet()){
            BlockState state=e.getValue().defaultBlockState();
            for(var d:Direction.values())state=state.setValue(net.minecraft.world.level.block.MultifaceBlock.getFaceProperty(d),!shape.blocks.containsKey(e.getKey().relative(d)));
            if(e.getValue()!=InfectedIsland.STEM.get())state=state.setValue(HugeMushroomBlock.DOWN,false);
            level.setBlock(origin.offset(e.getKey()),state,2);
        }
        return true;
    }
    private static final class Shape{
        final Map<BlockPos,Block> blocks=new LinkedHashMap<>();
        void put(int x,int y,int z,Block b){blocks.put(new BlockPos(x,y,z),b);}
        void stem(int x,int z,int height,int bend,int width){
            for(int y=0;y<=height;y++){
                int shift=y>height*2/3?bend:0;
                for(int dx=0;dx<width;dx++)for(int dz=0;dz<width;dz++)put(x+dx+shift,y,z+dz,InfectedIsland.STEM.get());
                if(shift!=0&&y==height*2/3+1)for(int dx=0;dx<width+bend;dx++)for(int dz=0;dz<width;dz++)put(x+dx,y,z+dz,InfectedIsland.STEM.get());
            }
        }
        void cap(int cx,int cz,int y,int rx,int rz,Block block,int dome){
            for(int x=-rx;x<=rx;x++)for(int z=-rz;z<=rz;z++){
                double a=Math.atan2(z,x),r=1+.04*Math.sin(a*3)+.025*Math.cos(a*5);
                double q=(x*x/(double)(rx*rx)+z*z/(double)(rz*rz))/(r*r);if(q>1.05)continue;
                int top=y+(int)Math.round(dome*(1-q));
                for(int yy=q>.7?y-1:y;yy<=top;yy++)put(cx+x,yy,cz+z,block);
            }
        }
    }
}
