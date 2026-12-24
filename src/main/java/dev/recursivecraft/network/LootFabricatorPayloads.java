package dev.recursivecraft.network;

import dev.recursivecraft.content.LootFabricatorBlockEntity;
import dev.recursivecraft.data.EntityScanSavedData;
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
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class LootFabricatorPayloads {
    private LootFabricatorPayloads() { }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    public record Request(long position) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(id("request_loot_fabricator"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC =
                StreamCodec.composite(ByteBufCodecs.VAR_LONG, Request::position, Request::new);
        public static void handle(Request payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) <= 64.0
                        && player.level().getBlockEntity(pos)
                                instanceof LootFabricatorBlockEntity) {
                    send(player, pos);
                }
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Select(long position, String key) implements CustomPacketPayload {
        public static final Type<Select> TYPE = new Type<>(id("select_loot_fabricator_table"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Select> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, Select::position,
                ByteBufCodecs.stringUtf8(512), Select::key,
                Select::new);
        public static void handle(Select payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > 64.0) return;
                if (player.level().getBlockEntity(pos)
                        instanceof LootFabricatorBlockEntity fabricator
                        && (payload.key().startsWith("loot_preview:")?fabricator.previewLoot(player,payload.key().substring(13)):payload.key().startsWith("structure:")?fabricator.selectStructure(player,payload.key().substring(10)):fabricator.selectLoot(player, payload.key()))) {
                    send(player, pos);
                }
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record State(
            long position, String selected,
            List<EntityScanPayloads.LootTableView> scans, net.minecraft.nbt.CompoundTag inference) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("loot_fabricator_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = new StreamCodec<>() {
            @Override public State decode(RegistryFriendlyByteBuf buffer) {
                return new State(
                        ByteBufCodecs.VAR_LONG.decode(buffer),
                        ByteBufCodecs.stringUtf8(64).decode(buffer),
                        ByteBufCodecs.collection(
                                ArrayList::new, EntityScanPayloads.LootTableView.CODEC, 4096)
                                .decode(buffer),ByteBufCodecs.COMPOUND_TAG.decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, State value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                ByteBufCodecs.stringUtf8(64).encode(buffer, value.selected());
                ByteBufCodecs.collection(
                        ArrayList::new, EntityScanPayloads.LootTableView.CODEC, 4096)
                        .encode(buffer, new ArrayList<>(value.scans()));
                ByteBufCodecs.COMPOUND_TAG.encode(buffer,value.inference());
            }
        };
        public static volatile Consumer<State> CLIENT_HANDLER = ignored -> { };
        public State { scans = List.copyOf(scans); }
        public static void handle(State payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void send(ServerPlayer player, BlockPos pos) {
        if (!(player.level().getBlockEntity(pos)
                instanceof LootFabricatorBlockEntity fabricator)) return;
        List<EntityScanPayloads.LootTableView> scans = EntityScanSavedData.get(player.getServer())
                .lootScans().stream().map(EntityScanPayloads.LootTableView::of).toList();
        PacketDistributor.sendToPlayer(player,
                new State(pos.asLong(), fabricator.selectedLootKey(), scans,fabricator.inferenceState()));
    }
}
