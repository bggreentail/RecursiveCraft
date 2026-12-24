package dev.recursivecraft.content;

import dev.recursivecraft.network.EntityScanPayloads.LootView;
import java.util.List;
import net.minecraft.world.inventory.tooltip.TooltipComponent;

/** Read-only copies of the scanned drops, preserving their probabilities and components. */
public record SpawnerLootTooltip(List<LootView> drops) implements TooltipComponent {
    public SpawnerLootTooltip {
        drops=drops.stream().limit(9).map(d->new LootView(d.stack().copyWithCount(1),d.probabilityPpm())).toList();
    }
}
