package dev.recursivecraft.network;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record MycelialPayload(CompoundTag data) implements CustomPacketPayload {
    public static final Type<MycelialPayload> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:mycelium"));
    public static final StreamCodec<RegistryFriendlyByteBuf,MycelialPayload> CODEC=new StreamCodec<>(){
        public MycelialPayload decode(RegistryFriendlyByteBuf b){return new MycelialPayload(b.readNbt());}
        public void encode(RegistryFriendlyByteBuf b,MycelialPayload p){b.writeNbt(p.data);}
    };
    public static Consumer<MycelialPayload> CLIENT_HANDLER=p->{};
    public static void handle(MycelialPayload p,IPayloadContext c){c.enqueueWork(()->CLIENT_HANDLER.accept(p));}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
