package dev.recursivecraft.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class RecipeEditorPayloads {
    private RecipeEditorPayloads() { }
    public record Action(String operation, String id, long revision, String json) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(ResourceLocation.parse("recursivecraft:recipe_editor_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(16), Action::operation, ByteBufCodecs.stringUtf8(256), Action::id,
                ByteBufCodecs.VAR_LONG, Action::revision, ByteBufCodecs.stringUtf8(65536), Action::json, Action::new);
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Action p, IPayloadContext c) { c.enqueueWork(() -> {
            if (c.player() instanceof ServerPlayer player) dev.recursivecraft.recipe.WorldRecipeService.action(player, p);
        }); }
    }
    public record Batch(long revision, String json) implements CustomPacketPayload {
        public static final Type<Batch> TYPE = new Type<>(ResourceLocation.parse("recursivecraft:recipe_editor_batch"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Batch> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Batch::revision, ByteBufCodecs.stringUtf8(dev.recursivecraft.recipe.RecipeEditorBatch.MAX_CHARS), Batch::json, Batch::new);
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Batch p, IPayloadContext c) { c.enqueueWork(() -> {
            if (c.player() instanceof ServerPlayer player) dev.recursivecraft.recipe.WorldRecipeService.batch(player, p);
        }); }
    }
    public record State(String catalog, boolean open, String message) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ResourceLocation.parse("recursivecraft:recipe_editor_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = StreamCodec.composite(
                ByteBufCodecs.stringUtf8(1_000_000), State::catalog, ByteBufCodecs.BOOL, State::open,
                ByteBufCodecs.stringUtf8(4096), State::message, State::new);
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(State p, IPayloadContext c) { c.enqueueWork(() -> dev.recursivecraft.client.RecipeEditorClient.receive(p)); }
    }
}
