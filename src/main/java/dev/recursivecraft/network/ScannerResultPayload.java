package dev.recursivecraft.network;

import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ScannerResultPayload(ResourceLocation dimension,String name,boolean success) implements CustomPacketPayload {
    public static final Type<ScannerResultPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("recursivecraft","scanner_result"));
    public static Consumer<ScannerResultPayload> CLIENT_HANDLER=ignored->{};
    public static final StreamCodec<RegistryFriendlyByteBuf,ScannerResultPayload> CODEC=new StreamCodec<>() {
        public ScannerResultPayload decode(RegistryFriendlyByteBuf b) {return new ScannerResultPayload(b.readResourceLocation(),b.readUtf(256),b.readBoolean());}
        public void encode(RegistryFriendlyByteBuf b,ScannerResultPayload v) {b.writeResourceLocation(v.dimension());b.writeUtf(v.name(),256);b.writeBoolean(v.success());}
    };
    public static void handle(ScannerResultPayload value,IPayloadContext context) {context.enqueueWork(()->CLIENT_HANDLER.accept(value));}
    @Override public Type<? extends CustomPacketPayload> type() {return TYPE;}
}
