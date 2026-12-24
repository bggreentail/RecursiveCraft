package dev.recursivecraft.network;

import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Visual item models only: no client or server world inventory is created by this packet. */
public record WorldInteractionVisualPayload(BlockPos position,List<ItemStack> stacks,boolean output) implements CustomPacketPayload {
    public static final Type<WorldInteractionVisualPayload> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:world_interaction_visual"));
    public static Consumer<WorldInteractionVisualPayload> CLIENT_HANDLER=p->{};
    public static final StreamCodec<RegistryFriendlyByteBuf,WorldInteractionVisualPayload> CODEC=StreamCodec.of((buf,p)->{
        buf.writeBlockPos(p.position);buf.writeBoolean(p.output);buf.writeVarInt(Math.min(12,p.stacks.size()));
        for(int i=0;i<Math.min(12,p.stacks.size());i++)ItemStack.STREAM_CODEC.encode(buf,p.stacks.get(i));
    },buf->{var pos=buf.readBlockPos();boolean output=buf.readBoolean();int size=buf.readVarInt();if(size<0||size>12)throw new IllegalArgumentException("World visual limit");var stacks=new java.util.ArrayList<ItemStack>();for(int i=0;i<size;i++)stacks.add(ItemStack.STREAM_CODEC.decode(buf));return new WorldInteractionVisualPayload(pos,stacks,output);});
    public static void handle(WorldInteractionVisualPayload p,IPayloadContext c){c.enqueueWork(()->CLIENT_HANDLER.accept(p));}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
