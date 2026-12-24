package dev.recursivecraft.worldgen;
import com.mojang.serialization.MapCodec;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.*;
import appeng.worldgen.meteorite.*;
import appeng.worldgen.meteorite.fallout.FalloutMode;
/** One native AE meteorite piece at the region's center, without AE's random skip or empty-crater roll. */
public final class InfectedMeteoriteStructure extends Structure {
    public static final MapCodec<InfectedMeteoriteStructure> CODEC=simpleCodec(InfectedMeteoriteStructure::new);
    public InfectedMeteoriteStructure(StructureSettings settings){super(settings);}
    @Override public StructureType<?> type(){return InfectedIsland.METEORITE_TYPE.get();}
    @Override public Optional<GenerationStub> findGenerationPoint(GenerationContext c){
        var island=InfectedIslandCenters.centerInChunk(c.biomeSource(),c.randomState(),c.chunkPos().x,c.chunkPos().z);
        if(island==null)return Optional.empty();
        int surface=c.chunkGenerator().getBaseHeight(island.x(),island.z(),Heightmap.Types.WORLD_SURFACE_WG,c.heightAccessor(),c.randomState());
        var center=new BlockPos(island.x(),Math.max(c.heightAccessor().getMinBuildHeight()+12,surface-5),island.z());
        return Optional.of(new GenerationStub(new BlockPos(island.x(),80,island.z()),builder->
            builder.addPiece(new InfectedMeteoritePiece(center))));
    }
}
