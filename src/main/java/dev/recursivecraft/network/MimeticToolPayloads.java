package dev.recursivecraft.network;

import dev.recursivecraft.content.MimeticToolData;
import dev.recursivecraft.content.MimeticToolItem;
import dev.recursivecraft.content.ModContent;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server validates inventory moves and returns the complete item-owned state. */
public final class MimeticToolPayloads {
    private MimeticToolPayloads() { }
    private static ResourceLocation id(String value) { return ResourceLocation.fromNamespaceAndPath("recursivecraft", value); }
    public record Open(boolean requested) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(id("mimetic_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.composite(ByteBufCodecs.BOOL, Open::requested, Open::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Open payload, IPayloadContext context) { context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            ItemStack host = player.getMainHandItem();
            if (!host.is(ModContent.MIMETIC_TOOL.get())) return;
            MimeticToolData data = MimeticToolData.load(host, player.registryAccess());
            dev.recursivecraft.runtime.MimeticToolRuntime.saveAndRefresh(player, host, data);
            int hostSlot = player.getInventory().selected;
            player.openMenu(new net.minecraft.world.SimpleMenuProvider(
                    (containerId, inventory, owner) -> new dev.recursivecraft.content.MimeticToolMenu(
                            containerId, inventory, hostSlot, data.id, host.copy()), Component.literal("拟态菌械")),
                    buffer -> { buffer.writeVarInt(hostSlot); buffer.writeUUID(data.id); ItemStack.STREAM_CODEC.encode(buffer, host); });
        }); }
    }
    public record Action(UUID id, String action, int index) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(MimeticToolPayloads.id("mimetic_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Action::id, ByteBufCodecs.stringUtf8(32), Action::action,
                ByteBufCodecs.VAR_INT, Action::index, Action::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Action payload, IPayloadContext context) { context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            ItemStack host = player.getMainHandItem();
            if (!host.is(ModContent.MIMETIC_TOOL.get())) return;
            MimeticToolData data = MimeticToolData.load(host, player.registryAccess());
            if (!data.id.equals(payload.id()) || !(player.containerMenu instanceof dev.recursivecraft.content.MimeticToolMenu menu)
                    || !menu.matches(data.id) || !menu.stillValid(player)) return;
            boolean changed = false;
            switch (payload.action()) {
                case "mark" -> {
                    if (payload.index() < 0 || payload.index() >= data.capacity() || data.tools.get(payload.index()).isEmpty()) break;
                    data.marked.set(payload.index(), !data.marked(payload.index())); changed = true;
                }
                case "combat_lock" -> { data.combatLock = !data.combatLock; changed = true; }
                case "protect" -> { data.protect = !data.protect; changed = true; }
                case "upgrade_toggle" -> {
                    if (payload.index() < 0 || payload.index() >= MimeticToolData.Upgrade.values().length) break;
                    var upgrade = MimeticToolData.Upgrade.values()[payload.index()];
                    if (!data.has(upgrade) || upgrade.chainStage > 1 || upgrade == MimeticToolData.Upgrade.GROWTH
                            && data.active(upgrade) && data.hasOverflow()) break;
                    data.enabledUpgrades ^= upgrade.bit(); changed = true;
                }
                case "silk_add" -> {
                    if (!(player.containerMenu instanceof dev.recursivecraft.content.MimeticToolMenu) || !(player.containerMenu.getCarried().getItem() instanceof BlockItem block)) break;
                    String key = BuiltInRegistries.ITEM.getKey(block).toString();
                    if (data.silkOnly.size() < 128 && !data.silkOnly.contains(key)) {
                        data.silkOnly.add(key); changed = true;
                    }
                    ItemStack cursor = player.containerMenu.getCarried();
                    player.getInventory().add(cursor);
                    player.containerMenu.setCarried(cursor.isEmpty() ? ItemStack.EMPTY : cursor);
                    player.containerMenu.broadcastChanges();
                }
                case "silk_remove" -> {
                    if (payload.index() >= 0 && payload.index() < data.silkOnly.size()) {
                        data.silkOnly.remove(payload.index()); changed = true;
                    }
                }
                case "mining_order" -> {
                    data.miningOrder = dev.recursivecraft.runtime.ToolPriorities.decodeMining(payload.index());
                    data.miningPriority = data.miningOrder[0]; changed = true;
                }
                case "combat_order" -> {
                    data.combatOrder = dev.recursivecraft.runtime.ToolPriorities.decode(payload.index(), 3);
                    data.combatPriority = data.combatOrder[0]; changed = true;
                }
                case "use_order" -> {
                    data.useOrder = dev.recursivecraft.runtime.ToolPriorities.decode(payload.index(), 5); changed = true;
                }
                default -> { return; }
            }
            if (changed) {
                dev.recursivecraft.runtime.MimeticToolRuntime.saveAndRefresh(player, host, data);
                player.getInventory().setChanged(); player.containerMenu.broadcastChanges();
            }
            if (player.containerMenu instanceof dev.recursivecraft.content.MimeticToolMenu current) current.refreshFromHost();
            send(player, host);
        }); }
    }
    /** Opt-in attribute choice is validated against the tools currently inside this item. */
    public record SetAttribute(UUID id, String attributeId, boolean enabled) implements CustomPacketPayload {
        public static final Type<SetAttribute> TYPE = new Type<>(MimeticToolPayloads.id("mimetic_attribute_set"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SetAttribute> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, SetAttribute::id, ByteBufCodecs.stringUtf8(128), SetAttribute::attributeId,
                ByteBufCodecs.BOOL, SetAttribute::enabled, SetAttribute::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(SetAttribute payload, IPayloadContext context) { context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            ItemStack host = player.getMainHandItem();
            if (!host.is(ModContent.MIMETIC_TOOL.get())) return;
            MimeticToolData data = MimeticToolData.load(host, player.registryAccess());
            if (!data.id.equals(payload.id()) || !data.has(MimeticToolData.Upgrade.SYNTHESIS)
                    || !(player.containerMenu instanceof dev.recursivecraft.content.MimeticToolMenu menu)
                    || !menu.matches(data.id) || !menu.stillValid(player)) return;
            ResourceLocation key = ResourceLocation.tryParse(payload.attributeId());
            if (key == null) return;
            var kind = dev.recursivecraft.runtime.MimeticToolRuntime.availableAttributes(data).stream()
                    .filter(attribute -> attribute.unwrapKey().map(value -> value.location().equals(key)).orElse(false))
                    .findFirst().orElse(null);
            if (kind == null || payload.enabled()
                    && !dev.recursivecraft.runtime.MimeticToolRuntime.supportsOptimal(player, kind)) return;
            if (payload.enabled()) {
                if (!data.inheritedAttributes.contains(key.toString())) {
                    if (data.inheritedAttributes.size() >= 64) return;
                    data.inheritedAttributes.add(key.toString());
                }
            } else data.inheritedAttributes.remove(key.toString());
            dev.recursivecraft.runtime.MimeticToolRuntime.saveAndRefresh(player, host, data);
            player.getInventory().setChanged(); player.containerMenu.broadcastChanges();
            if (player.containerMenu instanceof dev.recursivecraft.content.MimeticToolMenu current) current.refreshFromHost();
            send(player, host);
        }); }
    }
    /** JEI ghost item: a type marker, never an inventory transfer. */
    public record MarkSilk(UUID id, String itemId) implements CustomPacketPayload {
        public static final Type<MarkSilk> TYPE = new Type<>(MimeticToolPayloads.id("mimetic_mark_silk"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MarkSilk> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, MarkSilk::id, ByteBufCodecs.stringUtf8(128), MarkSilk::itemId, MarkSilk::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(MarkSilk payload, IPayloadContext context) { context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            if (!(player.containerMenu instanceof dev.recursivecraft.content.MimeticToolMenu)) return;
            ItemStack host = player.getMainHandItem();
            if (!host.is(ModContent.MIMETIC_TOOL.get())) return;
            MimeticToolData data = MimeticToolData.load(host, player.registryAccess());
            if (!data.id.equals(payload.id()) || !(player.containerMenu instanceof dev.recursivecraft.content.MimeticToolMenu menu)
                    || !menu.matches(data.id) || !menu.stillValid(player)) return;
            ResourceLocation itemId = ResourceLocation.tryParse(payload.itemId());
            if (itemId == null || !(BuiltInRegistries.ITEM.get(itemId) instanceof BlockItem)
                    || data.silkOnly.size() >= 128 || data.silkOnly.contains(itemId.toString())) return;
            data.silkOnly.add(itemId.toString());
            dev.recursivecraft.runtime.MimeticToolRuntime.saveAndRefresh(player, host, data);
            player.getInventory().setChanged(); player.containerMenu.broadcastChanges();
            if (player.containerMenu instanceof dev.recursivecraft.content.MimeticToolMenu current) current.refreshFromHost();
            send(player, host);
        }); }
    }
    public record State(ItemStack host) implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(id("mimetic_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> CODEC =
                StreamCodec.composite(ItemStack.STREAM_CODEC, State::host, State::new);
        public static volatile Consumer<State> CLIENT_HANDLER = ignored -> { };
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(State payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
    }
    public record Used(ItemStack tool) implements CustomPacketPayload {
        public static final Type<Used> TYPE = new Type<>(id("mimetic_used"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Used> CODEC =
                StreamCodec.composite(ItemStack.STREAM_CODEC, Used::tool, Used::new);
        public static volatile Consumer<Used> CLIENT_HANDLER = ignored -> { };
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Used payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
    }
    private static void send(ServerPlayer player, ItemStack host) {
        PacketDistributor.sendToPlayer(player, new State(host.copy()));
    }
}
