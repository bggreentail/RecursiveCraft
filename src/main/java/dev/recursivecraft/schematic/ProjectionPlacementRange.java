package dev.recursivecraft.schematic;

import java.util.function.BiPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;

/** A shifted hologram is reachable when its footprint overlaps a nearby loaded chunk. */
public final class ProjectionPlacementRange {
    private ProjectionPlacementRange() {}

    public static boolean permits(ServerPlayer player, BlockPos anchor, Schematic schematic) {
        var level=player.serverLevel();
        long top=(long)anchor.getY()+schematic.height()-1;
        if(top<level.getMinBuildHeight() || anchor.getY()>=level.getMaxBuildHeight())return false;
        return overlapsNearbyLoadedChunks(player.blockPosition(),anchor,schematic.width(),schematic.length(),
                (x,z)->level.hasChunkAt(new BlockPos(x<<4,player.getBlockY(),z<<4)));
    }

    static boolean overlapsNearbyLoadedChunks(BlockPos player,BlockPos anchor,int width,int length,
            BiPredicate<Integer,Integer> loaded) {
        long minX=anchor.getX(),maxX=minX+width-1L;
        long minZ=anchor.getZ(),maxZ=minZ+length-1L;
        int playerChunkX=player.getX()>>4,playerChunkZ=player.getZ()>>4;
        for(int x=playerChunkX-1;x<=playerChunkX+1;x++) {
            long chunkMinX=(long)x<<4;
            if(maxX<chunkMinX || minX>chunkMinX+15)continue;
            for(int z=playerChunkZ-1;z<=playerChunkZ+1;z++) {
                long chunkMinZ=(long)z<<4;
                if(maxZ>=chunkMinZ && minZ<=chunkMinZ+15 && loaded.test(x,z))return true;
            }
        }
        return false;
    }
}
