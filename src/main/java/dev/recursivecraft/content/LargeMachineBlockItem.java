package dev.recursivecraft.content;

import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;

/** Keep the controller at the bottom while anchoring the upper face to a ceiling. */
public final class LargeMachineBlockItem extends BlockItem {
    public LargeMachineBlockItem(Block block, Properties properties) { super(block, properties); }

    @Override
    public BlockPlaceContext updatePlacementContext(BlockPlaceContext context) {
        if (context.getClickedFace() != Direction.DOWN) return context;
        int size = getBlock() instanceof LargeMachineBlock machine ? machine.structureSize() : 3;
        var core = context.getClickedPos().below(size - 1);
        if (!context.getLevel().getBlockState(core).canBeReplaced(context)) return null;
        return BlockPlaceContext.at(context, core, Direction.DOWN);
    }
}
