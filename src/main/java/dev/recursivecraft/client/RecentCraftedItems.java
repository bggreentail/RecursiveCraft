package dev.recursivecraft.client;

import appeng.api.implementations.menuobjects.ItemMenuHost;
import appeng.client.gui.me.common.Repo;
import appeng.menu.me.common.GridInventoryEntry;
import appeng.menu.me.common.MEStorageMenu;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.ToolBagData;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.mixin.RepoPartitionAccessor;
import dev.recursivecraft.network.TerminalConveniencePayloads;
import dev.recursivecraft.runtime.CraftResource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Reorders real AE entries only, retaining search, amounts and native click serials.
 */
public final class RecentCraftedItems {
    private static final Map<Repo, State> REPOSITORIES = new WeakHashMap<>();

    private record State(int menuId, List<String> items) {
    }

    private RecentCraftedItems() {
    }

    public static void attach(Repo repo, MEStorageMenu menu) {
        if (!(menu.getHost() instanceof ItemMenuHost<?> host)) return;
        var stack = host.getItemStack();
        if (stack.is(ModContent.TOOL_BAG.get())) stack = ToolBagData.selectedShadow(stack);
        if (!stack.is(ModContent.NETWORK_LINKER.get()) || REPOSITORIES.containsKey(repo)) return;
        // Menus may reuse numeric ids. Forget repositories belonging to earlier screens.
        REPOSITORIES.clear();
        REPOSITORIES.put(repo, new State(menu.containerId, List.of()));
        PacketDistributor.sendToServer(new TerminalConveniencePayloads.RequestRecent(menu.containerId));
    }

    public static void receive(TerminalConveniencePayloads.Recent payload) {
        var player = Minecraft.getInstance().player;
        if (player == null || player.containerMenu.containerId != payload.menuId()) return;
        for (var entry : REPOSITORIES.entrySet()) {
            if (entry.getValue().menuId() != payload.menuId()) continue;
            entry.setValue(new State(payload.menuId(), payload.items()));
            entry.getKey().updateView();
        }
    }

    public static void promote(Repo repo) {
        State state = REPOSITORIES.get(repo);
        if (state == null || state.items().isEmpty() || repo.isPaused()) return;
        var accessor = (RepoPartitionAccessor) (Object) repo;
        var pinned = accessor.recursivecraft$getPinnedRow();
        var view = accessor.recursivecraft$getView();
        List<GridInventoryEntry> recent = new ArrayList<>();
        for (var entry : pinned) {
            if (rank(state, entry) < 16) recent.add(entry);
        }
        for (var entry : view) {
            if (rank(state, entry) < 16 && !recent.contains(entry)) recent.add(entry);
        }
        if (recent.isEmpty()) return;
        recent.sort(Comparator.comparingInt(entry -> rank(state, entry)));
        pinned.removeAll(recent);
        view.removeAll(recent);
        // Use AE's existing pinned row. Its old entries remain, overflow returns to the view.
        pinned.addAll(0, recent);
        int rowSize = Math.max(1, repo.getRowSize());
        if (pinned.size() > rowSize) {
            view.addAll(0, new ArrayList<>(pinned.subList(rowSize, pinned.size())));
            pinned.subList(rowSize, pinned.size()).clear();
        }
    }

    private static int rank(State state, GridInventoryEntry entry) {
        if (entry == null || entry.getStoredAmount() <= 0) return Integer.MAX_VALUE;
        CraftResource resource = AeStorageAccess.resource(entry.getWhat());
        int index = resource == null ? -1 : state.items().indexOf(resource.wire());
        return index < 0 ? Integer.MAX_VALUE : index;
    }
}
