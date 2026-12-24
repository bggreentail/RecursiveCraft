package dev.recursivecraft.network;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** On-demand stock for the node picker; stale responses cannot reorder a different popup. */
public final class PlanningAlternativeInventory {
    private PlanningAlternativeInventory() { }
    public record Request(int node,String token) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("recursivecraft","alternative_stock_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Request::node,ByteBufCodecs.stringUtf8(64),Request::token,Request::new);
        public static void handle(Request request,IPayloadContext context) {
            context.enqueueWork(() -> {
                if(context.player() instanceof ServerPlayer player)
                    dev.recursivecraft.runtime.TerminalService.requestAlternativeStock(player,request.node(),request.token());
            });
        }
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record Response(int node,String token,List<CraftlinePayloads.ResourceAmount> amounts) implements CustomPacketPayload {
        public Response { amounts=List.copyOf(amounts); }
        public static final Type<Response> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("recursivecraft","alternative_stock_response"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Response> CODEC=StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Response::node,ByteBufCodecs.stringUtf8(64),Response::token,
                ByteBufCodecs.collection(ArrayList::new,CraftlinePayloads.ResourceAmount.CODEC,128),Response::amounts,Response::new);
        public static void handle(Response response,IPayloadContext context) {
            context.enqueueWork(() -> {
                if(net.minecraft.client.Minecraft.getInstance().screen instanceof dev.recursivecraft.client.CraftlineTerminalScreen screen)
                    screen.receiveAlternativeStock(response);
            });
        }
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
}
