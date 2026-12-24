package dev.recursivecraft.network;

import dev.recursivecraft.content.MossBusEndpoint;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class MossBusLinkPayloads {
    private MossBusLinkPayloads(){}
    public record Action(int serial,boolean exit,BlockHitResult hit,boolean chain,boolean remove) implements CustomPacketPayload {
        public static final Type<Action> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:moss_link_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Action> CODEC=StreamCodec.of((b,p)->{
            b.writeVarInt(p.serial);b.writeBoolean(p.exit);b.writeBlockHitResult(p.hit);b.writeBoolean(p.chain);b.writeBoolean(p.remove);
        },b->new Action(b.readVarInt(),b.readBoolean(),b.readBlockHitResult(),b.readBoolean(),b.readBoolean()));
        public static void handle(Action p,IPayloadContext context){context.enqueueWork(()->{if(context.player() instanceof ServerPlayer player)dev.recursivecraft.runtime.MossBusLinkService.act(player,p);});}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record State(int serial,boolean active,BlockPos source,int side,List<MossBusEndpoint> targets,List<MossBusEndpoint> adjacent,String message,boolean failed) implements CustomPacketPayload {
        public State {targets=List.copyOf(targets);adjacent=List.copyOf(adjacent);}
        public static final Type<State> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:moss_link_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.of((b,p)->{
            b.writeVarInt(p.serial);b.writeBoolean(p.active);b.writeBlockPos(p.source);b.writeByte(p.side);write(b,p.targets);write(b,p.adjacent);b.writeUtf(p.message,128);b.writeBoolean(p.failed);
        },b->new State(b.readVarInt(),b.readBoolean(),b.readBlockPos(),b.readByte(),read(b,64),read(b,6),b.readUtf(128),b.readBoolean()));
        public static java.util.function.Consumer<State> CLIENT_HANDLER=ignored->{};
        public static void handle(State p,IPayloadContext context){context.enqueueWork(()->CLIENT_HANDLER.accept(p));}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    private static void write(RegistryFriendlyByteBuf b,List<MossBusEndpoint> targets){b.writeVarInt(targets.size());for(var e:targets){b.writeBlockPos(e.pos());b.writeByte(e.face().ordinal());b.writeResourceLocation(e.block());}}
    private static List<MossBusEndpoint> read(RegistryFriendlyByteBuf b,int max){
        int size=b.readVarInt();if(size<0||size>max)throw new IllegalArgumentException("Too many interface targets");var list=new ArrayList<MossBusEndpoint>();
        for(int i=0;i<size;i++){var pos=b.readBlockPos();int face=b.readByte();if(face<0||face>=6)throw new IllegalArgumentException("Invalid face");list.add(new MossBusEndpoint(pos,Direction.values()[face],b.readResourceLocation()));}return list;
    }
}
