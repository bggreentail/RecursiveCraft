package dev.recursivecraft.runtime;

import com.klikli_dev.occultism.crafting.recipe.RitualRecipe;
import com.klikli_dev.occultism.registry.OccultismRecipes;
import dev.recursivecraft.data.MachineBinding;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.RecipeHolder;

/** Shape-only discovery. Full ritual matching requires ingredients already on the bowls. */
final class OccultismRitualSupport {
    private OccultismRitualSupport() {}

    static boolean matchesCircle(ServerLevel level, BlockPos pos, RitualRecipe recipe) {
        return recipe.getPentacle() != null && recipe.getPentacle().validate(level, pos) != null;
    }

    static Set<String> available(MinecraftServer server, List<MachineBinding> bindings) {
        Set<String> result = new HashSet<>();
        for (MachineBinding binding : bindings) {
            ServerLevel level = server.getLevel(binding.dimension());
            if (!binding.recipeFamilies().contains("occultism:ritual") || level == null
                    || !OccultismMachineExecutor.isMachine(level, binding.position())) continue;
            var recipes = RitualCircleRecipes.select(
                    level.getRecipeManager().getAllRecipesFor(OccultismRecipes.RITUAL_TYPE.get()),
                    holder -> holder.value().getPentacleId(),
                    holder -> !holder.value().getResultItem(level.registryAccess()).isEmpty(),
                    holder -> matchesCircle(level, binding.position(), holder.value()));
            recipes.forEach(holder -> result.add(holder.id().toString()));
        }
        return Set.copyOf(result);
    }

    static boolean allowed(RecipeHolder<?> holder, Set<String> available) {
        return holder == null || !(holder.value() instanceof RitualRecipe)
                || available.contains(holder.id().toString());
    }
}
