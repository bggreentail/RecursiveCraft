package dev.recursivecraft.worldgen;
import dev.recursivecraft.content.ModContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.*;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
/** At most one existing mother rock per successful rare chunk attempt; never carves a cave. */
public final class CaveMotherRockFeature extends Feature<NoneFeatureConfiguration>{
    public static final int CHUNK_CHANCE=16;
    public CaveMotherRockFeature(){super(NoneFeatureConfiguration.CODEC);}
    public static boolean eligible(WorldGenLevel level,BlockPos p){
        int top=level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG,p.getX(),p.getZ());
        if(p.getY()>top-16||!level.getBiome(new BlockPos(p.getX(),top,p.getZ())).is(InfectedIsland.BIOME)||!level.getBlockState(p).is(BlockTags.BASE_STONE_OVERWORLD))return false;
        for(var d:Direction.values()){
            var q=p.relative(d);
            if(level.isEmptyBlock(q)&&!level.canSeeSky(q))return true;
        }
        return false;
    }
    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> c){
        if(c.random().nextInt(CHUNK_CHANCE)!=0)return false;
        var level=c.level();BlockPos selected=null;int found=0;
        int x0=c.origin().getX()&~15,z0=c.origin().getZ()&~15;
        for(int attempt=0;attempt<8;attempt++){
            int x=x0+c.random().nextInt(16),z=z0+c.random().nextInt(16);
            for(int y=Math.max(level.getMinBuildHeight()+8,-56);y<=40;y++){
                var p=new BlockPos(x,y,z);
                if(eligible(level,p)&&c.random().nextInt(++found)==0)selected=p;
            }
        }
        return selected!=null&&level.setBlock(selected,ModContent.MOSS_MOTHER_ROCK.get().defaultBlockState(),2);
    }
}
