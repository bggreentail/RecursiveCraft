package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.data.MachineBinding;
import dev.recursivecraft.minecraft.GuiOnlyRecipes;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.List;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.RecipeHolder;

final class GuiOnlyRecipeExecutor {
    static MachineExecutor.FeedResult feed(ServerPlayer player,IGrid grid,MachineBinding binding,RecipeHolder<?> holder,RecipeSpec<CraftResource> spec,List<CraftResource> preferred,long requested){
        var level=player.server.getLevel(binding.dimension());
        if(level==null||!level.isLoaded(binding.position())||!binding.blockId().toString().equals(GuiOnlyRecipes.machine(holder))
                ||!level.getBlockState(binding.position()).is(net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(binding.blockId())))
            return MachineExecutor.FeedResult.retryable("order.recursivecraft.machine_offline");
        var nativeSpec=nativeSpec(holder,player.registryAccess(),spec);
        if(nativeSpec==null)return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        var output=GuiOnlyRecipes.nativeOutput(holder,player.registryAccess(),nativeSpec.id());
        if(output.isEmpty()||!nativeSpec.output().equals(CraftResource.item(output)))
            return MachineExecutor.FeedResult.fatal("order.recursivecraft.recipe_unavailable");
        var job=VirtualRecipeTransactions.reserve(player,grid,binding,nativeSpec,nativePreferences(nativeSpec,preferred),requested);
        if(job==null){
            boolean refundPending=WorldInteractionBuffer.get(player.server).jobs.containsKey(
                    net.minecraft.core.GlobalPos.of(binding.dimension(),binding.position()));
            return MachineExecutor.FeedResult.retryable(refundPending
                    ?"order.recursivecraft.clear_machine_output":"order.recursivecraft.waiting_inputs");
        }
        long produced=Math.multiplyExact(nativeSpec.outputCount(),job.operations);
        VirtualRecipeTransactions.complete(player,job,AEItemKey.of(output),produced);
        return MachineExecutor.FeedResult.succeeded(produced,0,job.operations);
    }
    static RecipeSpec<CraftResource> nativeSpec(RecipeHolder<?> holder,HolderLookup.Provider registries,
            RecipeSpec<CraftResource> planned) {
        if(holder==null||planned==null)return null;
        return GuiOnlyRecipes.specs(holder,registries).stream()
                .filter(candidate->candidate.id().equals(planned.id())&&candidate.output().equals(planned.output()))
                .findFirst().orElse(null);
    }
    static List<CraftResource> nativePreferences(RecipeSpec<CraftResource> spec,List<CraftResource> preferred) {
        var result = new java.util.ArrayList<CraftResource>();
        for (int i = 0; i < spec.ingredients().size(); i++) {
            var input = spec.ingredients().get(i);
            var selected = i < preferred.size() ? preferred.get(i) : null;
            if (selected == null || !VirtualRecipeTransactions.accepts(input, null, selected))
                selected = preferred.stream().filter(value -> VirtualRecipeTransactions.accepts(input, null, value))
                        .findFirst().orElse(null);
            result.add(selected);
        }
        return result;
    }
}
