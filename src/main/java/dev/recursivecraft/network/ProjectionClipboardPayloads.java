package dev.recursivecraft.network;

import dev.recursivecraft.schematic.*;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.nio.file.*;
import java.util.Arrays;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server-owned clipboard; paste transfers the saved snapshot, never recaptures the world. */
public final class ProjectionClipboardPayloads {
    private ProjectionClipboardPayloads() {}
    public static final int CHUNK = 24 * 1024, MAX_BYTES = 32 * 1024 * 1024;
    private static final String LAST = "recursivecraft_projection_clipboard";
    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("recursivecraft", path); }

    public record Action(int action, long a, long b, String name) implements CustomPacketPayload {
        public Action(int action,long a,long b) { this(action,a,b,""); }
        public static final Type<Action> TYPE = new Type<>(id("projection_clipboard"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> CODEC = new StreamCodec<>() {
            public Action decode(RegistryFriendlyByteBuf b) { return new Action(b.readVarInt(), b.readLong(), b.readLong(), b.readUtf(64)); }
            public void encode(RegistryFriendlyByteBuf b, Action p) { b.writeVarInt(p.action); b.writeLong(p.a); b.writeLong(p.b); b.writeUtf(p.name,64); }
        };
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Action p, IPayloadContext context) {
            context.enqueueWork(() -> {
                if (!(context.player() instanceof ServerPlayer player)) return;
                try {
                    if (!available(player)) throw new IllegalArgumentException("需要投影小帮手或投影升级");
                    String cooldown=p.action==2?LAST+"_paste_tick":LAST+"_capture_tick";
                    long now=player.serverLevel().getGameTime();
                    long last=player.getPersistentData().getLong(cooldown);
                    if(last>0 && now>=last && now-last<10)return;
                    player.getPersistentData().putLong(cooldown,now);
                    Path dir = FMLPaths.GAMEDIR.get().resolve("schematics").toAbsolutePath().normalize();
                    if (p.action == 2) {
                        String name = player.getPersistentData().getString(LAST);
                        Path file = dir.resolve(name).normalize();
                        if (name.isEmpty() || !file.startsWith(dir) || !Files.isRegularFile(file))
                            throw new IllegalArgumentException("还没有复制或剪切内容");
                        if (Files.size(file) > MAX_BYTES) throw new IllegalArgumentException("蓝图超过传输上限");
                        byte[] bytes = Files.readAllBytes(file);
                        boolean cut=player.getPersistentData().contains(LAST+"_cut")
                                ? player.getPersistentData().getBoolean(LAST+"_cut") : name.startsWith("剪切_");
                        UUID transfer = UUID.randomUUID();
                        for (int offset = 0; offset < bytes.length; offset += CHUNK)
                            PacketDistributor.sendToPlayer(player, new Data(transfer, name, bytes.length, offset,
                                    Arrays.copyOfRange(bytes, offset, Math.min(bytes.length, offset + CHUNK)),cut));
                        return;
                    }
                    if (p.action != 0 && p.action != 1) return;
                    if (ProjectionBuildService.busy(player)) throw new IllegalArgumentException("请等待当前投影操作完成");
                    var network = ProjectionPayloads.projectionNetwork(player).orElse(null);
                    if (network != null && !AeNetworkLink.canAccess(player, network.grid()))
                        throw new IllegalArgumentException("没有 AE 网络权限");
                    BlockPos a = BlockPos.of(p.a), b = BlockPos.of(p.b);
                    validate(player, a, b, p.action == 1);
                    Schematic schematic = SchematicWriter.capture(player.serverLevel(), a, b);
                    Files.createDirectories(dir);
                    String base = p.name.trim().replaceAll("[^a-zA-Z0-9_\\-\\u4e00-\\u9fa5]", "_");
                    if(base.isBlank()) base=p.action==1?"剪切_"+UUID.randomUUID():"blueprint";
                    String name=base+".schem";
                    for(int suffix=2;Files.exists(dir.resolve(name));suffix++) name=base+"_"+suffix+".schem";
                    Path file = dir.resolve(name);
                    SchematicWriter.write(schematic, file);
                    if (Files.size(file) > MAX_BYTES) throw new IllegalArgumentException("蓝图已保存，但超过快捷粘贴传输上限");
                    // Publish only a successfully written snapshot. A failed copy preserves the old clipboard.
                    player.getPersistentData().putString(LAST, name);
                    player.getPersistentData().putBoolean(LAST+"_cut",p.action==1);
                    if (p.action == 1) ProjectionBuildService.enqueueCut(player, a, b,
                            network == null ? null : network.grid(), name);
                    result(player, true, p.action == 1 ? "已保存蓝图，开始剪切" : "已保存蓝图："+name);
                } catch (Exception e) { result(player, false, e.getMessage() == null ? "投影操作失败" : e.getMessage()); }
            });
        }
    }

    private static boolean available(ServerPlayer player) {
        java.util.function.Predicate<net.minecraft.world.item.ItemStack> accepts = stack ->
                stack.is(dev.recursivecraft.content.ModContent.PROJECTION_HELPER.get())
                || stack.is(dev.recursivecraft.content.ModContent.NETWORK_LINKER.get())
                && dev.recursivecraft.content.NetworkLinkerUpgradeData.load(stack).has(
                        dev.recursivecraft.content.NetworkLinkerUpgradeData.Upgrade.PROJECTION);
        for (var stack : player.getInventory().items) if (accepts.test(stack)) return true;
        for (var stack : player.getInventory().offhand) if (accepts.test(stack)) return true;
        var curios = player.getCapability(appeng.integration.modules.curios.CuriosIntegration.ITEM_HANDLER);
        if (curios != null) for (int i = 0; i < curios.getSlots(); i++) if (accepts.test(curios.getStackInSlot(i))) return true;
        return false;
    }

    private static void validate(ServerPlayer player, BlockPos a, BlockPos b, boolean cut) {
        if (!ProjectionSelectionBounds.valid(a, b)) throw new IllegalArgumentException("选区每边最多 128 格，总体积最多 262144 格");
        if (player.distanceToSqr(a.getCenter()) > 256 * 256 || player.distanceToSqr(b.getCenter()) > 256 * 256)
            throw new IllegalArgumentException("选区距离过远");
        for (BlockPos pos : BlockPos.betweenClosed(a, b)) {
            var level = player.serverLevel();
            if (!level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos))
                throw new IllegalArgumentException("选区包含未加载或越界位置");
            if (cut && (!level.mayInteract(player, pos) || !player.mayBuild()
                    || level.getBlockState(pos).getDestroySpeed(level, pos) < 0))
                throw new IllegalArgumentException("选区包含不可拆除的位置");
        }
    }

    private static void result(ServerPlayer player, boolean success, String text) {
        PacketDistributor.sendToPlayer(player, new ProjectionPayloads.Result(success, text));
    }

    public record Data(UUID transfer, String name, int total, int offset, byte[] bytes, boolean cut) implements CustomPacketPayload {
        public Data(UUID transfer,String name,int total,int offset,byte[] bytes) { this(transfer,name,total,offset,bytes,false); }
        public static final Type<Data> TYPE = new Type<>(id("projection_clipboard_data"));
        public static Consumer<Data> CLIENT_HANDLER = ignored -> {};
        public static final StreamCodec<RegistryFriendlyByteBuf, Data> CODEC = new StreamCodec<>() {
            public Data decode(RegistryFriendlyByteBuf b) { return new Data(b.readUUID(), b.readUtf(128), b.readVarInt(), b.readVarInt(), b.readByteArray(CHUNK),b.readBoolean()); }
            public void encode(RegistryFriendlyByteBuf b, Data p) { b.writeUUID(p.transfer); b.writeUtf(p.name,128); b.writeVarInt(p.total); b.writeVarInt(p.offset); b.writeByteArray(p.bytes); b.writeBoolean(p.cut); }
        };
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
        public static void handle(Data p, IPayloadContext c) { c.enqueueWork(() -> CLIENT_HANDLER.accept(p)); }
    }
}
