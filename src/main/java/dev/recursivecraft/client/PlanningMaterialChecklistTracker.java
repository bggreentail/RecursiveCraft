package dev.recursivecraft.client;

import com.mojang.datafixers.util.Either;
import dev.recursivecraft.client.integration.jei.JeiBookmarkBridge;
import dev.recursivecraft.content.MaterialChecklistMarker;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.ProjectionMaterialTooltip;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.runtime.CraftResource;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Multiple live JEI material checklists created from planning-tree previews. */
public final class PlanningMaterialChecklistTracker {
    // Recursive planning is deliberately not a UI-frame polling operation.
    // One tracked checklist is refreshed per pass, so even many bookmarks stay
    // bounded and cannot continuously consume the server tick.
    private static final int REQUEST_INTERVAL_TICKS = 200;
    private static final int MAX_TRACKED = 64;
    private static final Map<String, Entry> TRACKED = new LinkedHashMap<>();
    private static int ticksUntilRequest;
    private static int refreshIndex;

    private PlanningMaterialChecklistTracker() {
    }

    public static boolean bookmark(CraftlinePayloads.PlanPreview preview) {
        if (preview == null || preview.target().isBlank() || preview.count() < 1) return false;
        String key = key(preview.target(), preview.count());
        ItemStack stack = targetStack(preview.target());
        if (stack.isEmpty()) return false;
        Component targetName = CraftlineTerminalScreen.resourceName(preview.target());
        MaterialChecklistMarker.write(stack, MaterialChecklistMarker.PLANNING,
                key, preview.target(), preview.count());
        Map<String, Long> goals = goals(preview);
        MaterialChecklistMarker.writeGoals(stack, goals);
        stack.set(DataComponents.CUSTOM_NAME,
                Component.translatable("item.recursivecraft.planning_material_checklist", targetName)
                        .withStyle(ChatFormatting.GOLD));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        if (!JeiBookmarkBridge.ensureBookmark(stack)) return false;
        if (!TRACKED.containsKey(key) && TRACKED.size() >= MAX_TRACKED) {
            TRACKED.remove(TRACKED.keySet().iterator().next());
        }
        TRACKED.put(key, new Entry(key, preview.target(), preview.count(), stack,
                goals, preview.missing(), preview.craftable(), preview.error(),
                !preview.missing().isEmpty()));
        ticksUntilRequest = 0;
        return true;
    }

    public static void receive(CraftlinePayloads.PlanChecklist checklist) {
        if(Minecraft.getInstance().screen instanceof MissingMaterialScreen screen)screen.receive(checklist);
        Entry entry = TRACKED.get(checklist.key());
        if (entry == null || !entry.target.equals(checklist.target())
                || entry.count != checklist.count()) return;
        boolean nowMissing = !checklist.missing().isEmpty();
        entry.missing = checklist.missing();
        entry.ready = checklist.ready();
        entry.error = checklist.error();
        if (entry.hadShortage && checklist.ready()) {
            showReadyToast(entry);
            entry.hadShortage = false;
        } else if (nowMissing) {
            entry.hadShortage = true;
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (TRACKED.isEmpty() || minecraft.player == null || minecraft.getConnection() == null) return;
        if (ticksUntilRequest-- > 0) return;
        ticksUntilRequest = REQUEST_INTERVAL_TICKS;
        Iterator<Entry> iterator = TRACKED.values().iterator();
        while (iterator.hasNext()) {
            if (!JeiBookmarkBridge.containsBookmark(iterator.next().stack)) iterator.remove();
        }
        if (TRACKED.isEmpty()) return;
        List<Entry> values = List.copyOf(TRACKED.values());
        Entry entry = values.get(Math.floorMod(refreshIndex++, values.size()));
        PacketDistributor.sendToServer(
                new CraftlinePayloads.RequestPlanChecklist(
                        entry.key, entry.target, entry.count, materialViews(entry.goals)));
    }

    public static void onItemTooltip(ItemTooltipEvent event) {
        Entry entry = entry(event.getItemStack());
        if (entry == null) return;
        List<Component> tooltip = event.getToolTip();
        tooltip.add(Component.translatable("tooltip.recursivecraft.planning_checklist",
                        CraftlineTerminalScreen.resourceName(entry.target), entry.count)
                .withStyle(ChatFormatting.GOLD));
        long total = entry.missing.stream().mapToLong(CraftlinePayloads.MaterialView::amount).sum();
        if (entry.ready) {
            tooltip.add(Component.translatable("tooltip.recursivecraft.checklist.ready")
                    .withStyle(ChatFormatting.GREEN));
        } else if (!entry.missing.isEmpty()) {
            tooltip.add(Component.translatable("tooltip.recursivecraft.checklist.missing",
                            entry.missing.size(), total).withStyle(ChatFormatting.RED));
        } else if (!entry.error.isBlank()) {
            tooltip.add(translated(entry.error).copy().withStyle(ChatFormatting.RED));
        } else {
            tooltip.add(Component.translatable("tooltip.recursivecraft.checklist.loading")
                    .withStyle(ChatFormatting.GRAY));
        }
        tooltip.add(Component.translatable("tooltip.recursivecraft.checklist.refresh")
                .withStyle(ChatFormatting.DARK_GRAY));
    }

    public static void onGatherTooltip(RenderTooltipEvent.GatherComponents event) {
        Entry entry = entry(event.getItemStack());
        if (entry == null || entry.missing.isEmpty()) return;
        List<ProjectionMaterialTooltip.Row> rows = entry.missing.stream()
                .map(value -> new ProjectionMaterialTooltip.Row(
                        materialIcon(value.item()),
                        CraftlineTerminalScreen.resourceName(value.item()).getString(),
                        "缺 " + value.amount()))
                .filter(row -> !row.stack().isEmpty())
                .toList();
        if (!rows.isEmpty()) {
            event.getTooltipElements().add(Either.right(new ProjectionMaterialTooltip(rows)));
        }
    }

    private static Entry entry(ItemStack stack) {
        MaterialChecklistMarker.Marker marker = MaterialChecklistMarker.read(stack)
                .filter(value -> value.kind().equals(MaterialChecklistMarker.PLANNING))
                .orElse(null);
        if (marker == null) return null;
        return TRACKED.computeIfAbsent(marker.key(), ignored -> new Entry(
                marker.key(), marker.subject(), Math.max(1, marker.count()), stack,
                MaterialChecklistMarker.readGoals(stack), List.of(), false, "", false));
    }

    private static Map<String, Long> goals(CraftlinePayloads.PlanPreview preview) {
        Map<String, Long> available = new HashMap<>();
        for (CraftlinePayloads.TreeNodeView node : preview.nodes()) {
            available.merge(node.item(), Math.max(0, node.available()), Math::max);
        }
        Map<String, Long> goals = new LinkedHashMap<>();
        for (CraftlinePayloads.MaterialView missing : preview.missing()) {
            if (missing.amount() <= 0) continue;
            goals.put(missing.item(), saturatedAdd(
                    available.getOrDefault(missing.item(), 0L), missing.amount()));
        }
        return Map.copyOf(goals);
    }

    private static List<CraftlinePayloads.MaterialView> materialViews(Map<String, Long> goals) {
        List<CraftlinePayloads.MaterialView> result = new ArrayList<>(goals.size());
        goals.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry ->
                result.add(new CraftlinePayloads.MaterialView(entry.getKey(), entry.getValue())));
        return List.copyOf(result);
    }

