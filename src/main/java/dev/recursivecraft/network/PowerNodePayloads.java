package dev.recursivecraft.network;

import dev.recursivecraft.content.PowerNodeMenu;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class PowerNodePayloads {
    public record Action(int menu,String action,String text,int value) implements CustomPacketPayload {
        public static final Type<Action> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:power_node_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Action> CODEC=StreamCodec.composite(ByteBufCodecs.VAR_INT,Action::menu,ByteBufCodecs.stringUtf8(24),Action::action,ByteBufCodecs.stringUtf8(192),Action::text,ByteBufCodecs.VAR_INT,Action::value,Action::new);
        public void handle(IPayloadContext c){c.enqueueWork(()->{if(c.player().containerMenu instanceof PowerNodeMenu m&&m.containerId==menu&&m.stillValid(c.player())){m.node.configure(action,text,value);m.sendState();}});}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
    public record State(int menu,CompoundTag data) implements CustomPacketPayload {
        public static final Type<State> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:power_node_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf,State> CODEC=StreamCodec.composite(ByteBufCodecs.VAR_INT,State::menu,ByteBufCodecs.COMPOUND_TAG,State::data,State::new);
        public void handle(IPayloadContext c){c.enqueueWork(()->dev.recursivecraft.client.PowerNodeScreen.receive(this));}
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    }
}
