package dev.recursivecraft.network;

import java.util.List;
import java.util.ArrayList;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Small targeting snapshot; never sends sampled loot or entity NBT. */
public record ScannerViewPayload(ResourceLocation dimension, List<Target> targets,
                                 int done, int total, int failed, boolean active) implements CustomPacketPayload {
    public record Target(int id, UUID uuid, boolean known) { }
    public static final Type<ScannerViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(
            "recursivecraft", "scanner_view"));
    public static Consumer<ScannerViewPayload> CLIENT_HANDLER = ignored -> { };
    public ScannerViewPayload {
        targets = List.copyOf(targets);
        if (targets.size() > 256 || done < 0 || total < done || failed < 0 || failed > done)
            throw new IllegalArgumentException("Invalid scanner snapshot");
    }
    public static final StreamCodec<RegistryFriendlyByteBuf, ScannerViewPayload> CODEC = new StreamCodec<>() {
        public ScannerViewPayload decode(RegistryFriendlyByteBuf b) {
            var dimension = b.readResourceLocation();
            int count = b.readVarInt();
            if (count < 0 || count > 256) throw new IllegalArgumentException("Too many scanner targets");
            List<Target> targets = new ArrayList<>(count);
            for (int i=0;i<count;i++) targets.add(new Target(b.readVarInt(), b.readUUID(), b.readBoolean()));
            return new ScannerViewPayload(dimension, targets, b.readVarInt(), b.readVarInt(),
                    b.readVarInt(), b.readBoolean());
        }
        public void encode(RegistryFriendlyByteBuf b, ScannerViewPayload v) {
            b.writeResourceLocation(v.dimension()); b.writeVarInt(v.targets().size());
            for (var t:v.targets()) { b.writeVarInt(t.id()); b.writeUUID(t.uuid()); b.writeBoolean(t.known()); }
            b.writeVarInt(v.done()); b.writeVarInt(v.total()); b.writeVarInt(v.failed()); b.writeBoolean(v.active());
        }
    };
    public static void handle(ScannerViewPayload v, IPayloadContext c) {
        c.enqueueWork(() -> CLIENT_HANDLER.accept(v));
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
