package dev.recursivecraft.schematic;

import java.lang.reflect.Proxy;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import net.minecraft.world.level.levelgen.structure.structures.*;

/** Replays ONLY the two audited vanilla temple generators into isolated memory.
 * No live world/chunk/block-entity is exposed to generation code. */
final class ProjectionTempleRecorder {
    private ProjectionTempleRecorder() {}
    static List<net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo> record(ServerLevel level,StructurePiece original) {
        var context=StructurePieceSerializationContext.fromLevel(level);
        var tag=original.createTag(context);
        for(String key:List.copyOf(tag.getAllKeys()))if(key.startsWith("placed")||key.startsWith("hasPlaced"))tag.putBoolean(key,false);
        tag.putInt("HPos",Math.max(0,original.getBoundingBox().minY()));
        StructurePiece piece=original instanceof DesertPyramidPiece?new DesertPyramidPiece(tag):new JungleTemplePiece(tag);
        var bounds=ProjectionStructureGeometry.bounds(piece);
        Map<BlockPos,BlockState> writes=new HashMap<>();
        Map<ChunkPos,ProtoChunk> chunks=new HashMap<>();
        RandomSource random=RandomSource.create(level.getSeed()^original.getBoundingBox().getCenter().asLong());
        int ground=piece.getBoundingBox().minY()-5;
        java.util.function.Function<BlockPos,BlockState> read=p->writes.getOrDefault(p,p.getY()<=ground?Blocks.STONE.defaultBlockState():Blocks.AIR.defaultBlockState());
        WorldGenLevel isolated=(WorldGenLevel)Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(),new Class<?>[]{WorldGenLevel.class},(proxy,method,args)->{
            return switch(method.getName()) {
                case "setBlock" -> {var pos=((BlockPos)args[0]).immutable();if(bounds.isInside(pos))writes.put(pos,(BlockState)args[1]);yield true;}
                case "getBlockState" -> read.apply((BlockPos)args[0]);
                case "getFluidState" -> read.apply((BlockPos)args[0]).getFluidState();
                case "isEmptyBlock" -> read.apply((BlockPos)args[0]).isAir();
                case "getBlockEntity" -> null;
                case "getSeed" -> level.getSeed();
                case "getRandom" -> random;
                case "getMinBuildHeight" -> level.getMinBuildHeight();
                case "getMaxBuildHeight" -> level.getMaxBuildHeight();
                case "getHeight" -> level.getHeight();
                case "registryAccess" -> level.registryAccess();
                case "getChunk" -> {
                    ChunkPos cp=args[0] instanceof BlockPos p?new ChunkPos(p):new ChunkPos((int)args[0],(int)args[1]);
                    yield chunks.computeIfAbsent(cp,p->new ProtoChunk(p,UpgradeData.EMPTY,level,level.registryAccess().registryOrThrow(Registries.BIOME),null));
                }
                case "scheduleTick", "setCurrentlyGenerating" -> null;
                case "isClientSide" -> false;
                default -> throw new IllegalStateException("Unsupported isolated temple operation: "+method.getName());
            };
        });
        piece.postProcess(isolated,null,null,random,bounds,new ChunkPos(bounds.getCenter()),bounds.getCenter());
        return writes.entrySet().stream().map(e->new net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo(e.getKey(),e.getValue(),null)).toList();
    }
}
