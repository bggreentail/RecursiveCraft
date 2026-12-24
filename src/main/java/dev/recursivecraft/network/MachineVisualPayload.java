package dev.recursivecraft.network;

import dev.recursivecraft.content.AutoFarmBlockEntity;
import dev.recursivecraft.content.ChunkMinerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Full-width IDs: vanilla block-event parameters only carry a single unsigned byte. */
public record MachineVisualPayload(ResourceLocation dimension,BlockPos pos,int kind,int[] values)
        implements CustomPacketPayload {
    public static final Type<MachineVisualPayload> TYPE = new Type<>(
            ResourceLocation.fromNamespaceAndPath("recursivecraft","machine_visual"));
    public MachineVisualPayload {
        pos=pos.immutable(); values=values.clone();
        if ((kind!=0 || values.length!=1) && (kind!=1 || values.length!=18))
            throw new IllegalArgumentException("Invalid machine visual snapshot");
    }
    public static final StreamCodec<RegistryFriendlyByteBuf,MachineVisualPayload> CODEC = new StreamCodec<>() {
        @Override public MachineVisualPayload decode(RegistryFriendlyByteBuf b) {
            return new MachineVisualPayload(b.readResourceLocation(),b.readBlockPos(),b.readVarInt(),b.readVarIntArray(18));
        }
        @Override public void encode(RegistryFriendlyByteBuf b,MachineVisualPayload p) {
            b.writeResourceLocation(p.dimension()); b.writeBlockPos(p.pos());
            b.writeVarInt(p.kind()); b.writeVarIntArray(p.values());
        }
    };
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    public static void handle(MachineVisualPayload p,IPayloadContext context) {
        context.enqueueWork(() -> {
            var level=context.player().level();
            if (!level.isClientSide || !level.dimension().location().equals(p.dimension()) || !level.hasChunkAt(p.pos())) return;
            var machine=level.getBlockEntity(p.pos());
            if (p.kind()==0 && machine instanceof ChunkMinerBlockEntity miner) miner.acceptMinedVisual(p.values()[0]);
            if (p.kind()==1 && machine instanceof AutoFarmBlockEntity farm) farm.acceptBedVisual(p.values());
        });
    }
    public static void send(ServerLevel level,BlockPos pos,int kind,int[] values) {
        PacketDistributor.sendToPlayersTrackingChunk(level,new ChunkPos(pos),
                new MachineVisualPayload(level.dimension().location(),pos,kind,values));
    }
}
