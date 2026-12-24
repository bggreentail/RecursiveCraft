package dev.recursivecraft.worldgen;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.MossBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Native moss fertilization, using the same native patch recipe with infected state providers. */
public final class InfectedMossBlock extends MossBlock {
    public static final MapCodec<MossBlock> CODEC=simpleCodec(InfectedMossBlock::new);
    public InfectedMossBlock(Properties properties){super(properties);}
    @Override public MapCodec<MossBlock> codec(){return CODEC;}
    @Override public void performBonemeal(ServerLevel level,RandomSource random,BlockPos pos,BlockState state){
        level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE)
                .getHolder(InfectedIsland.featureKey("infected_moss_patch_bonemeal"))
                .ifPresent(feature->feature.value().place(level,level.getChunkSource().getGenerator(),random,pos.above()));
    }
}
