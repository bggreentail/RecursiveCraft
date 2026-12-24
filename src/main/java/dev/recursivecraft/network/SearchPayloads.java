package dev.recursivecraft.network;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class SearchPayloads {
    private SearchPayloads() {
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }
    public record Mappings(long version,int index,int total,String json) implements CustomPacketPayload {
        public static final Type<Mappings> TYPE=new Type<>(id("search_mappings"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Mappings> CODEC=new StreamCodec<>(){
            @Override public Mappings decode(RegistryFriendlyByteBuf buf){return new Mappings(buf.readVarLong(),buf.readVarInt(),buf.readVarInt(),buf.readUtf(dev.recursivecraft.search.SearchMappingTransfer.CHUNK));}
            @Override public void encode(RegistryFriendlyByteBuf buf,Mappings value){buf.writeVarLong(value.version);buf.writeVarInt(value.index);buf.writeVarInt(value.total);buf.writeUtf(value.json,dev.recursivecraft.search.SearchMappingTransfer.CHUNK);}
        };
        public static volatile Consumer<Mappings> CLIENT_HANDLER=ignored->{};
        public static void handle(Mappings payload,IPayloadContext context){context.enqueueWork(()->CLIENT_HANDLER.accept(payload));}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }

    public record EatenFoods(boolean replace, List<String> items) implements CustomPacketPayload {
        public static final Type<EatenFoods> TYPE = new Type<>(id("eaten_foods"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EatenFoods> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, EatenFoods::replace,
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(256), 16_384),
                EatenFoods::items,
                EatenFoods::new);
        public static volatile Consumer<EatenFoods> CLIENT_HANDLER = ignored -> { };

        public EatenFoods { items = List.copyOf(items); }

        public static void handle(EatenFoods payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
