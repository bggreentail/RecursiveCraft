package dev.recursivecraft.network;

import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server-confirmed binding result, separate from chat and background operation notices. */
public record BindingFeedbackPayload(Component title,Component detail,Component location,boolean failed)
        implements CustomPacketPayload {
    public static final Type<BindingFeedbackPayload> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:binding_feedback"));
    public static final StreamCodec<RegistryFriendlyByteBuf,BindingFeedbackPayload> CODEC=StreamCodec.composite(
            ComponentSerialization.STREAM_CODEC,BindingFeedbackPayload::title,
            ComponentSerialization.STREAM_CODEC,BindingFeedbackPayload::detail,
            ComponentSerialization.STREAM_CODEC,BindingFeedbackPayload::location,
            ByteBufCodecs.BOOL,BindingFeedbackPayload::failed,BindingFeedbackPayload::new);
    public static volatile Consumer<BindingFeedbackPayload> CLIENT_HANDLER=ignored->{};
    public static void handle(BindingFeedbackPayload payload,IPayloadContext context){
        context.enqueueWork(()->CLIENT_HANDLER.accept(payload));
    }
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
