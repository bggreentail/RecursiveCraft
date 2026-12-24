package dev.recursivecraft.client;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.recursivecraft.RecursiveCraftMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * {@code /recursivecraft showregions [on|off]} —— 打开后**显示所有选区**。
 *
 * <p>三份列表（玩家级选区 / 磁铁禁区 / 加速选区）平时是分工的：玩家级常驻可见，
 * 后两份只在各自的**选区模式**里可见（常驻挂一圈框会烦，而且磁铁禁区那份是设置、不是场景）。
 * 这条指令把「可见性」整体拿开一档，方便对着整片布局看：哪块是哪块、有没有框重了。
 *
 * <p>按规范 03 §2.C-17「可见性 = 可瞄准性」，打开时瞄准也跟着放开 —— 但删除仍然有二次确认，
 * 不会因为看了一眼就误删。它是**客户端指令**（开关只影响本机渲染），单人/联机都可用。
 */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT)
public final class RegionViewCommand {
    private RegionViewCommand() {
    }

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> show =
                Commands.literal("showregions")
                        .executes(context -> apply(context.getSource(), !RegionClientState.showAll()))
                        .then(Commands.literal("on").executes(context -> apply(context.getSource(), true)))
                        .then(Commands.literal("off").executes(context -> apply(context.getSource(), false)));
        event.getDispatcher().register(Commands.literal("recursivecraft").then(show));
    }

    private static int apply(CommandSourceStack source, boolean value) {
        RegionClientState.setShowAll(value);
        source.sendSuccess(() -> Component.translatable(value
                ? "message.recursivecraft.show_regions_on"
                : "message.recursivecraft.show_regions_off"), false);
        return 1;
    }
}
