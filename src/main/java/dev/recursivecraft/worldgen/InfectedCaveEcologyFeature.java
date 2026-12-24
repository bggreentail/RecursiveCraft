package dev.recursivecraft.worldgen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.*;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;
/** Recolors the actual vanilla lush-cave vegetation after its native features run. */
public final class InfectedCaveEcologyFeature extends Feature<NoneFeatureConfiguration> {
    public InfectedCaveEcologyFeature(){super(NoneFeatureConfiguration.CODEC);}
    public static Block replacement(BlockState s){
        if(s.is(Blocks.MOSS_BLOCK))return InfectedIsland.MOSS.get();
        if(s.is(Blocks.MOSS_CARPET))return InfectedIsland.CARPET.get();
        if(s.is(Blocks.HANGING_ROOTS))return InfectedIsland.ROOTS.get();
        if(s.is(Blocks.SPORE_BLOSSOM))return InfectedIsland.BLOSSOM.get();
        if(s.is(Blocks.CAVE_VINES))return InfectedIsland.VINES.get();
        if(s.is(Blocks.CAVE_VINES_PLANT))return InfectedIsland.VINES_BODY.get();
        return null;
    }
    @Override public boolean place(FeaturePlaceContext<NoneFeatureConfiguration> c){
        var level=c.level();int x0=c.origin().getX()&~15,z0=c.origin().getZ()&~15;boolean changed=false;
        var p=new BlockPos.MutableBlockPos();
        for(int x=x0;x<x0+16;x++)for(int z=z0;z<z0+16;z++){
            int top=Math.min(48,level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG,x,z)-12);
            for(int y=level.getMinBuildHeight()+5;y<=top;y++){
                p.set(x,y,z);var state=level.getBlockState(p);var block=replacement(state);
                // Native roots normally come from the surface azalea-tree feature, which
                // is excluded on mushroom islands. Add sparse supported ceiling roots here.
                if(block==null&&state.isAir()&&c.random().nextInt(48)==0
                        &&InfectedIsland.ROOTS.get().defaultBlockState().canSurvive(level,p))block=InfectedIsland.ROOTS.get();
                if(block==null||!level.getBiome(p).is(InfectedIsland.CAVE))continue;
                level.setBlock(p,block.withPropertiesOf(state),2);changed=true;
            }
        }
        return changed;
    }
}
