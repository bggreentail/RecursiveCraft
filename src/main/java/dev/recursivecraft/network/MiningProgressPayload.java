package dev.recursivecraft.network;
import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
public record MiningProgressPayload(String name,long completed,long total,boolean active) implements CustomPacketPayload {
    public static final Type<MiningProgressPayload> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:mining_progress"));
    public static final StreamCodec<RegistryFriendlyByteBuf,MiningProgressPayload> CODEC=StreamCodec.composite(ByteBufCodecs.stringUtf8(256),MiningProgressPayload::name,ByteBufCodecs.VAR_LONG,MiningProgressPayload::completed,ByteBufCodecs.VAR_LONG,MiningProgressPayload::total,ByteBufCodecs.BOOL,MiningProgressPayload::active,MiningProgressPayload::new);
    public static Consumer<MiningProgressPayload> CLIENT_HANDLER=p->{};
    public static void handle(MiningProgressPayload p,IPayloadContext c){c.enqueueWork(()->CLIENT_HANDLER.accept(p));}
    public static void send(ServerPlayer p,String name,long done,long total,boolean active){PacketDistributor.sendToPlayer(p,new MiningProgressPayload(name,done,total,active));}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
