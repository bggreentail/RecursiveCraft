package dev.recursivecraft.worldgen;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.configurations.GeodeConfiguration;
import net.minecraft.world.level.levelgen.structure.*;
import java.util.Optional;

/** A real structure start/piece makes the naturally shaped geode locatable by vanilla and compasses. */
public final class InfectedGeodeStructure extends Structure {
    public static final MapCodec<InfectedGeodeStructure> CODEC=simpleCodec(InfectedGeodeStructure::new);
    public InfectedGeodeStructure(StructureSettings settings){super(settings);}
    @Override public StructureType<?> type(){return InfectedIsland.GEODE_TYPE.get();}
    @Override public Optional<GenerationStub> findGenerationPoint(GenerationContext c){
        int x=c.chunkPos().getMinBlockX()+c.random().nextInt(16),z=c.chunkPos().getMinBlockZ()+c.random().nextInt(16);
        if(!c.biomeSource().getNoiseBiome(x>>2,20,z>>2,c.randomState().sampler()).is(InfectedIsland.BIOME))return Optional.empty();
        int floor=c.heightAccessor().getMinBuildHeight()+16;
        int roof=Math.min(24,c.chunkGenerator().getBaseHeight(x,z,Heightmap.Types.OCEAN_FLOOR_WG,c.heightAccessor(),c.randomState())-20);
        if(roof<floor)return Optional.empty();
        var pos=new BlockPos(x,floor+c.random().nextInt(roof-floor+1),z);
        var config=(GeodeConfiguration)c.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getOrThrow(InfectedIsland.featureKey("infected_moss_geode")).config();
        var piece=InfectedGeodePiece.plan(c,pos,config);
        return piece==null?Optional.empty():Optional.of(new GenerationStub(pos,builder->builder.addPiece(piece)));
    }
}
