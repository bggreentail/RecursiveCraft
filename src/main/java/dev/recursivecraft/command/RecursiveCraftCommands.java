package dev.recursivecraft.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.recursivecraft.minecraft.MinecraftRecipeIndex;
import dev.recursivecraft.runtime.RecipeTreePlanner;
import dev.recursivecraft.runtime.CraftResource;
import dev.recursivecraft.minecraft.UnifiedRecipeIndex;
import dev.recursivecraft.schematic.ProjectionBuildService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class RecursiveCraftCommands {
    private RecursiveCraftCommands() {
    }

    public static void register(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("recursivecraft");
        root.then(Commands.literal("recipes").requires(source -> source.hasPermission(2)).executes(context -> {
            dev.recursivecraft.recipe.WorldRecipeService.action(context.getSource().getPlayerOrException(),
                    new dev.recursivecraft.network.RecipeEditorPayloads.Action("open", "", 0, ""));
            return 1;
        }).then(Commands.literal("export").executes(context -> dev.recursivecraft.recipe.WorldRecipeService.export(context.getSource().getPlayerOrException()))));
        root.then(Commands.literal("perf").requires(source -> source.hasPermission(2))
                .then(Commands.literal("summary").executes(context -> {
                    context.getSource().sendSuccess(() -> Component.literal(
                            dev.recursivecraft.runtime.PerformanceWorkScheduler.summary()), false);
                    return 1;
                })));

        var directItem = Commands.argument("item", StringArgumentType.word())
                .executes(context -> plan(context, 1))
                .then(Commands.argument("count", IntegerArgumentType.integer(1, 1_000_000))
                        .executes(context -> plan(
                                context,
                                IntegerArgumentType.getInteger(context, "count"))));
        root.then(Commands.literal("plan").then(directItem));

        root.then(Commands.literal("debug")
                .requires(source -> source.hasPermission(2))
                .executes(context -> projectionDebug(context, null))
                .then(Commands.literal("on").executes(context -> projectionDebug(context, true)))
                .then(Commands.literal("off").executes(context -> projectionDebug(context, false))));

        // 电力计量层的目视入口（信息总览面板做好之前，先用它核对读数）。
        root.then(Commands.literal("power")
                .executes(context -> power(context, 64))
                .then(Commands.argument("radius", IntegerArgumentType.integer(8, 256))
                        .executes(context -> power(context,
                                IntegerArgumentType.getInteger(context, "radius"))))
                .then(Commands.literal("detail")
                        .executes(context -> powerDetail(context, 64))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(8, 256))
                                .executes(context -> powerDetail(context,
                                        IntegerArgumentType.getInteger(context, "radius"))))));

        dispatcher.register(root);
    }

    /**
     * {@code /recursivecraft power [半径]} —— 汇总 + 功率最大的几台机器。
     *
     * <p>口径见 {@code PowerGridMeter}：发电 = 外部真正抽走的量，耗电 = 外部真正送进去的量，
     * 电缆 / 电池（能进能出）不在统计里。
     */
    private static int power(CommandContext<CommandSourceStack> context, int radius) {
        CommandSourceStack source = context.getSource();
        ServerLevel level = source.getLevel();
        BlockPos center = BlockPos.containing(source.getPosition());
        List<dev.recursivecraft.runtime.PowerGridMeter.Device> devices =
                new ArrayList<>(dev.recursivecraft.runtime.PowerGridMeter.devices(level, center, radius));
        var totals = dev.recursivecraft.runtime.PowerGridMeter.totals(devices);
        List<String> lines = new ArrayList<>();
        lines.add(String.format(
                "电力计量 · 半径 %d · %s：机器 %d 台（发电 %d / 耗电 %d）"
                        + " 已知生成 %.1f FE/t 已知耗电 %.1f FE/t 储能 %s/%s",
                radius, level.dimension().location(), totals.machines(),
                totals.generators(), totals.consumers(),
                totals.generation(), totals.consumption(),
                formatFe(totals.stored()), formatFe(totals.capacity())));
        devices.sort(Comparator.comparingDouble((dev.recursivecraft.runtime.PowerGridMeter.Device device) ->
                Double.isFinite(device.generation()) ? device.generation() : Double.isFinite(device.consumption()) ? device.consumption() : -1).reversed());
        for (var device : devices.subList(0, Math.min(10, devices.size()))) {
            boolean generator = device.kind() == dev.recursivecraft.runtime.PowerGridMeter.Kind.GENERATOR;
            lines.add(String.format("%s  %s  %s %s %s/t   储能 %s/%s   @%d,%d,%d",
                    generator ? "发电" : device.kind()==dev.recursivecraft.runtime.PowerGridMeter.Kind.CONSUMER ? "用电" : "未知",
                    level.getBlockState(device.pos()).getBlock().getName().getString(),
                    generator ? "+" : "-",
                    formatPower((generator ? device.generation() : device.consumption()) / device.fePerUnit()), device.unit(),
                    formatFe(device.stored()), formatFe(device.capacity()),
                    device.pos().getX(), device.pos().getY(), device.pos().getZ()));
        }
        sendCopyable(source, lines);
        return devices.size();
    }

    private static void sendCopyable(CommandSourceStack source, List<String> lines) {
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            net.minecraft.ChatFormatting color = index == 0 ? net.minecraft.ChatFormatting.GOLD
                    : line.startsWith("     ") ? net.minecraft.ChatFormatting.GRAY
                    : net.minecraft.ChatFormatting.WHITE;
            source.sendSuccess(() -> copyable(line, color), false);
        }
        String all = String.join("\n", lines);
        source.sendSuccess(() -> Component.literal("[点我复制全部 " + lines.size() + " 行]")
                .withStyle(net.minecraft.network.chat.Style.EMPTY
                        .withColor(net.minecraft.ChatFormatting.AQUA)
                        .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                                net.minecraft.network.chat.ClickEvent.Action.COPY_TO_CLIPBOARD, all))), false);
    }

    private static Component copyable(String text, net.minecraft.ChatFormatting color) {
        return Component.literal(text).withStyle(net.minecraft.network.chat.Style.EMPTY
                .withColor(color)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent(
                        net.minecraft.network.chat.ClickEvent.Action.COPY_TO_CLIPBOARD, text)));
    }

    private static String formatPower(double value) {
        return Double.isFinite(value) ? String.format("%.1f", value) : "未读取";
    }

    private static String formatFe(long value) {
        if (value < 0) return "未读取";
        if (value >= 1_000_000_000L) return String.format("%.1fG", value / 1_000_000_000.0);
        if (value >= 1_000_000L) return String.format("%.1fM", value / 1_000_000.0);
        if (value >= 1_000L) return String.format("%.1fk", value / 1_000.0);
        return Long.toString(value);
    }

    /**
     * {@code /recursivecraft power detail [半径]} —— 逐台机器的**证据清单**（排错用）。
     *
     * <p>读数看起来不对时跑这条：能直接区分"它真没往外送电"和"我们没看见它的输出"——
     * 原生计量来源、实际生成、输入、输出和额定参考分别列出；未知值不当作零。
     */
    private static int powerDetail(CommandContext<CommandSourceStack> context, int radius) {
        CommandSourceStack source = context.getSource();
        ServerLevel level = source.getLevel();
        BlockPos center = BlockPos.containing(source.getPosition());
        List<dev.recursivecraft.runtime.PowerGridMeter.Device> devices =
                new ArrayList<>(dev.recursivecraft.runtime.PowerGridMeter.devices(level, center, radius));
        devices.sort(Comparator.comparingDouble((dev.recursivecraft.runtime.PowerGridMeter.Device device) ->
                Double.isFinite(device.generation()) ? device.generation() : Double.isFinite(device.consumption()) ? device.consumption() : -1).reversed());
        List<String> lines = new ArrayList<>();
        lines.add("电力计量 · 证据清单 · 半径 " + radius + " · 共 " + devices.size() + " 台");
        for (var device : devices.subList(0, Math.min(16, devices.size()))) {
            boolean generator = device.kind() == dev.recursivecraft.runtime.PowerGridMeter.Kind.GENERATOR;
            String name = level.getBlockState(device.pos()).getBlock().getName().getString();
            lines.add(String.format("%s %s (%s) @%d,%d,%d",
                    generator ? "[发电]" : device.kind()==dev.recursivecraft.runtime.PowerGridMeter.Kind.CONSUMER ? "[用电]" : "[未知]", name,
                    net.minecraft.core.registries.BuiltInRegistries.BLOCK
                            .getKey(level.getBlockState(device.pos()).getBlock()),
                    device.pos().getX(), device.pos().getY(), device.pos().getZ()));
            lines.add("     原生计量: " + device.source() + " | 实际生成 " + formatPower(device.generation())
                    + " | 耗电 " + formatPower(device.consumption()) + " | 输入 " + formatPower(device.input()) + " | 对外输出 " + formatPower(device.rateOut()) + " FE/t"
                    + " | 额定参考 " + formatPower(device.reportedRate())
                    + " | 运行预测 " + formatPower(device.prediction()) + " (" + device.predictionBasis() + ")");
        }
        sendCopyable(source, lines);
        return devices.size();
    }

    private static int projectionDebug(CommandContext<CommandSourceStack> context, Boolean enabled) {
        CommandSourceStack source = context.getSource();
        if (!(source.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)) {
            source.sendFailure(Component.literal("该调试开关只能由玩家使用"));
            return 0;
        }
        if (enabled != null) ProjectionBuildService.setDebug(player, enabled);
        boolean active = ProjectionBuildService.isDebug(player);
        dev.recursivecraft.network.MachineLayoutPayloads.send(player);
        source.sendSuccess(() -> Component.literal(active
                ? "通用调试已开启：合成使用升级前的速度与并行基准；投影不消耗材料"
                : "通用调试已关闭：恢复升级后的速度与并行，投影按材料正常工作"), false);
        return 1;
    }

    private static int plan(CommandContext<CommandSourceStack> context, int count) {
        return plan(context, count, Map.of(), "（不抵扣库存）");
    }

    private static int plan(
            CommandContext<CommandSourceStack> context,
            int count,
            Map<Item, Long> stock,
            String inventoryLabel) {
        CommandSourceStack source = context.getSource();
        String rawId = StringArgumentType.getString(context, "item");
        ResourceLocation id = ResourceLocation.tryParse(rawId);
        Item target = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
        if (target == Items.AIR) {
            source.sendFailure(Component.literal("未知物品：" + rawId));
            return 0;
        }

        var recipes = UnifiedRecipeIndex.readRecipes(
                source.getServer().getRecipeManager(), source.registryAccess(), java.util.Set.of("crafting"));
        Map<CraftResource,Long> resources=new java.util.HashMap<>();
        stock.forEach((item,amount)->resources.put(CraftResource.item(item),amount));
        RecipeTreePlanner.Result result;
        try {
            result=new RecipeTreePlanner(recipes,resources,Map.of(),Map.of(),java.util.Set.of()).plan(CraftResource.item(target),count);
        } catch(RuntimeException failed) {
            source.sendFailure(Component.translatable("error.recursivecraft.plan_too_complex"));return 0;
        }
        if(!result.complete() || !result.successful()) {
            source.sendFailure(Component.translatable("error.recursivecraft.plan_search_stopped"));return 0;
        }

        source.sendSuccess(() -> Component.literal(
                "递归计划：" + MinecraftRecipeIndex.itemId(target) + " × " + count + inventoryLabel), false);
        source.sendSuccess(() -> Component.literal("基础原料："), false);
        result.missing().entrySet().stream()
                .sorted(Map.Entry.comparingByKey((a, b) -> a.wire().compareTo(b.wire())))
                .forEach(entry -> source.sendSuccess(
                        () -> Component.literal("  " + entry.getKey().wire()
                                + " × " + entry.getValue()),
                        false));
        source.sendSuccess(() -> Component.literal("合成步骤：" + result.steps().size()), false);
        for (int i = 0; i < Math.min(result.steps().size(), 40); i++) {
            var step = result.steps().get(i);
            int number = i + 1;
            source.sendSuccess(() -> Component.literal("  " + number + ". "
                    + step.output().wire() + " × " + step.produced()
                    + "（执行 " + step.operations() + " 次，" + step.recipeId() + "）"), false);
        }
        if (result.steps().size() > 40) {
            source.sendSuccess(() -> Component.literal("  ……其余步骤已省略"), false);
        }
        return 1;
    }
}
