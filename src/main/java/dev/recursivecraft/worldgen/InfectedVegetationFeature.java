package dev.recursivecraft.worldgen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.*;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
public final class InfectedVegetationFeature extends Feature<NoneFeatureConfiguration>{
    public InfectedVegetationFeature(){super(NoneFeatureConfiguration.CODEC);}
    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> c){
        var level=c.level();var p=c.origin();boolean changed=false;
        if(InfectedIsland.infected(level.getSeed(),p.getX(),p.getZ()))
            changed=InfectedMushroomFeature.grow(level,c.random(),p,c.random().nextInt(5)==0);
        else{
            var key=ResourceKey.create(Registries.CONFIGURED_FEATURE,ResourceLocation.withDefaultNamespace("mushroom_island_vegetation"));
            changed=level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolderOrThrow(key).value().place(level,c.chunkGenerator(),c.random(),p);
        }
        for(int n=0;n<16;n++){
            int x=(p.getX()&~15)+c.random().nextInt(16),z=(p.getZ()&~15)+c.random().nextInt(16);
            var q=new BlockPos(x,level.getHeight(Heightmap.Types.MOTION_BLOCKING,x,z),z);
            if(!level.getBiome(q).is(InfectedIsland.BIOME)||!level.isEmptyBlock(q)||!InfectedIsland.isInfectedSoil(level.getBlockState(q.below())))continue;
            var state=n%3==0?(c.random().nextBoolean()?InfectedIsland.GREEN_SMALL:InfectedIsland.GOLD_SMALL).get().defaultBlockState():InfectedIsland.VEIN.get().defaultBlockState().setValue(MultifaceBlock.getFaceProperty(Direction.DOWN),true);
            if(state.canSurvive(level,q)){level.setBlock(q,state,2);changed=true;}
        }
        return changed;
    }
}
