package dev.recursivecraft.runtime;

import appeng.blockentity.networking.ControllerBlockEntity;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.util.Optional;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;

/** Projection and scan tools follow the carried terminal, with a standalone controller fallback. */
public final class LinkedToolAccess {
    private LinkedToolAccess() { }
    public static Optional<AeNetworkLink.ResolvedNetwork> resolve(ServerPlayer player, ItemStack tool) {
        NetworkLinkerAccess.Handle terminal = NetworkLinkerAccess.first(player);
        var anchor = terminal == null ? AeNetworkLink.read(tool) : AeNetworkLink.read(terminal.stack());
        if (anchor.isEmpty()) anchor = AeNetworkLink.read(tool);
        return anchor.flatMap(value -> AeNetworkLink.resolve(player.server,value))
                .filter(network -> AeNetworkLink.canAccess(player,network.grid()));
    }
    public static boolean require(ServerPlayer player, ItemStack tool) {
        if (resolve(player,tool).isPresent()) return true;
        player.displayClientMessage(Component.literal("请先将终端或当前工具绑定 ME 控制器，并保持网络在线"),false);
        return false;
    }
    public static InteractionResult bind(UseOnContext context) {
        var level=context.getLevel();var pos=context.getClickedPos();
        if (!(level.getBlockEntity(pos) instanceof ControllerBlockEntity)) return InteractionResult.PASS;
        if (level.isClientSide()) return InteractionResult.SUCCESS;
        if (!(context.getPlayer() instanceof ServerPlayer player)) return InteractionResult.FAIL;
        var network=AeNetworkLink.resolve(player.server,GlobalPos.of(level.dimension(),pos));
        if (network.isEmpty() || !AeNetworkLink.canAccess(player,network.get().grid())) {
            player.displayClientMessage(Component.literal("ME 控制器未在线或没有网络权限"),false);
            return InteractionResult.FAIL;
        }
        AeNetworkLink.write(context.getItemInHand(),GlobalPos.of(level.dimension(),pos));
        player.displayClientMessage(Component.literal("已绑定 ME 控制器；携带终端时优先跟随终端网络"),false);
        return InteractionResult.SUCCESS;
    }
}
