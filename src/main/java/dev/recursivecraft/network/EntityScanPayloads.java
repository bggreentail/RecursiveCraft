package dev.recursivecraft.network;

import dev.recursivecraft.content.MythicSpawnerBlockEntity;
import dev.recursivecraft.data.EntityScanSavedData;
import dev.recursivecraft.data.ScannedEntity;
import dev.recursivecraft.data.ScannedLootTable;
import dev.recursivecraft.data.LootTableDisplayNames;
import dev.recursivecraft.integration.spawner.MythicSpawnerCompat.StatKey;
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
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class EntityScanPayloads {
    public static final long SCANNER_SCREEN = Long.MIN_VALUE;

    private EntityScanPayloads() { }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    public record LootView(ItemStack stack, int probabilityPpm) {
        public static final StreamCodec<RegistryFriendlyByteBuf, LootView> CODEC =
                StreamCodec.composite(ItemStack.STREAM_CODEC, LootView::stack,
                        ByteBufCodecs.VAR_INT, LootView::probabilityPpm, LootView::new);
        public LootView { stack = stack.copyWithCount(1); }
    }

    public record ScanView(
            String key, String type, String name, String variant,
            String lootTable, ItemStack icon, List<LootView> loot) {
        public static final StreamCodec<RegistryFriendlyByteBuf, ScanView> CODEC = new StreamCodec<>() {
            @Override
            public ScanView decode(RegistryFriendlyByteBuf buffer) {
                return new ScanView(
                        ByteBufCodecs.stringUtf8(64).decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ByteBufCodecs.stringUtf8(1024).decode(buffer),
                        ByteBufCodecs.stringUtf8(256).decode(buffer),
                        ItemStack.STREAM_CODEC.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, LootView.CODEC, 32).decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, ScanView value) {
                ByteBufCodecs.stringUtf8(64).encode(buffer, value.key());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.type());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.name());
                ByteBufCodecs.stringUtf8(1024).encode(buffer, value.variant());
                ByteBufCodecs.stringUtf8(256).encode(buffer, value.lootTable());
                ItemStack.STREAM_CODEC.encode(buffer, value.icon());
                ByteBufCodecs.collection(ArrayList::new, LootView.CODEC, 32)
                        .encode(buffer, new ArrayList<>(value.loot()));
            }
        };

        public ScanView { loot = List.copyOf(loot); }

        static ScanView of(ScannedEntity value) {
            return new ScanView(value.key(), value.entityType().toString(), value.displayName(),
                    value.variant(), value.lootTable().toString(), value.icon(),
                    value.loot().stream().map(drop ->
                            new LootView(drop.stack(), drop.probabilityPpm())).toList());
        }
    }

    public record LootTableView(
            String key, String sourceBlock, String name,
            String lootTable, ItemStack icon, List<LootView> loot) {
        public static final StreamCodec<RegistryFriendlyByteBuf, LootTableView> CODEC =
                new StreamCodec<>() {
                    @Override
                    public LootTableView decode(RegistryFriendlyByteBuf buffer) {
                        return new LootTableView(
                                ByteBufCodecs.stringUtf8(64).decode(buffer),
                                ByteBufCodecs.stringUtf8(256).decode(buffer),
                                ByteBufCodecs.stringUtf8(256).decode(buffer),
                                ByteBufCodecs.stringUtf8(256).decode(buffer),
                                ItemStack.STREAM_CODEC.decode(buffer),
                                ByteBufCodecs.collection(ArrayList::new, LootView.CODEC, 64)
                                        .decode(buffer));
                    }

                    @Override
                    public void encode(RegistryFriendlyByteBuf buffer, LootTableView value) {
                        ByteBufCodecs.stringUtf8(64).encode(buffer, value.key());
                        ByteBufCodecs.stringUtf8(256).encode(buffer, value.sourceBlock());
                        ByteBufCodecs.stringUtf8(256).encode(buffer, value.name());
                        ByteBufCodecs.stringUtf8(256).encode(buffer, value.lootTable());
                        ItemStack.STREAM_CODEC.encode(buffer, value.icon());
                        ByteBufCodecs.collection(ArrayList::new, LootView.CODEC, 64)
                                .encode(buffer, new ArrayList<>(value.loot()));
                    }
                };

        public LootTableView { loot = List.copyOf(loot); }

        public static LootTableView of(ScannedLootTable value) {
            return new LootTableView(value.key(), value.sourceBlock().toString(),
                    LootTableDisplayNames.bilingual(value.lootTable(), value.displayName()),
                    value.lootTable().toString(), value.icon(),
                    value.loot().stream().map(drop ->
                            new LootView(drop.stack(), drop.probabilityPpm())).toList());
        }
    }

    public record RequestState(long position, boolean scanner) implements CustomPacketPayload {
        public static final Type<RequestState> TYPE = new Type<>(id("request_entity_scans"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestState> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, RequestState::position,
                ByteBufCodecs.BOOL, RequestState::scanner,
                RequestState::new);

        public static void handle(RequestState payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (context.player() instanceof ServerPlayer player) {
                    send(player, payload.position(), payload.scanner());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record ToggleSelection(long position, String key) implements CustomPacketPayload {
        public static final Type<ToggleSelection> TYPE = new Type<>(id("toggle_spawner_scan"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ToggleSelection> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, ToggleSelection::position,
                ByteBufCodecs.stringUtf8(64), ToggleSelection::key,
                ToggleSelection::new);

        public static void handle(ToggleSelection payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > 64.0) return;
                if (player.level().getBlockEntity(pos) instanceof MythicSpawnerBlockEntity spawner
                        && spawner.toggleScannedEntity(player, payload.key())) {
                    EntityScanSavedData.get(player.getServer()).refreshLoot(player,List.of(payload.key()),1);
                    send(player, payload.position(), false);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** 中键点选实体作为刷怪蛋制造目标；{@code key} 为空串表示取消（回到勾选轮转）。 */
    public record SetFabricatorTarget(long position, String key) implements CustomPacketPayload {
        public static final Type<SetFabricatorTarget> TYPE = new Type<>(id("set_fabricator_target"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SetFabricatorTarget> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_LONG, SetFabricatorTarget::position,
                        ByteBufCodecs.stringUtf8(64), SetFabricatorTarget::key,
                        SetFabricatorTarget::new);

        public static void handle(SetFabricatorTarget payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > 64.0) return;
                if (player.level().getBlockEntity(pos) instanceof MythicSpawnerBlockEntity spawner
                        && spawner.setFabricatorTarget(player, payload.key())) {
                    send(player, payload.position(), false);
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record SetSpawnerStat(long position, int statOrdinal, int target)
            implements CustomPacketPayload {
        public static final Type<SetSpawnerStat> TYPE = new Type<>(id("set_spawner_stat"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SetSpawnerStat> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_LONG, SetSpawnerStat::position,
                ByteBufCodecs.VAR_INT, SetSpawnerStat::statOrdinal,
                ByteBufCodecs.VAR_INT, SetSpawnerStat::target,
                SetSpawnerStat::new);

        public static void handle(SetSpawnerStat payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                BlockPos pos = BlockPos.of(payload.position());
                if (player.distanceToSqr(pos.getCenter()) > 64.0) return;
                StatKey[] keys = StatKey.values();
                if (payload.statOrdinal() < 0 || payload.statOrdinal() >= keys.length) return;
                StatKey key = keys[payload.statOrdinal()];
                if (key.booleanValue()) return;
                if (player.level().getBlockEntity(pos) instanceof MythicSpawnerBlockEntity spawner) {
                    spawner.planSetTarget(player, key, payload.target());
                }
            });
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record State(
            long position, boolean scanner, String focus, boolean lootFocus,
            List<ScanView> scans, List<LootTableView> lootTables,
            List<String> selected, String fabricatorTarget) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("entity_scan_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = new StreamCodec<>() {
            @Override
            public State decode(RegistryFriendlyByteBuf buffer) {
                return new State(ByteBufCodecs.VAR_LONG.decode(buffer), ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.stringUtf8(64).decode(buffer), ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, ScanView.CODEC, 4096).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, LootTableView.CODEC, 4096).decode(buffer),
                        ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(64), 256).decode(buffer),
                        ByteBufCodecs.stringUtf8(64).decode(buffer));
            }

            @Override
            public void encode(RegistryFriendlyByteBuf buffer, State value) {
                ByteBufCodecs.VAR_LONG.encode(buffer, value.position());
                ByteBufCodecs.BOOL.encode(buffer, value.scanner());
                ByteBufCodecs.stringUtf8(64).encode(buffer, value.focus());
                ByteBufCodecs.BOOL.encode(buffer, value.lootFocus());
                ByteBufCodecs.collection(ArrayList::new, ScanView.CODEC, 4096)
                        .encode(buffer, new ArrayList<>(value.scans()));
                ByteBufCodecs.collection(ArrayList::new, LootTableView.CODEC, 4096)
                        .encode(buffer, new ArrayList<>(value.lootTables()));
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.stringUtf8(64), 256)
                        .encode(buffer, new ArrayList<>(value.selected()));
                ByteBufCodecs.stringUtf8(64).encode(buffer, value.fabricatorTarget());
            }
        };
        public static volatile Consumer<State> CLIENT_HANDLER = ignored -> { };

        public State {
            scans = List.copyOf(scans);
            lootTables = List.copyOf(lootTables);
            selected = List.copyOf(selected);
            fabricatorTarget = fabricatorTarget == null ? "" : fabricatorTarget;
        }

        public static void handle(State payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void send(ServerPlayer player, long position, boolean scanner) {
        List<String> selected = List.of();
        String fabricatorTarget = "";
        if (!scanner && position != SCANNER_SCREEN
                && player.level().getBlockEntity(BlockPos.of(position)) instanceof MythicSpawnerBlockEntity spawner) {
            selected = spawner.selectedScans();
            fabricatorTarget = spawner.fabricatorTargetKey();
        }
        EntityScanSavedData library = EntityScanSavedData.get(player.getServer());
        library.refreshLoot(player,selected,1);
        List<ScanView> scans = library.scans().stream()
                .map(ScanView::of).toList();
        List<LootTableView> lootTables = library.lootScans().stream()
                .map(LootTableView::of).toList();
        boolean lootFocus = scanner && library.latestWasLoot() && !lootTables.isEmpty();
        String focus = lootFocus ? library.latestLootScanKey() : library.latestScanKey();
        if (focus.isBlank() && !scans.isEmpty()) focus = scans.get(scans.size() - 1).key();
        if (focus.isBlank() && !lootTables.isEmpty()) {
            focus = lootTables.get(lootTables.size() - 1).key();
            lootFocus = true;
        }
        PacketDistributor.sendToPlayer(player,
                new State(position, scanner, focus, lootFocus, scans, lootTables, selected,
                        fabricatorTarget));
    }
}
