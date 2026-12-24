package dev.recursivecraft.schematic;

import appeng.api.networking.IGrid;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.runtime.OrderService;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Bridges a parsed schematic to the AE inventory and the recursive crafting order pipeline. */
public final class SchematicService {
    private SchematicService() {
    }

    public record MaterialEntry(String id, String name, long required, long stock) {
        public long missing() {
            return Math.max(0, required - stock);
        }
    }

    public static List<MaterialEntry> gap(Schematic schematic, IGrid grid) {
        Map<Item, Long> stock = grid == null ? Map.of() : AeStorageAccess.snapshotItems(grid);
        List<MaterialEntry> result = new ArrayList<>();
        for (var entry : schematic.materials().entrySet()) {
            Item item = entry.getKey();
            long required = entry.getValue();
            long available = stock.getOrDefault(item, 0L);
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            String name = new ItemStack(item).getHoverName().getString();
            result.add(new MaterialEntry(id, name, required, available));
        }
        result.sort(Comparator.comparing(MaterialEntry::id));
        return List.copyOf(result);
    }

    /** Submits recursive crafting orders for every material with a positive gap. */
    public static int restock(ServerPlayer player, GlobalPos anchor, List<MaterialEntry> entries) {
        int submitted = 0;
        for (MaterialEntry entry : entries) {
            if (entry.missing() <= 0) continue;
            ResourceLocation target = ResourceLocation.tryParse(entry.id());
            if (target == null) continue;
            try {
                OrderService.submit(player, anchor, target, entry.missing());
                submitted++;
            } catch (RuntimeException ignored) {
                // No matching pattern or the plan is unavailable; skip this material.
            }
        }
        return submitted;
    }
}
