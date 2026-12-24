package dev.recursivecraft.network;

import dev.recursivecraft.content.FarmRetentionMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Configuration intent is bound to the current native menu and server-owned key. */
public record FarmRetentionPayload(int containerId,int index,int minimum) implements CustomPacketPayload {
    public static final Type<FarmRetentionPayload> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:farm_retention_minimum"));
    public static final StreamCodec<RegistryFriendlyByteBuf,FarmRetentionPayload> CODEC=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,FarmRetentionPayload::containerId,ByteBufCodecs.VAR_INT,FarmRetentionPayload::index,
            ByteBufCodecs.VAR_INT,FarmRetentionPayload::minimum,FarmRetentionPayload::new);
    public static void handle(FarmRetentionPayload payload,IPayloadContext context) {
        context.enqueueWork(()->{
            if(context.player().containerMenu instanceof FarmRetentionMenu menu&&menu.containerId==payload.containerId())
                menu.setMinimum(context.player(),payload.index(),payload.minimum());
        });
    }
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
