package dev.recursivecraft.worldgen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.*;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
public final class InfectedSurfaceFeature extends Feature<NoneFeatureConfiguration>{
    public InfectedSurfaceFeature(){super(NoneFeatureConfiguration.CODEC);}
    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> c){
        var level=c.level();int x0=c.origin().getX()&~15,z0=c.origin().getZ()&~15;boolean changed=false;
        for(int x=x0;x<x0+16;x++)for(int z=z0;z<z0+16;z++){
            var p=new BlockPos(x,level.getHeight(Heightmap.Types.WORLD_SURFACE_WG,x,z)-1,z);
            var old=level.getBlockState(p);
            if(level.getBiome(p).is(InfectedIsland.BIOME)&&(old.is(Blocks.MYCELIUM)||old.is(Blocks.DIRT)||old.is(Blocks.GRASS_BLOCK))){
                var island=InfectedIslandCenters.at(c.chunkGenerator().getBiomeSource(),level.getLevel().getChunkSource().randomState(),x,z);
                double strength=island==null?0:island.strength(level.getSeed(),x,z);
                // Fade the biome perimeter as well as individual infection patches.
                boundary: for(int radius:new int[]{2,5,9,13}) {
                    for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++) {
                        if(dx==0&&dz==0)continue;
                        if(!level.getBiome(p.offset(dx*radius,0,dz*radius)).is(InfectedIsland.BIOME)) {
                            strength*=radius/15.0;break boundary;
                        }
                    }
                }
                var block=InfectedIsland.soil(strength);
                if(block!=Blocks.MYCELIUM){level.setBlock(p,block.defaultBlockState(),2);changed=true;}
            }
        }
        return changed;
    }
}
