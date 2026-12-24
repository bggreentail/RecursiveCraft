package dev.recursivecraft.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.schematic.SchematicWebServer;
import java.io.IOException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Starts and stops the local blueprint web panel. */
public final class SchematicCommand {
    private static SchematicWebServer server;

    private SchematicCommand() {
    }

    public static void register(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var schematic = Commands.literal("schematic");
        schematic.then(Commands.literal("start")
                .then(Commands.argument("port", IntegerArgumentType.integer(1, 65535))
                        .executes(SchematicCommand::start)));
        schematic.then(Commands.literal("stop").executes(SchematicCommand::stop));
        schematic.then(Commands.literal("status").executes(SchematicCommand::status));
        dispatcher.register(Commands.literal("recursivecraft").then(schematic));
    }

    private static int start(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            source.sendFailure(Component.literal("只有玩家可以启动蓝图服务"));
            return 0;
        }
        GlobalPos anchor = AeNetworkLink.read(player.getMainHandItem()).orElse(null);
        if (anchor == null) {
            source.sendFailure(Component.literal("请先手持已绑定的网络链接器"));
            return 0;
        }
        int port = IntegerArgumentType.getInteger(context, "port");
        try {
            if (server != null) server.stop();
            server = new SchematicWebServer(
                    player.server, FMLPaths.GAMEDIR.get().resolve("schematics"),
                    anchor, player.getUUID());
            server.start(port);
            source.sendSuccess(() -> Component.literal(
                    "蓝图服务已启动：http://localhost:" + port), false);
            return 1;
        } catch (IOException error) {
            source.sendFailure(Component.literal("蓝图服务启动失败：" + error.getMessage()));
            return 0;
        }
    }

    private static int stop(CommandContext<CommandSourceStack> context) {
        if (server == null) {
            context.getSource().sendFailure(Component.literal("蓝图服务未运行"));
            return 0;
        }
        server.stop();
        server = null;
        context.getSource().sendSuccess(() -> Component.literal("蓝图服务已停止"), false);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        if (server == null) {
            context.getSource().sendSuccess(() -> Component.literal("蓝图服务未运行"), false);
        } else {
            context.getSource().sendSuccess(() -> Component.literal(
                    "蓝图服务运行中：http://localhost:" + server.port()), false);
        }
        return 1;
    }
}
