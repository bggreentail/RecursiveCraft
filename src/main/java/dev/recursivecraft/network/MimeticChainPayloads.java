package dev.recursivecraft.network;

import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** One short segment per server ray update; particles are created only on the client. */
public final class MimeticChainPayloads {
    private MimeticChainPayloads() { }
    public static volatile Consumer<Trace> receiver = ignored -> { };
    public record Trace(Vec3 from, Vec3 to, boolean impact) implements CustomPacketPayload {
        public static final Type<Trace> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("recursivecraft", "mimetic_chain_trace"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Trace> CODEC = new StreamCodec<>() {
            @Override public Trace decode(RegistryFriendlyByteBuf buffer) {
                return new Trace(new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()), buffer.readBoolean());
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, Trace value) {
                buffer.writeDouble(value.from.x); buffer.writeDouble(value.from.y); buffer.writeDouble(value.from.z);
                buffer.writeDouble(value.to.x); buffer.writeDouble(value.to.y); buffer.writeDouble(value.to.z);
                buffer.writeBoolean(value.impact);
            }
        };
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Trace payload, IPayloadContext context) { context.enqueueWork(() -> receiver.accept(payload)); }
    }
}
