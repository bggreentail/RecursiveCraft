package dev.recursivecraft.network;

import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.ToolBagData;
import dev.recursivecraft.content.ToolBagItem;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server-authoritative tool-bag storage and wheel selection packets. */
public final class ToolBagPayloads {
    private ToolBagPayloads() { }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    public record Open(boolean wheel) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(id("tool_bag_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC =
                StreamCodec.composite(ByteBufCodecs.BOOL, Open::wheel, Open::new);
        public static void handle(Open payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                ItemStack bag = firstBag(player);
                if (bag.isEmpty()) {
                    player.displayClientMessage(Component.translatable(
                            "error.recursivecraft.tool_bag.not_found"), true);
                    return;
                }
                open(player, bag, payload.wheel());
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Action(UUID id, String action, int index, int playerSlot)
            implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(ToolBagPayloads.id("tool_bag_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Action::id,
                ByteBufCodecs.stringUtf8(24), Action::action,
                ByteBufCodecs.VAR_INT, Action::index,
                ByteBufCodecs.VAR_INT, Action::playerSlot,
                Action::new);

        public static void handle(Action payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                ItemStack bag = findBag(player, payload.id());
                if (bag.isEmpty()) return;
                ToolBagData data = ToolBagData.load(bag, player.registryAccess());
                boolean refresh = true;
                switch (payload.action()) {
                    case "insert" -> {
                        if (payload.playerSlot() < 0
                                || payload.playerSlot() >= player.getInventory().items.size()) return;
                        ItemStack source = player.getInventory().items.get(payload.playerSlot());
                        if (!ToolBagItem.canStore(source)) {
                            player.displayClientMessage(Component.translatable(
                                    "error.recursivecraft.tool_bag.not_tool"), true);
                            return;
                        }
                        if (data.insert(source, ToolBagItem.fixedSlot(source))) source.setCount(0);
                    }
                    case "extract" -> {
                        ItemStack removed = data.remove(payload.index());
                        if (!removed.isEmpty() && !player.getInventory().add(removed)) {
                            player.drop(removed, false);
                        }
                    }
                    case "favorite" -> {
                        boolean changed = data.toggleFavorite(payload.index());
                        if (!changed && !data.favorites().contains(payload.index())) {
                            player.displayClientMessage(Component.translatable(
                                    "error.recursivecraft.tool_bag.favorite_limit",
                                    ToolBagData.MAX_FAVORITES), true);
                        }
                    }
                    case "auto" -> data.toggleAutoSwitch();
                    case "priority" -> data.cyclePriority();
                    case "silk" -> data.setPriority(data.priority() == 1 ? 0 : 1);
                    case "fortune" -> data.setPriority(data.priority() == 2 ? 0 : 2);
                    case "activate" -> data.select(payload.index());
                    case "select" -> {
                        data.select(payload.index());
                        refresh = false;
                    }
                    default -> { return; }
                }
                data.save(bag, player.registryAccess());
                player.getInventory().setChanged();
                if (refresh) sendState(player, data, false);
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record State(
            UUID id,
            boolean wheel,
            List<ItemStack> fixed,
            List<ItemStack> extras,
            List<Integer> favorites,
            boolean autoSwitch,
            int priority,
            int selected) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ToolBagPayloads.id("tool_bag_state"));
        private static final StreamCodec<RegistryFriendlyByteBuf, List<ItemStack>> STACKS =
                ByteBufCodecs.collection(ArrayList::new, ItemStack.OPTIONAL_STREAM_CODEC, 8192);
        private static final StreamCodec<RegistryFriendlyByteBuf, List<Integer>> INTS =
                ByteBufCodecs.collection(ArrayList::new, ByteBufCodecs.VAR_INT, 128);
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC = new StreamCodec<>() {
            @Override public State decode(RegistryFriendlyByteBuf buffer) {
                return new State(
                        UUIDUtil.STREAM_CODEC.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        STACKS.decode(buffer), STACKS.decode(buffer), INTS.decode(buffer),
                        ByteBufCodecs.BOOL.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer),
                        ByteBufCodecs.VAR_INT.decode(buffer));
            }
            @Override public void encode(RegistryFriendlyByteBuf buffer, State value) {
                UUIDUtil.STREAM_CODEC.encode(buffer, value.id());
                ByteBufCodecs.BOOL.encode(buffer, value.wheel());
                STACKS.encode(buffer, value.fixed());
                STACKS.encode(buffer, value.extras());
                INTS.encode(buffer, value.favorites());
                ByteBufCodecs.BOOL.encode(buffer, value.autoSwitch());
                ByteBufCodecs.VAR_INT.encode(buffer, value.priority());
                ByteBufCodecs.VAR_INT.encode(buffer, value.selected());
            }
        };
        public static volatile Consumer<State> CLIENT_HANDLER = ignored -> { };
        public State {
            fixed = fixed.stream().map(ItemStack::copy).toList();
            extras = extras.stream().map(ItemStack::copy).toList();
            favorites = List.copyOf(favorites);
        }
        public static void handle(State payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void open(ServerPlayer player, ItemStack bag, boolean wheel) {
        if (!bag.is(ModContent.TOOL_BAG.get())) return;
        ToolBagData data = ToolBagData.load(bag, player.registryAccess());
        data.save(bag, player.registryAccess());
        player.getInventory().setChanged();
        sendState(player, data, wheel);
    }

    private static void sendState(ServerPlayer player, ToolBagData data, boolean wheel) {
        PacketDistributor.sendToPlayer(player, new State(
                data.id(), wheel, data.fixed(), data.extras(),
                new ArrayList<>(data.favorites()), data.autoSwitch(),
                data.priority(), data.selectedIndex()));
    }

    private static ItemStack firstBag(ServerPlayer player) {
        if (player.getMainHandItem().is(ModContent.TOOL_BAG.get())) return player.getMainHandItem();
        if (player.getOffhandItem().is(ModContent.TOOL_BAG.get())) return player.getOffhandItem();
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(ModContent.TOOL_BAG.get())) return stack;
        }
        return ItemStack.EMPTY;
    }

    private static ItemStack findBag(ServerPlayer player, UUID id) {
        for (ItemStack stack : player.getInventory().items) {
            if (matches(stack, id, player)) return stack;
        }
        for (ItemStack stack : player.getInventory().offhand) {
            if (matches(stack, id, player)) return stack;
        }
        return ItemStack.EMPTY;
    }

    private static boolean matches(ItemStack stack, UUID id, ServerPlayer player) {
        return stack.is(ModContent.TOOL_BAG.get())
                && ToolBagData.load(stack, player.registryAccess()).id().equals(id);
    }
}
