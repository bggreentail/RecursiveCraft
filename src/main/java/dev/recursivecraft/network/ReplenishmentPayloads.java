package dev.recursivecraft.network;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Separate bounded intents/snapshots; the client never supplies authoritative C/I/U. */
public final class ReplenishmentPayloads {
    private ReplenishmentPayloads() {}
    public record Action(CompoundTag data) implements CustomPacketPayload {
        public static final Type<Action> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("recursivecraft","replenishment_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Action> CODEC=new StreamCodec<>() {
            public Action decode(RegistryFriendlyByteBuf b){return new Action((CompoundTag)java.util.Objects.requireNonNull(b.readNbt(NbtAccounter.create(16384))));}
            public void encode(RegistryFriendlyByteBuf b,Action v){b.writeNbt(v.data);}
        };
        public static void handle(Action v,IPayloadContext ctx){ctx.enqueueWork(()->{if(ctx.player() instanceof ServerPlayer p)dev.recursivecraft.replenishment.ReplenishmentService.action(p,v.data);});}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record State(CompoundTag data) implements CustomPacketPayload {
        public static final Type<State> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("recursivecraft","replenishment_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=new StreamCodec<>() {
            public State decode(RegistryFriendlyByteBuf b){return new State((CompoundTag)java.util.Objects.requireNonNull(b.readNbt(NbtAccounter.create(524288))));}
            public void encode(RegistryFriendlyByteBuf b,State v){b.writeNbt(v.data);}
        };
        public static void handle(State v,IPayloadContext ctx){ctx.enqueueWork(()->dev.recursivecraft.client.ReplenishmentUpgradePanel.receive(v.data));}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
}
