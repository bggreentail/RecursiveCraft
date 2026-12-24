package dev.recursivecraft.network;

import dev.recursivecraft.content.MeAutoLightItem;
import dev.recursivecraft.content.DetectorSettings;
import dev.recursivecraft.content.ModContent;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public final class UtilityItemPayloads {
    private UtilityItemPayloads() { }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", path);
    }

    public record ConfigureDetector(int hand, boolean enabled, List<String> targets, int range)
            implements CustomPacketPayload {
        public ConfigureDetector(int hand, boolean enabled, List<String> targets) {
            this(hand, enabled, targets, DetectorSettings.DEFAULT_RANGE);
        }
        public static final Type<ConfigureDetector> TYPE = new Type<>(id("configure_item_detector"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ConfigureDetector> CODEC =
                new StreamCodec<>() {
                    @Override public ConfigureDetector decode(RegistryFriendlyByteBuf buffer) {
                        return new ConfigureDetector(ByteBufCodecs.VAR_INT.decode(buffer),
                                ByteBufCodecs.BOOL.decode(buffer),
                                ByteBufCodecs.collection(ArrayList::new,
                                        ByteBufCodecs.stringUtf8(176), 64).decode(buffer), buffer.readVarInt());
                    }
                    @Override public void encode(RegistryFriendlyByteBuf buffer, ConfigureDetector value) {
                        ByteBufCodecs.VAR_INT.encode(buffer, value.hand());
                        ByteBufCodecs.BOOL.encode(buffer, value.enabled());
                        ByteBufCodecs.collection(ArrayList::new,
                                ByteBufCodecs.stringUtf8(176), 64)
                                .encode(buffer, new ArrayList<>(value.targets()));
                        buffer.writeVarInt(value.range());
                    }
                };
        public ConfigureDetector { targets = List.copyOf(targets); range = DetectorSettings.clampRange(range); }
        public static void handle(ConfigureDetector payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                var terminal=dev.recursivecraft.runtime.NetworkLinkerAccess.first(player);
                if(terminal==null || !dev.recursivecraft.runtime.NetworkLinkerUpgradeRuntime.get(player,terminal.stack())
                        .has(dev.recursivecraft.content.NetworkLinkerUpgradeData.Upgrade.DETECTOR))return;
                ItemStack stack=terminal.stack();
                List<String> valid = new LinkedHashSet<>(payload.targets()).stream()
                        .filter(UtilityItemPayloads::validTarget).limit(64).toList();
                DetectorSettings.configure(stack, payload.enabled(), valid, payload.range());
                terminal.changed();
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record ConfigureAutoLight(
            int hand, boolean enabled, boolean useAe, String light) implements CustomPacketPayload {
        public static final Type<ConfigureAutoLight> TYPE = new Type<>(id("configure_auto_light"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ConfigureAutoLight> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.VAR_INT, ConfigureAutoLight::hand,
                        ByteBufCodecs.BOOL, ConfigureAutoLight::enabled,
                        ByteBufCodecs.BOOL, ConfigureAutoLight::useAe,
                        ByteBufCodecs.stringUtf8(128), ConfigureAutoLight::light,
                        ConfigureAutoLight::new);
        public static void handle(ConfigureAutoLight payload, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                ItemStack stack = held(player, payload.hand());
                if (!stack.is(ModContent.ME_AUTO_LIGHT.get())) return;
                ResourceLocation id = ResourceLocation.tryParse(payload.light());
                if (id == null || !(BuiltInRegistries.ITEM.getOptional(id).orElse(null)
                        instanceof BlockItem block)
                        || block.getBlock().defaultBlockState().getLightEmission() <= 0) return;
                MeAutoLightItem.configure(stack, payload.enabled(), payload.useAe(), id);
            });
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record TargetHighlight(String key, int color) {
        public static final StreamCodec<RegistryFriendlyByteBuf, TargetHighlight> CODEC =
                StreamCodec.composite(
                        ByteBufCodecs.stringUtf8(160), TargetHighlight::key,
                        ByteBufCodecs.VAR_INT, TargetHighlight::color,
                        TargetHighlight::new);
    }

    public record DetectorHighlights(List<TargetHighlight> targets, boolean powered, int range)
            implements CustomPacketPayload {
        public DetectorHighlights(List<TargetHighlight> targets, boolean powered) {
            this(targets, powered, DetectorSettings.DEFAULT_RANGE);
        }
        public static final Type<DetectorHighlights> TYPE = new Type<>(id("item_detector_highlights"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DetectorHighlights> CODEC =
                new StreamCodec<>() {
                    @Override public DetectorHighlights decode(RegistryFriendlyByteBuf buffer) {
                        return new DetectorHighlights(
                                ByteBufCodecs.collection(ArrayList::new,
                                        TargetHighlight.CODEC, 64).decode(buffer),
                                ByteBufCodecs.BOOL.decode(buffer), buffer.readVarInt());
                    }
                    @Override public void encode(
                            RegistryFriendlyByteBuf buffer, DetectorHighlights value) {
                        ByteBufCodecs.collection(ArrayList::new, TargetHighlight.CODEC, 64)
                                .encode(buffer, new ArrayList<>(value.targets()));
                        ByteBufCodecs.BOOL.encode(buffer, value.powered());
                        buffer.writeVarInt(value.range());
                    }
                };
        public static volatile Consumer<DetectorHighlights> CLIENT_HANDLER = ignored -> { };
        public DetectorHighlights {
            targets = List.copyOf(targets);
            range = DetectorSettings.clampRange(range);
        }
        public static void handle(DetectorHighlights payload, IPayloadContext context) {
            context.enqueueWork(() -> CLIENT_HANDLER.accept(payload));
        }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static ItemStack held(ServerPlayer player, int hand) {
        return player.getItemInHand(hand == 1 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
    }

    private static boolean validTarget(String value) {
        DetectorSettings.TargetSetting target = DetectorSettings.TargetSetting.parse(value);
        if (target == null) return false;
        String key = target.key();
        ResourceLocation id = ResourceLocation.tryParse(key.substring(2));
        if (id == null) return false;
        return key.startsWith("B:") ? BuiltInRegistries.BLOCK.containsKey(id)
                : key.startsWith("E:") && BuiltInRegistries.ENTITY_TYPE.containsKey(id);
    }
}
