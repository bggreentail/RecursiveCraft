package dev.recursivecraft.worldgen;

import appeng.core.definitions.AEBlocks;
import appeng.worldgen.meteorite.*;
import appeng.worldgen.meteorite.fallout.FalloutMode;
import dev.recursivecraft.content.ModContent;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/** Saves its own piece type so deferred neighboring chunks also receive infected materials after reload. */
public final class InfectedMeteoritePiece extends StructurePiece {
    private final MeteoriteStructurePiece nativePiece;
    private static final class Native extends MeteoriteStructurePiece {
        Native(BlockPos pos){super(pos,6.5F,CraterType.NORMAL,FalloutMode.DEFAULT,false,false);}
    }
    public InfectedMeteoritePiece(BlockPos pos){this(new Native(pos));}
    private InfectedMeteoritePiece(MeteoriteStructurePiece piece){super(InfectedIsland.METEORITE_PIECE.get(),0,piece.getBoundingBox());nativePiece=piece;}
    public InfectedMeteoritePiece(StructurePieceSerializationContext context,CompoundTag tag){
        super(InfectedIsland.METEORITE_PIECE.get(),tag);nativePiece=new MeteoriteStructurePiece(tag.getCompound("Native"));
    }
    public PlacedMeteoriteSettings getSettings(){return nativePiece.getSettings();}
    @Override protected void addAdditionalSaveData(StructurePieceSerializationContext context,CompoundTag tag){tag.put("Native",nativePiece.createTag(context));}
    public static Block replacement(BlockState s){
        if(s.is(AEBlocks.QUARTZ_BLOCK.block()))return ModContent.MOSS_BLOCK.get();
        if(s.is(AEBlocks.FLAWLESS_BUDDING_QUARTZ.block()))return ModContent.MOSS_MOTHER_ROCK.get();
        if(s.is(AEBlocks.FLAWED_BUDDING_QUARTZ.block()))return ModContent.FLAWED_MOSS_MOTHER_ROCK.get();
        if(s.is(AEBlocks.CHIPPED_BUDDING_QUARTZ.block()))return ModContent.CHIPPED_MOSS_MOTHER_ROCK.get();
        if(s.is(AEBlocks.DAMAGED_BUDDING_QUARTZ.block()))return ModContent.DAMAGED_MOSS_MOTHER_ROCK.get();
        if(s.is(AEBlocks.SMALL_QUARTZ_BUD.block()))return ModContent.SMALL_MOSS_BUD.get();
        if(s.is(AEBlocks.MEDIUM_QUARTZ_BUD.block()))return ModContent.MEDIUM_MOSS_BUD.get();
        if(s.is(AEBlocks.LARGE_QUARTZ_BUD.block()))return ModContent.LARGE_MOSS_BUD.get();
        if(s.is(AEBlocks.QUARTZ_CLUSTER.block()))return ModContent.MOSS_CLUSTER.get();
        return null;
    }
    @Override public void postProcess(WorldGenLevel level,StructureManager manager,ChunkGenerator generator,RandomSource random,BoundingBox box,ChunkPos chunk,BlockPos pos){
        nativePiece.postProcess(level,manager,generator,random,box,chunk,pos);
        var center=getSettings().getPos();
        for(var p:BlockPos.betweenClosed(center.offset(-9,-9,-9),center.offset(9,9,9))){
            if(!box.isInside(p))continue;
            var state=level.getBlockState(p);var replacement=replacement(state);
            if(replacement!=null)level.setBlock(p,replacement.withPropertiesOf(state),2);
        }
    }
}
