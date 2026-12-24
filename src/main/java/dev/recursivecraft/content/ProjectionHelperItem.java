package dev.recursivecraft.content;

import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** Copy/paste projection tool backed by the AE network material warehouse. */
public final class ProjectionHelperItem extends Item {
    /** Filled by the client bootstrap so this common item never loads client screen classes. */
    public static Runnable CLIENT_OPEN_MAIN = () -> {};
    public static Function<UseOnContext, InteractionResult> CLIENT_USE_ON =
            context -> InteractionResult.PASS;

    public ProjectionHelperItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (level.isClientSide()) CLIENT_OPEN_MAIN.run();
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide());
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        BlockPos pos = context.getClickedPos();

        if (level.isClientSide()) {
            return CLIENT_USE_ON.apply(context);
        }

        InteractionResult binding = dev.recursivecraft.runtime.LinkedToolAccess.bind(context);
        if (binding != InteractionResult.PASS) return binding;
        if (player instanceof ServerPlayer serverPlayer
                && !dev.recursivecraft.runtime.LinkedToolAccess.require(serverPlayer,context.getItemInHand())) return InteractionResult.FAIL;
        return InteractionResult.PASS;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context,
            java.util.List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("右键打开投影菜单 · Shift+右键结构扫描")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("默认跟随终端 · 右键 ME 控制器可单独绑定 · Ctrl+Z 撤销")
                .withStyle(ChatFormatting.GRAY));
        AeNetworkLink.read(stack).ifPresentOrElse(
                anchor -> tooltip.add(Component.literal("已绑定 AE 网络")
                        .withStyle(ChatFormatting.AQUA)),
                () -> tooltip.add(Component.literal("跟随终端网络；无终端时需绑定控制器")
                        .withStyle(ChatFormatting.RED)));
    }
}
