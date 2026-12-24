package dev.recursivecraft.network;

import java.util.*;
import dev.recursivecraft.content.*;
import dev.recursivecraft.runtime.MossBusLinkService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Ctrl intent only; the server discovers and validates every target itself. */
public record ContainerPlannerLinkPayload(BlockHitResult hit,UUID plannerId,boolean remove) implements CustomPacketPayload {
    public static final Type<ContainerPlannerLinkPayload> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:planner_link_similar"));
    public static final StreamCodec<RegistryFriendlyByteBuf,ContainerPlannerLinkPayload> CODEC=StreamCodec.of((b,p)->{
        b.writeBlockHitResult(p.hit);b.writeUUID(p.plannerId);b.writeBoolean(p.remove);
    },b->new ContainerPlannerLinkPayload(b.readBlockHitResult(),b.readUUID(),b.readBoolean()));
    private static final Map<ServerPlayer,Integer> LAST=new WeakHashMap<>();
    public static void handle(ContainerPlannerLinkPayload p,IPayloadContext context){context.enqueueWork(()->{
        if(!(context.player() instanceof ServerPlayer player)||MossBusLinkService.active(player))return;
        int now=player.server.getTickCount();if(now-LAST.getOrDefault(player,now-4)<4)return;LAST.put(player,now);
        var planner=ContainerPlannerBlockEntity.bound(player,MossBusLinkAccess.held(player));
        if(planner==null||!planner.identity().equals(p.plannerId)||!planner.canUse(player)||!MossBusLinkService.validHit(player,p.hit))return;
        planner.connectSimilar(player,p.hit.getBlockPos(),p.hit.getDirection(),p.remove);
    });}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
