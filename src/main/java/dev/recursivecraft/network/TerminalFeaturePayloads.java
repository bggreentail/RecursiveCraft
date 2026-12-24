package dev.recursivecraft.network;

import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.recursivecraft.runtime.NetworkLinkerAccess;
import dev.recursivecraft.runtime.NetworkLinkerUpgradeRuntime;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;

public final class TerminalFeaturePayloads {
    public record Request(String feature,String action,String value,int number) implements CustomPacketPayload {
        public static final Type<Request> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:terminal_feature"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32),Request::feature,ByteBufCodecs.stringUtf8(32),Request::action,
                ByteBufCodecs.stringUtf8(256),Request::value,ByteBufCodecs.VAR_INT,Request::number,Request::new);
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
        public static void handle(Request packet,IPayloadContext context) {context.enqueueWork(()->{
            if(!(context.player() instanceof ServerPlayer player))return;
            if(packet.feature().equals("tools")) {
                dev.recursivecraft.runtime.ToolManagementService.request(player,packet.action(),packet.value(),packet.number());return;
            }
            var handle=NetworkLinkerAccess.first(player);
            if(packet.feature().equals("acceleration") && packet.action().equals("boost")) {
                if(handle==null){boostFailure(player,"请携带已安装加速升级的终端");return;}
                var upgrades=NetworkLinkerUpgradeRuntime.get(player,handle.stack());
                if(!upgrades.has(NetworkLinkerUpgradeData.Upgrade.ACCELERATION)){boostFailure(player,"终端尚未安装加速升级");return;}
                var access=AeNetworkLink.resolve(player.server,handle.stack()).filter(n->AeNetworkLink.canAccess(player,n.grid()));
                if(access.isEmpty()){boostFailure(player,"终端未连接可访问的 AE 网络");return;}
                var result=dev.recursivecraft.runtime.ExperienceAccelerationService.act(player,handle,upgrades,"boost",packet.number());
                PacketDistributor.sendToPlayer(player,new Reply("acceleration",result));return;
            }
            if(handle==null)return;
            var network=AeNetworkLink.resolve(player.server,handle.stack()).filter(n->AeNetworkLink.canAccess(player,n.grid())).orElse(null);
            if(network==null)return;
            var upgrades=NetworkLinkerUpgradeRuntime.get(player,handle.stack());
            CompoundTag result;
            switch(packet.feature()) {
                case "checklist" -> {
                    if(packet.number()<1)return;
                    if(packet.action().equals("tree") && packet.number()<=1_000_000)
                        dev.recursivecraft.runtime.TerminalService.previewAtAnchor(player,network.anchor(),packet.value(),packet.number());
                    else if(packet.action().equals("ae"))
                        dev.recursivecraft.runtime.TerminalService.openAeCraftAmount(player,network,packet.value(),packet.number());
                    return;
                }
                case "machine_recovery" -> result=dev.recursivecraft.runtime.MachineRecoveryService.act(player,network,packet.action(),packet.value());
                case "growth" -> result=dev.recursivecraft.runtime.TerminalGrowthService.act(player,network,packet.action(),packet.value(),packet.number());
                case "detector" -> {
                    if(!upgrades.has(NetworkLinkerUpgradeData.Upgrade.DETECTOR))return;
                    result=new CompoundTag();result.put("terminal",handle.stack().save(player.registryAccess()));
                }
                case "demagnet" -> {
                    if(!upgrades.has(NetworkLinkerUpgradeData.Upgrade.MAGNET))return;
                    result=dev.recursivecraft.runtime.DemagnetRegionService.act(player,handle,upgrades,packet.action(),packet.value(),packet.number());
                }
                case "mining_region" -> {
                    if(!upgrades.has(NetworkLinkerUpgradeData.Upgrade.MINING))return;
                    result=dev.recursivecraft.runtime.MiningRegionService.act(player,handle,upgrades,packet.action(),packet.value(),packet.number());
                    if(packet.action().equals("settings"))return;
                }
                case "accel_region" -> {
                    if(!upgrades.has(NetworkLinkerUpgradeData.Upgrade.ACCELERATION))return;
                    result=dev.recursivecraft.runtime.AccelerationRegionService.act(player,handle,upgrades,packet.action(),packet.value(),packet.number());
                }
                case "power" -> {
                    if (!upgrades.has(NetworkLinkerUpgradeData.Upgrade.POWER)) return;
                    if (!(player.containerMenu instanceof appeng.menu.me.common.MEStorageMenu)) return;
                    if (!packet.action().equals("open")&&!packet.action().equals("refresh")) { upgrades.power().configure(packet.action(), packet.number()); dev.recursivecraft.runtime.NetworkLinkerUpgradeRuntime.save(player,handle,upgrades); }
                    result=upgrades.power().save();
                    result.putBoolean("disk", dev.recursivecraft.runtime.PowerEnergy.hasDisk(network.grid(),appeng.api.networking.security.IActionSource.ofPlayer(player)));
                }
                case "acceleration" -> {
                    if(!upgrades.has(NetworkLinkerUpgradeData.Upgrade.ACCELERATION))return;
                    result=dev.recursivecraft.runtime.ExperienceAccelerationService.act(player,handle,upgrades,packet.action(),packet.number());
                }
                default -> {return;}
            }
            PacketDistributor.sendToPlayer(player,new Reply(packet.feature(),result));
        });}
    }
    private static void boostFailure(ServerPlayer player,String message) {
        var result=new CompoundTag();result.putString("feedback",message);result.putBoolean("failed",true);result.putBoolean("quiet",true);
        PacketDistributor.sendToPlayer(player,new Reply("acceleration",result));
    }
    public record Reply(String feature,CompoundTag data) implements CustomPacketPayload {
        public static final Type<Reply> TYPE=new Type<>(ResourceLocation.parse("recursivecraft:terminal_feature_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf,Reply> CODEC=StreamCodec.composite(
                ByteBufCodecs.stringUtf8(32),Reply::feature,ByteBufCodecs.COMPOUND_TAG,Reply::data,Reply::new);
        public static Consumer<Reply> CLIENT_HANDLER=ignored->{};
        @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
        public static void handle(Reply packet,IPayloadContext context){context.enqueueWork(()->CLIENT_HANDLER.accept(packet));}
    }
}
