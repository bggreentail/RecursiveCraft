package dev.recursivecraft.schematic;

import com.direwolf20.buildinggadgets2.util.datatypes.StatePos;
import com.direwolf20.buildinggadgets2.util.datatypes.Template;
import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Direct BG2-backed translation, kept behind {@link BuildingGadgetsTemplate}'s reflective loader. */
public final class BuildingGadgetsTemplateImpl extends BuildingGadgetsTemplate {
    public BuildingGadgetsTemplateImpl() {
    }

    @Override
    protected String toJson0(Schematic schematic, String name) {
        ArrayList<StatePos> statePosList = new ArrayList<>();
        for (int y = 0; y < schematic.height(); y++) {
            for (int z = 0; z < schematic.length(); z++) {
                for (int x = 0; x < schematic.width(); x++) {
                    int index = schematic.blockAt(x, y, z);
                    BlockState state = schematic.palette().get(index);
                    if (state == null || state.isAir() || state.is(Blocks.STRUCTURE_VOID)) continue;
                    statePosList.add(new StatePos(state, new BlockPos(x, y, z)));
                }
            }
        }
        return new Template(name, statePosList).toJson();
    }
}
