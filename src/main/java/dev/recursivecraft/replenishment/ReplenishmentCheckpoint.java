package dev.recursivecraft.replenishment;

import java.io.IOException;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.LevelResource;

/** Save methods can swallow I/O errors: commit requires verified persisted participants, not a boolean alone. */
public final class ReplenishmentCheckpoint {
    private ReplenishmentCheckpoint() {}
    public static void saveAndVerify(MinecraftServer server,ReplenishmentSavedData data,Set<UUID> owners,Collection<BlockEntity> sources)throws IOException {
        data.checkpoint=UUID.randomUUID();data.setDirty();
        var expectedData=data.save(new CompoundTag(),server.registryAccess()).copy();
        var inventories=new LinkedHashMap<UUID,ListTag>();
        for(var id:owners){var player=server.getPlayerList().getPlayer(id);if(player!=null)inventories.put(id,player.getInventory().save(new ListTag()));}
        var blocks=new IdentityHashMap<BlockEntity,CompoundTag>();
        for(var be:sources){be.setChanged();var tag=be.saveWithFullMetadata(server.registryAccess());tag.putBoolean("keepPacked",false);blocks.put(be,tag.copy());}
        if(!server.saveEverything(false,true,true))throw new IOException("World checkpoint rejected");
        net.neoforged.neoforge.common.IOUtilities.waitUntilIOWorkerComplete();
        var worldFile=server.getWorldPath(LevelResource.ROOT).resolve("data/recursivecraft_replenishment.dat");
        requireSame(expectedData,NbtIo.readCompressed(worldFile,NbtAccounter.create(256L*1024*1024)).getCompound("data"),"world demand ledger");
        force(worldFile);
        requireSame(expectedData,data.save(new CompoundTag(),server.registryAccess()),"live demand ledger changed during save");
        for(var e:inventories.entrySet()) {
            var file=server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(e.getKey()+".dat");
            var stored=NbtIo.readCompressed(file,NbtAccounter.create(32L*1024*1024));
            if(!e.getValue().equals(stored.getList("Inventory",Tag.TAG_COMPOUND)))throw new IOException("Player inventory checkpoint mismatch: "+e.getKey());
            force(file);
            var player=server.getPlayerList().getPlayer(e.getKey());
            if(player==null || !e.getValue().equals(player.getInventory().save(new ListTag())))throw new IOException("Player changed during checkpoint: "+e.getKey());
        }
        var chunks=new HashMap<String,CompoundTag>();
        for(var e:blocks.entrySet()) {
            var be=e.getKey();if(!(be.getLevel() instanceof ServerLevel level))throw new IOException("Source is no longer in server world");
            var pos=new ChunkPos(be.getBlockPos());var key=level.dimension().location()+"/"+pos.toLong();var chunk=chunks.get(key);
            if(chunk==null) {
                try{chunk=level.getChunkSource().chunkMap.read(pos).join().orElseThrow(()->new IOException("Source chunk not persisted"));}
                catch(java.util.concurrent.CompletionException failure){throw new IOException("Source chunk read failed",failure);}
                chunks.put(key,chunk);
            }
            CompoundTag saved=null;
            for(Tag t:chunk.getList("block_entities",Tag.TAG_COMPOUND)){var block=(CompoundTag)t;if(block.getInt("x")==be.getBlockPos().getX() && block.getInt("y")==be.getBlockPos().getY() && block.getInt("z")==be.getBlockPos().getZ()){saved=block;break;}}
            requireSame(e.getValue(),saved,"AE source block "+be.getBlockPos());
            var live=be.saveWithFullMetadata(server.registryAccess());live.putBoolean("keepPacked",false);requireSame(e.getValue(),live,"live source changed during checkpoint");
        }
    }
    public static void requireSame(CompoundTag expected,CompoundTag actual,String participant)throws IOException {
        if(actual==null || !expected.equals(actual))throw new IOException("Checkpoint mismatch: "+participant);
    }
    private static void force(java.nio.file.Path path)throws IOException{try(var channel=java.nio.channels.FileChannel.open(path,java.nio.file.StandardOpenOption.WRITE)){channel.force(true);}}
}