    private static long saturatedAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private static ItemStack targetStack(String raw) {
        CraftResource resource = CraftResource.parse(raw);
        if (resource == null) return ItemStack.EMPTY;
        if (resource.kind() == CraftResource.Kind.ITEM) {
            Minecraft client = Minecraft.getInstance();
            ItemStack stack = client.level == null ? ItemStack.EMPTY
                    : resource.itemStack(client.level.registryAccess());
            if (!stack.isEmpty() && !stack.is(Items.AIR)) return stack;
        } else if (resource.kind() == CraftResource.Kind.FLUID) {
            Fluid fluid = BuiltInRegistries.FLUID.get(resource.id());
            if (fluid != null && fluid.getBucket() != Items.AIR) {
                return fluid.getBucket().getDefaultInstance();
            }
        }
        return new ItemStack(ModContent.PROJECTION_MATERIAL_SUMMARY.get());
    }

    private static ItemStack materialIcon(String raw) {
        CraftResource resource = CraftResource.parse(raw);
        if (resource == null) return ItemStack.EMPTY;
        if (resource.kind() == CraftResource.Kind.ITEM) {
            Minecraft client = Minecraft.getInstance();
            ItemStack stack = client.level == null ? ItemStack.EMPTY
                    : resource.itemStack(client.level.registryAccess());
            return stack.is(Items.AIR) ? ItemStack.EMPTY : stack;
        }
        if (resource.kind() == CraftResource.Kind.FLUID) {
            Fluid fluid = BuiltInRegistries.FLUID.get(resource.id());
            return fluid == null || fluid.getBucket() == Items.AIR
                    ? ItemStack.EMPTY : fluid.getBucket().getDefaultInstance();
        }
        return ItemStack.EMPTY;
    }

    private static Component translated(String value) {
        return value.startsWith("error.") || value.startsWith("message.")
                ? Component.translatable(value) : Component.literal(value);
    }

    private static String key(String target, long count) {
        return UUID.nameUUIDFromBytes((target + '\u0000' + count)
                .getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static void showReadyToast(Entry entry) {
        Minecraft minecraft = Minecraft.getInstance();
        OperationFeedback.toast(
                Component.translatable("toast.recursivecraft.planning_checklist_ready"),
                Component.translatable("toast.recursivecraft.planning_checklist_ready.detail",
                        CraftlineTerminalScreen.resourceName(entry.target), entry.count));
    }

    private static final class Entry {
        private final String key;
        private final String target;
        private final long count;
        private final ItemStack stack;
        private final Map<String, Long> goals;
        private List<CraftlinePayloads.MaterialView> missing;
        private boolean ready;
        private String error;
        private boolean hadShortage;

        private Entry(String key, String target, long count, ItemStack stack,
                Map<String, Long> goals,
                List<CraftlinePayloads.MaterialView> missing, boolean ready,
                String error, boolean hadShortage) {
            this.key = key;
            this.target = target;
            this.count = count;
            this.stack = stack.copy();
            this.goals = Map.copyOf(goals);
            this.missing = List.copyOf(missing);
            this.ready = ready;
            this.error = error == null ? "" : error;
            this.hadShortage = hadShortage;
        }
    }
}
