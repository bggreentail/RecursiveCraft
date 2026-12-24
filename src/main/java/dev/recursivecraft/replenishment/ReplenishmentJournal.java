package dev.recursivecraft.replenishment;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

/** A durable checkpoint fence. An interrupted cross-store checkpoint is NEVER replayed automatically. */
public final class ReplenishmentJournal {
    private final Path path;
    private final Set<UUID> pending = new HashSet<>();
    public ReplenishmentJournal(Path path) throws IOException {
        this.path=path;
        if(Files.exists(path)) {
            var lines=Files.readAllLines(path,StandardCharsets.UTF_8);
            if(lines.isEmpty() || !Set.of("PENDING","COMMITTED").contains(lines.getFirst()))throw new IOException("Invalid checkpoint; manual audit required");
            if(lines.getFirst().equals("PENDING")) {
                for(String line:lines.subList(1,lines.size())) pending.add(UUID.fromString(line));
                if(pending.isEmpty())throw new IOException("Pending checkpoint has no ownership record");
            }
        }
    }
    public Set<UUID> pending() {return Set.copyOf(pending);}
    public void begin(Collection<UUID> owners) throws IOException {
        if(!pending.isEmpty())throw new IOException("Interrupted replenishment checkpoint requires operator reconciliation");
        pending.addAll(owners); write("PENDING\n"+String.join("\n",pending.stream().map(UUID::toString).sorted().toList()));
    }
    public void complete() throws IOException {write("COMMITTED\n");pending.clear();}
    private void write(String content) throws IOException {
        Files.createDirectories(path.getParent()); var tmp=path.resolveSibling(path.getFileName()+".tmp");
        try(var channel=FileChannel.open(tmp,StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING,StandardOpenOption.WRITE)) {
            var buffer=ByteBuffer.wrap(content.getBytes(StandardCharsets.UTF_8));while(buffer.hasRemaining())channel.write(buffer);channel.force(true);
        }
        Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }
    public static Path path(MinecraftServer server) {return server.getWorldPath(LevelResource.ROOT).resolve("data/recursivecraft_replenishment.checkpoint");}
}
