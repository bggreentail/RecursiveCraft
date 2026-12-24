package dev.recursivecraft.network;

import dev.recursivecraft.schematic.ProjectionBuildService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** The editor is local; only the existing server debug permission crosses the network. */
public final class MachineLayoutPayloads {
    private MachineLayoutPayloads() { }
    public record Request() implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(ResourceLocation.parse("recursivecraft:layout_debug_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.unit(new Request());
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Request p, IPayloadContext c) { c.enqueueWork(() -> {
            if (c.player() instanceof ServerPlayer player) send(player);
        }); }
    }
    public static void send(ServerPlayer player) { PacketDistributor.sendToPlayer(player, new Permission(ProjectionBuildService.isDebug(player))); }
    public record Permission(boolean enabled) implements CustomPacketPayload {
        public static final Type<Permission> TYPE = new Type<>(ResourceLocation.parse("recursivecraft:layout_debug_permission"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Permission> CODEC = StreamCodec.composite(ByteBufCodecs.BOOL, Permission::enabled, Permission::new);
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Permission p, IPayloadContext c) { c.enqueueWork(() -> dev.recursivecraft.client.MachineLayoutEditor.permission(p.enabled)); }
    }
}
