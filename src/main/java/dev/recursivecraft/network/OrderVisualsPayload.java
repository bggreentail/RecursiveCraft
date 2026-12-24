package dev.recursivecraft.network;

import java.util.*;
import java.util.function.Consumer;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Actual server receipts and a short-lived snapshot of the owner's working machines. */
public record OrderVisualsPayload(List<Activity> activities) implements CustomPacketPayload {
    public record Activity(UUID order, int step, long returned, long totalReturned,
                           String dimension, long position, String block, boolean active) { }
    public static final Type<OrderVisualsPayload> TYPE = new Type<>(ResourceLocation.parse("recursivecraft:order_visuals"));
    private static final StreamCodec<RegistryFriendlyByteBuf,Activity> ENTRY = new StreamCodec<>() {
        public Activity decode(RegistryFriendlyByteBuf b) {
            return new Activity(UUIDUtil.STREAM_CODEC.decode(b),b.readVarInt(),b.readVarLong(),b.readVarLong(),
                    b.readUtf(256),b.readLong(),b.readUtf(256),b.readBoolean());
        }
        public void encode(RegistryFriendlyByteBuf b,Activity a) {
            UUIDUtil.STREAM_CODEC.encode(b,a.order());b.writeVarInt(a.step());b.writeVarLong(a.returned());
            b.writeVarLong(a.totalReturned());b.writeUtf(a.dimension(),256);b.writeLong(a.position());
            b.writeUtf(a.block(),256);b.writeBoolean(a.active());
        }
    };
    public static final StreamCodec<RegistryFriendlyByteBuf,OrderVisualsPayload> CODEC =
            ByteBufCodecs.collection(ArrayList::new,ENTRY,256).map(OrderVisualsPayload::new, value -> new ArrayList<>(value.activities()));
    public static volatile Consumer<OrderVisualsPayload> CLIENT_HANDLER = ignored -> { };
    public OrderVisualsPayload { activities = List.copyOf(activities); }
    public static void handle(OrderVisualsPayload value,IPayloadContext context) {
        context.enqueueWork(() -> CLIENT_HANDLER.accept(value));
    }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
