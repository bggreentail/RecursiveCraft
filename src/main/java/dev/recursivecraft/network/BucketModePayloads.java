package dev.recursivecraft.network;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
public final class BucketModePayloads {
    public record Action(String action) implements CustomPacketPayload {
        public static final Type<Action> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:bucket_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Action> CODEC=ByteBufCodecs.stringUtf8(16).map(Action::new,Action::action).cast();
        public static void handle(Action p,IPayloadContext c){c.enqueueWork(()->{if(c.player() instanceof ServerPlayer s)dev.recursivecraft.runtime.BucketModeService.act(s,p.action);});}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record State(boolean active,boolean placing,String fluid) implements CustomPacketPayload {
        public static final Type<State> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:bucket_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.composite(ByteBufCodecs.BOOL,State::active,ByteBufCodecs.BOOL,State::placing,ByteBufCodecs.stringUtf8(256),State::fluid,State::new);
        public static java.util.function.Consumer<State> CLIENT_HANDLER=p->{};
        public static void handle(State p,IPayloadContext c){c.enqueueWork(()->CLIENT_HANDLER.accept(p));}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
}
