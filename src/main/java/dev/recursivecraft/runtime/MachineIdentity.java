package dev.recursivecraft.runtime;

import dev.recursivecraft.data.*;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

/** Systems register independently; a physical inventory still has one active receipt owner. */
final class MachineIdentity {
    static BlockPos primary(ServerLevel level, BlockPos pos) {
        if (level == null || !level.isLoaded(pos)) return pos;
        var touhou=TouhouAltarAccess.primary(level,pos);if(!touhou.equals(pos))return touhou;
        var na=NaturesAuraMachineAccess.primary(level,pos);if(!na.equals(pos))return na;
        var fa=ForbiddenArcanusMachineAccess.primary(level,pos);if(!fa.equals(pos))return fa;
        var ori=OritechMachineAccess.primary(level,pos);if(!ori.equals(pos))return ori;
        var pnc=PneumaticCraftMachineAccess.primary(level,pos);if(!pnc.equals(pos))return pnc;
        var ie=ImmersiveEngineeringMachineAccess.primary(level,pos);if(!ie.equals(pos))return ie;
        var state=level.getBlockState(pos);
        if (!BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("enderio_evolution")) return pos;
        var dummy=state.getProperties().stream().filter(p->p.getName().equals("is_dummy")).findFirst().orElse(null);
        if (dummy instanceof net.minecraft.world.level.block.state.properties.BooleanProperty flag
                && state.getValue(flag) && level.isLoaded(pos.below())
                && level.getBlockState(pos.below()).is(state.getBlock())) return pos.below();
        return pos;
    }
    static void migrate(MinecraftServer server, CraftlineSavedData data) {
        for(var alias:data.allBindings()) {
            var primary=primary(server.getLevel(alias.dimension()),alias.position());
            if(primary.equals(alias.position()))continue;
            var kept=data.bindingAt(alias.networkAnchor(),alias.dimension(),primary);
            if(kept==null) {
                kept=new MachineBinding(alias.id(),alias.owner(),alias.networkAnchor(),alias.dimension(),primary,
                        alias.blockId(),alias.jeiTypes(),alias.recipeFamilies(),alias.externalRecipes(),alias.boundAt());
                data.putBinding(kept);
            }
            for(var order:data.ordersToTick())for(var wait:order.machineWaits()) {
                if(!wait.dimension().equals(alias.dimension())
                        ||!primary(server.getLevel(wait.dimension()),wait.position()).equals(primary)
                        ||(wait.supply()!=null?!alias.id().equals(wait.supply().bindingId)
                            :!AeNetworkLink.same(order.networkAnchor(),alias.networkAnchor())))continue;
                if(wait.supply()!=null)wait.supply().bindingId=kept.id();
                order.remapMachineWait(wait,new CraftOrder.MachineWait(wait.dimension(),primary,wait.blockId(),wait.output(),
                        wait.expectedAmount(),wait.baseline(),wait.operations(),wait.stepIndex(),wait.supply()));
                // Old alias cleanup may have collected another lane's output. Never fabricate a receipt.
                if(!order.terminal())order.waitFor(CraftOrder.Status.PAUSED,"order.recursivecraft.alias_receipt_review",server.overworld().getGameTime());
            }
            MachineRecoveryService.remap(server,alias,kept);
            if(!alias.id().equals(kept.id()))data.removeBinding(alias.id());
            data.changed();
        }
    }
}
