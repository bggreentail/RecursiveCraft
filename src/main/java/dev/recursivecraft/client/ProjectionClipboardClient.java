package dev.recursivecraft.client;

import dev.recursivecraft.network.ProjectionClipboardPayloads;
import dev.recursivecraft.network.ProjectionPayloads;
import dev.recursivecraft.schematic.SchematicReader;
import java.nio.file.*;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/** Receives bounded, ordered chunks; never overwrites the server's blueprint directory. */
public final class ProjectionClipboardClient {
    private static UUID transfer;
    private static byte[] bytes;
    private static int received, generation;
    private static boolean awaiting, decoding;
    private static long requestedAt;
    public static boolean pending() { return (awaiting || decoding) && System.currentTimeMillis()-requestedAt<30000; }
    private ProjectionClipboardClient() {}
    public static void requestPaste() {
        if(pending())return;
        reset(); awaiting = true; requestedAt=System.currentTimeMillis();
        PacketDistributor.sendToServer(new ProjectionClipboardPayloads.Action(2,0,0));
    }
    public static void reset() { generation++; transfer = null; bytes = null; received = 0; awaiting = false; decoding = false; }
    public static void receive(ProjectionClipboardPayloads.Data p) {
        if (!awaiting || p.total() <= 0 || p.total() > ProjectionClipboardPayloads.MAX_BYTES) return;
        if (p.offset() == 0) { transfer = p.transfer(); bytes = new byte[p.total()]; received = 0; }
        if (!p.transfer().equals(transfer) || bytes == null || p.total() != bytes.length
                || p.offset() != received || p.bytes().length > bytes.length - received) { reset(); return; }
        System.arraycopy(p.bytes(),0,bytes,received,p.bytes().length); received += p.bytes().length;
        if (received != bytes.length) return;
        byte[] snapshot = bytes; bytes = null; awaiting = false; decoding = true;
        var mc = Minecraft.getInstance(); if (mc.level == null) return;
        var registry = mc.level.registryAccess(); int token = generation;
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            Path temp = null;
            try {
                temp = Files.createTempFile("recursivecraft-clipboard-", ".schem");
                Files.write(temp, snapshot);
                var schematic = SchematicReader.readAny(temp,registry);
                if (schematic == null) throw new IllegalStateException("蓝图无法读取");
                return schematic;
            } catch (Exception e) { throw new java.util.concurrent.CompletionException(e); }
            finally { if (temp != null) try { Files.deleteIfExists(temp); } catch (Exception ignored) {} }
        }, net.minecraft.Util.backgroundExecutor()).whenComplete((schematic,error) -> mc.execute(() -> {
            if (token != generation || mc.level == null || mc.player == null) return;
            decoding=false;
            if (error != null) { OperationFeedback.show(Component.literal("粘贴蓝图读取失败"),true); return; }
            ProjectionClientState.setGhost(schematic,p.name(),0,false,false,java.util.List.of(),p.cut());
            PacketDistributor.sendToServer(new ProjectionPayloads.RequestGap(p.name()));
        }));
    }
}
