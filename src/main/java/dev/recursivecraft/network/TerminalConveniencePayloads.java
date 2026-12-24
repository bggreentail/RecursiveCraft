package dev.recursivecraft.network;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import dev.recursivecraft.runtime.TerminalConvenienceService;

public final class TerminalConveniencePayloads {
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("recursivecraft", path); }

    public record PickBlock(BlockPos pos) implements CustomPacketPayload {
        public static final Type<PickBlock> TYPE = new Type<>(id("pick_block"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PickBlock> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, PickBlock::pos, PickBlock::new);
        public static void handle(PickBlock payload, IPayloadContext context) {
            context.enqueueWork(() -> { if(context.player() instanceof ServerPlayer player)
                TerminalConvenienceService.pick(player, payload.pos()); });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RequestRecent(int menuId) implements CustomPacketPayload {
        public static final Type<RequestRecent> TYPE = new Type<>(id("request_recent_crafts"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestRecent> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, RequestRecent::menuId, RequestRecent::new);
        public static void handle(RequestRecent payload, IPayloadContext context) {
            context.enqueueWork(() -> { if(context.player() instanceof ServerPlayer player)
                TerminalConvenienceService.sendRecent(player, payload.menuId()); });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Recent(int menuId, List<String> items) implements CustomPacketPayload {
        public static final Type<Recent> TYPE = new Type<>(id("recent_crafts"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Recent> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Recent::menuId,
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(8192), 16), Recent::items,
                Recent::new);
        public static volatile Consumer<Recent> CLIENT_HANDLER = ignored -> { };
        public Recent { items = List.copyOf(items); }
        public static void handle(Recent payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
