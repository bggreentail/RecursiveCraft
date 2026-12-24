package dev.recursivecraft.client;

import dev.recursivecraft.client.integration.jei.JeiBookmarkBridge;
import dev.recursivecraft.content.ProjectionMaterialSummaryItem;
import dev.recursivecraft.network.ProjectionPayloads;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Keeps multiple JEI projection-shortage bookmarks synchronized with AE stock. */
public final class ProjectionMaterialSummaryTracker {
    private static final int REFRESH_TICKS = 100;
    private static final int MAX_TRACKED = 64;
    private static final Map<String, Entry> TRACKED = new LinkedHashMap<>();
    private static int ticksUntilRefresh;
    private static int refreshIndex;

    private ProjectionMaterialSummaryTracker() {
    }

    public static boolean bookmark(String name, List<ProjectionPayloads.GapEntry> entries) {
        if (name == null || name.isBlank()) return false;
        ItemStack summaryStack = ProjectionMaterialSummaryItem.createBookmark(name);
        if (!JeiBookmarkBridge.ensureBookmark(summaryStack)) return false;
        if (!TRACKED.containsKey(name) && TRACKED.size() >= MAX_TRACKED) {
            String oldest = TRACKED.keySet().iterator().next();
            TRACKED.remove(oldest);
            ProjectionMaterialSummaryItem.forget(oldest);
        }
        boolean missing = hasMissing(entries);
        TRACKED.put(name, new Entry(summaryStack, missing));
        ticksUntilRefresh = 0;
        ProjectionMaterialSummaryItem.update(name, entries);
        return true;
    }

    public static void receive(ProjectionPayloads.Gap gap) {
        Entry entry = TRACKED.get(gap.name());
        if (entry == null) return;
        boolean missing = hasMissing(gap.entries());
        ProjectionMaterialSummaryItem.update(gap.name(), gap.entries());
        if (entry.missing && !missing) showReadyToast(gap.name());
        entry.missing = missing;
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (TRACKED.isEmpty() || minecraft.player == null || minecraft.getConnection() == null) return;
        if (ticksUntilRefresh-- > 0) return;
        ticksUntilRefresh = REFRESH_TICKS;
        Iterator<Map.Entry<String, Entry>> iterator = TRACKED.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<String, Entry> tracked = iterator.next();
            if (!JeiBookmarkBridge.containsBookmark(tracked.getValue().stack)) {
                ProjectionMaterialSummaryItem.forget(tracked.getKey());
                iterator.remove();
            }
        }
        if (TRACKED.isEmpty()) return;
        List<String> names = List.copyOf(TRACKED.keySet());
        String name = names.get(Math.floorMod(refreshIndex++, names.size()));
        PacketDistributor.sendToServer(new ProjectionPayloads.RequestGap(name));
    }

    private static boolean hasMissing(List<ProjectionPayloads.GapEntry> entries) {
        return entries.stream().anyMatch(value -> value.missing() > 0);
    }

    private static void showReadyToast(String blueprint) {
        Minecraft minecraft = Minecraft.getInstance();
        OperationFeedback.toast(
                Component.translatable("toast.recursivecraft.projection_checklist_ready"),
                Component.translatable("toast.recursivecraft.projection_checklist_ready.detail", blueprint));
    }

    private static final class Entry {
        private final ItemStack stack;
        private boolean missing;

        private Entry(ItemStack stack, boolean missing) {
            this.stack = stack.copy();
            this.missing = missing;
        }
    }
}
