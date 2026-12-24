package dev.recursivecraft.content;

import dev.recursivecraft.network.ProjectionPayloads;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** Hidden virtual ingredient; each marked stack represents one live projection checklist. */
public final class ProjectionMaterialSummaryItem extends Item {
    private static final Map<String, Summary> SUMMARIES = new ConcurrentHashMap<>();

    public ProjectionMaterialSummaryItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    public static ItemStack createBookmark(String blueprint) {
        ItemStack stack = new ItemStack(ModContent.PROJECTION_MATERIAL_SUMMARY.get());
        MaterialChecklistMarker.write(
                stack, MaterialChecklistMarker.PROJECTION, blueprint, blueprint, 0);
        stack.set(DataComponents.CUSTOM_NAME,
                Component.translatable("item.recursivecraft.projection_material_checklist", blueprint)
                        .withStyle(ChatFormatting.AQUA));
        return stack;
    }

    public static void update(String blueprint, List<ProjectionPayloads.GapEntry> entries) {
        List<MissingLine> missing = entries.stream()
                .filter(entry -> entry.missing() > 0)
                .map(entry -> {
                    ResourceLocation id = ResourceLocation.tryParse(entry.id());
                    ItemStack icon = id == null ? ItemStack.EMPTY
                            : new ItemStack(BuiltInRegistries.ITEM.get(id));
                    return new MissingLine(icon, entry.name(), entry.required(),
                            entry.stock(), entry.missing());
                })
                .toList();
        long total = missing.stream().mapToLong(MissingLine::missing).sum();
        SUMMARIES.put(blueprint, new Summary(blueprint, missing, total));
    }

    public static void forget(String blueprint) {
        SUMMARIES.remove(blueprint);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context,
            List<Component> tooltip, TooltipFlag flag) {
        String blueprint = projectionKey(stack);
        if (blueprint == null) return;
        Summary current = SUMMARIES.get(blueprint);
        if (current == null) {
            tooltip.add(Component.translatable("tooltip.recursivecraft.checklist.loading")
                    .withStyle(ChatFormatting.GRAY));
            return;
        }
        tooltip.add(Component.translatable(
                        "tooltip.recursivecraft.projection_checklist", current.blueprint())
                .withStyle(ChatFormatting.AQUA));
        if (current.missing().isEmpty()) {
            tooltip.add(Component.translatable("tooltip.recursivecraft.checklist.ready")
                    .withStyle(ChatFormatting.GREEN));
        } else {
            tooltip.add(Component.translatable("tooltip.recursivecraft.checklist.missing",
                            current.missing().size(), current.totalMissing())
                    .withStyle(ChatFormatting.RED));
        }
        tooltip.add(Component.translatable("tooltip.recursivecraft.checklist.refresh")
                .withStyle(ChatFormatting.DARK_GRAY));
    }

    @Override
    public Optional<TooltipComponent> getTooltipImage(ItemStack stack) {
        Summary current = summary(stack);
        if (current == null) return Optional.empty();
        List<ProjectionMaterialTooltip.Row> rows = current.missing().stream()
                .filter(line -> !line.stack().isEmpty())
                .map(line -> new ProjectionMaterialTooltip.Row(
                        line.stack(), line.name(), "缺 " + line.missing()
                                + " · 需 " + line.required() + " / AE " + line.stock()))
                .toList();
        return rows.isEmpty() ? Optional.empty()
                : Optional.of(new ProjectionMaterialTooltip(rows));
    }

    private static Summary summary(ItemStack stack) {
        String blueprint = projectionKey(stack);
        return blueprint == null ? null : SUMMARIES.get(blueprint);
    }

    private static String projectionKey(ItemStack stack) {
        return MaterialChecklistMarker.read(stack)
                .filter(marker -> marker.kind().equals(MaterialChecklistMarker.PROJECTION))
                .map(MaterialChecklistMarker.Marker::key)
                .orElse(null);
    }

    private record MissingLine(ItemStack stack, String name, long required, long stock, long missing) {
        private MissingLine {
            stack = stack.copyWithCount(1);
        }
    }

    private record Summary(String blueprint, List<MissingLine> missing, long totalMissing) {
        private Summary {
            missing = List.copyOf(missing);
        }
    }
}
