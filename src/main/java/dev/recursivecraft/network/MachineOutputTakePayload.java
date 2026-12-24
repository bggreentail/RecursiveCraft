package dev.recursivecraft.network;

import dev.recursivecraft.content.OmniLootFabricatorMenu;
import dev.recursivecraft.content.SelfIteratingSimChamberMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** A specific visible stack and gesture, bound to the currently open machine menu. */
public record MachineOutputTakePayload(long position, int containerId, int index, int mode,
                                       ItemStack expected) implements CustomPacketPayload {
    public static final Type<MachineOutputTakePayload> TYPE = new Type<>(ResourceLocation.parse("recursivecraft:machine_output_take"));
    public static final StreamCodec<RegistryFriendlyByteBuf, MachineOutputTakePayload> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_LONG, MachineOutputTakePayload::position,
            ByteBufCodecs.VAR_INT, MachineOutputTakePayload::containerId,
            ByteBufCodecs.VAR_INT, MachineOutputTakePayload::index,
            ByteBufCodecs.VAR_INT, MachineOutputTakePayload::mode,
            ItemStack.OPTIONAL_STREAM_CODEC, MachineOutputTakePayload::expected, MachineOutputTakePayload::new);
    @Override public Type<MachineOutputTakePayload> type() { return TYPE; }
    public static void handle(MachineOutputTakePayload value, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            var menu = player.containerMenu;
            if (menu.containerId != value.containerId || !menu.stillValid(player)) return;
            if (menu instanceof SelfIteratingSimChamberMenu chamber && chamber.blockPos().asLong() == value.position) {
                chamber.chamber().takeOutput(player, value.index, value.expected, value.mode);
                SimChamberPayloads.send(player, chamber.blockPos());
            } else if (menu instanceof OmniLootFabricatorMenu fabricator && fabricator.blockPos().asLong() == value.position) {
                fabricator.fabricator().takeOutput(player, value.index, value.expected, value.mode);
                OmniLootFabricatorPayloads.send(player, fabricator.blockPos());
            }
        });
    }
}
