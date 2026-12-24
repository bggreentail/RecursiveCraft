package dev.recursivecraft.network;

import java.util.function.Consumer;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record FeedingStatePayload(boolean avoidHarmful, boolean protectRare, int reserve,
        boolean batch, ItemStack food, int remaining, int duration, int completed, int queued,
        boolean buffEnabled, boolean totemEnabled, java.util.List<dev.recursivecraft.content.FeedingBuffRule> rules,
        java.util.List<String> statuses) implements CustomPacketPayload {
    public FeedingStatePayload(boolean avoidHarmful, boolean protectRare, int reserve, boolean batch,
            ItemStack food, int remaining, int duration, int completed, int queued) {
        this(avoidHarmful, protectRare, reserve, batch, food, remaining, duration, completed, queued, false, false,
                java.util.List.of(), java.util.List.of());
    }
    public FeedingStatePayload { rules = java.util.List.copyOf(rules); statuses = java.util.List.copyOf(statuses); }
    public static final Type<FeedingStatePayload> TYPE = new Type<>(ResourceLocation.parse("recursivecraft:feeding_state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FeedingStatePayload> CODEC = new StreamCodec<>() {
        public FeedingStatePayload decode(RegistryFriendlyByteBuf b) {
            boolean harmful = b.readBoolean(), rare = b.readBoolean();
            int reserve = b.readVarInt(); boolean batch = b.readBoolean();
            var food = ItemStack.OPTIONAL_STREAM_CODEC.decode(b);
            int remaining = b.readVarInt(), duration = b.readVarInt(), completed = b.readVarInt(), queued = b.readVarInt();
            boolean buff = b.readBoolean(), totem = b.readBoolean();
            int count = b.readVarInt();
            if (count < 0 || count > dev.recursivecraft.content.FeedingBuffRule.LIMIT) throw new IllegalArgumentException("Invalid buff rule count");
            var rules = new java.util.ArrayList<dev.recursivecraft.content.FeedingBuffRule>();
            var statuses = new java.util.ArrayList<String>();
            for (int i = 0; i < count; i++) {
                String wire = b.readUtf(4096); boolean enabled = b.readBoolean(); int n = b.readVarInt();
                if (n < 1 || n > 16) throw new IllegalArgumentException("Invalid buff target count");
                var effects = new java.util.ArrayList<String>();
                for (int j = 0; j < n; j++) effects.add(b.readUtf(256));
                rules.add(new dev.recursivecraft.content.FeedingBuffRule(wire, effects, enabled)); statuses.add(b.readUtf(32));
            }
            return new FeedingStatePayload(harmful, rare, reserve, batch, food, remaining, duration, completed, queued, buff, totem, rules, statuses);
        }
        public void encode(RegistryFriendlyByteBuf b, FeedingStatePayload p) {
            b.writeBoolean(p.avoidHarmful); b.writeBoolean(p.protectRare); b.writeVarInt(p.reserve); b.writeBoolean(p.batch);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, p.food); b.writeVarInt(p.remaining); b.writeVarInt(p.duration);
            b.writeVarInt(p.completed); b.writeVarInt(p.queued);
            b.writeBoolean(p.buffEnabled); b.writeBoolean(p.totemEnabled); b.writeVarInt(p.rules.size());
            for (int i = 0; i < p.rules.size(); i++) {
                var rule = p.rules.get(i);
                b.writeUtf(rule.food(), 4096); b.writeBoolean(rule.enabled()); b.writeVarInt(rule.effects().size());
                for (String effect : rule.effects()) b.writeUtf(effect, 256);
                b.writeUtf(i < p.statuses.size() ? p.statuses.get(i) : "waiting", 32);
            }
        }
    };
    public static Consumer<FeedingStatePayload> CLIENT_HANDLER = ignored -> { };
    public static void handle(FeedingStatePayload p, IPayloadContext c) { c.enqueueWork(() -> CLIENT_HANDLER.accept(p)); }
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
