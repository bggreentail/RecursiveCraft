package dev.recursivecraft.network;

import dev.recursivecraft.runtime.TouhouAltarService;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.network.*;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class TouhouAltarPayloads {
    public record Action(long position,String action,String recipe,int count) implements CustomPacketPayload {
        public static final Type<Action> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:touhou_altar_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Action> CODEC=StreamCodec.composite(ByteBufCodecs.VAR_LONG,Action::position,ByteBufCodecs.stringUtf8(16),Action::action,ByteBufCodecs.stringUtf8(256),Action::recipe,ByteBufCodecs.VAR_INT,Action::count,Action::new);
        public Type<? extends CustomPacketPayload> type(){return TYPE;}
        public static void handle(Action a,IPayloadContext context){context.enqueueWork(()->{if(context.player() instanceof ServerPlayer p)TouhouAltarService.handle(p,a);});}
    }
    public record Entry(String recipe,String name,ItemStack icon,float power,List<ItemStack> ingredients) {
        public static final StreamCodec<RegistryFriendlyByteBuf,Entry> CODEC=new StreamCodec<>(){
            public Entry decode(RegistryFriendlyByteBuf b){return new Entry(b.readUtf(256),b.readUtf(256),ItemStack.OPTIONAL_STREAM_CODEC.decode(b),b.readFloat(),ByteBufCodecs.collection(ArrayList::new,ItemStack.OPTIONAL_STREAM_CODEC,6).decode(b));}
            public void encode(RegistryFriendlyByteBuf b,Entry e){b.writeUtf(e.recipe,256);b.writeUtf(e.name,256);ItemStack.OPTIONAL_STREAM_CODEC.encode(b,e.icon);b.writeFloat(e.power);ByteBufCodecs.collection(ArrayList::new,ItemStack.OPTIONAL_STREAM_CODEC,6).encode(b,new ArrayList<>(e.ingredients));}
        };
    }
    public record State(long position,float power,List<Entry> entries,String status,boolean busy) implements CustomPacketPayload {
        public static final Type<State> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:touhou_altar_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.composite(ByteBufCodecs.VAR_LONG,State::position,ByteBufCodecs.FLOAT,State::power,ByteBufCodecs.collection(ArrayList::new,Entry.CODEC,64),State::entries,ByteBufCodecs.stringUtf8(512),State::status,ByteBufCodecs.BOOL,State::busy,State::new);
        public static Consumer<State> CLIENT_HANDLER=ignored->{};
        public Type<? extends CustomPacketPayload> type(){return TYPE;}
        public static void handle(State a,IPayloadContext context){context.enqueueWork(()->CLIENT_HANDLER.accept(a));}
    }
}
