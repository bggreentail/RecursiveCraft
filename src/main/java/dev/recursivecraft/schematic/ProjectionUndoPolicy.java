package dev.recursivecraft.schematic;

import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.RedstoneTorchBlock;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Natural fluid evolution does not turn a projected block into a player edit. */
public final class ProjectionUndoPolicy {
    private ProjectionUndoPolicy() {}
    public static boolean matches(BlockState current,BlockState placed) {
        if(current.equals(placed))return true;
        if(current.getBlock()!=placed.getBlock())return false;
        if(current.getBlock() instanceof LiquidBlock)
            return current.getFluidState().getType().isSame(placed.getFluidState().getType());
        if (current.hasProperty(BlockStateProperties.WATERLOGGED))
            current = current.setValue(BlockStateProperties.WATERLOGGED, placed.getValue(BlockStateProperties.WATERLOGGED));
        if (current.getBlock() instanceof RedStoneWireBlock) {
            current=current.setValue(RedStoneWireBlock.POWER,placed.getValue(RedStoneWireBlock.POWER));
            for (var property : RedStoneWireBlock.PROPERTY_BY_DIRECTION.values())
                current=current.setValue(property,placed.getValue(property));
        }
        if (current.getBlock() instanceof DiodeBlock)
            current=current.setValue(BlockStateProperties.POWERED,placed.getValue(BlockStateProperties.POWERED));
        if (current.getBlock() instanceof RepeaterBlock)
            current=current.setValue(BlockStateProperties.LOCKED,placed.getValue(BlockStateProperties.LOCKED));
        if (current.getBlock() instanceof RedstoneTorchBlock || current.getBlock() instanceof RedstoneLampBlock)
            current=current.setValue(BlockStateProperties.LIT,placed.getValue(BlockStateProperties.LIT));
        return current.equals(placed);
    }
}
