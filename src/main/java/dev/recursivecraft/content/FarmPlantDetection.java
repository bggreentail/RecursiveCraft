package dev.recursivecraft.content;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/** Keep planting identity, visible plant and native harvest identity distinct. */
public final class FarmPlantDetection {
    private FarmPlantDetection() { }

    public static boolean chorus(ItemStack source) {
        return source.is(Items.CHORUS_FRUIT) || source.is(Items.CHORUS_FLOWER);
    }

    public static boolean growthProperty(String name) {
        return name.equals("age") || name.contains("growth") || name.equals("stage");
    }

    /** A mature state must include fruit flags as well as numeric growth stages. */
    public static BlockState matureState(Block block) {
        BlockState state = block.defaultBlockState();
        // Plant identity comes before growth properties: mushrooms, fungi and roots
        // are real BushBlocks without an age field. Harvest their native default
        // state/loot instead of requiring a fake maximum-age state or an ID list.
        // Keep the existing single-bed boundary for age-less two-block decorations.
        boolean growable = block instanceof CropBlock
                || block instanceof BushBlock && !(block instanceof DoublePlantBlock);
        for (var property : state.getProperties()) {
            if (!(property instanceof IntegerProperty integer) || !growthProperty(property.getName())) continue;
            // A generic machine's stage field does not make it a plant.
            if (property.getName().equals("stage")
                    && !(block instanceof BonemealableBlock) && !(block instanceof BushBlock)) continue;
            int maximum = integer.getPossibleValues().stream().mapToInt(Integer::intValue).max().orElse(0);
            state = state.setValue(integer, maximum);
            growable = true;
        }
        if (block == Blocks.CAVE_VINES || block == Blocks.CAVE_VINES_PLANT) {
            state = state.setValue(BlockStateProperties.BERRIES, true);
            growable = true;
        }
        return growable ? state : null;
    }
}
