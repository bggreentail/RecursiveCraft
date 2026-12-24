package dev.recursivecraft.content;

import java.util.List;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.ItemStack;

/** Rich tooltip payload used to draw every missing checklist material with its icon. */
public record ProjectionMaterialTooltip(List<Row> rows) implements TooltipComponent {
    public ProjectionMaterialTooltip {
        rows = rows.stream().map(Row::copy).toList();
    }

    public record Row(ItemStack stack, String name, String detail) {
        public Row {
            stack = stack.copyWithCount(1);
        }

        private Row copy() {
            return new Row(stack, name, detail);
        }
    }
}
