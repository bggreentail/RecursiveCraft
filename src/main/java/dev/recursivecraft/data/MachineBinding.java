package dev.recursivecraft.data;

import java.util.Set;
import java.util.UUID;
import java.util.List;
import dev.recursivecraft.runtime.ExternalRecipeSnapshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

public record MachineBinding(
        UUID id,
        UUID owner,
        GlobalPos networkAnchor,
        ResourceKey<Level> dimension,
        BlockPos position,
        ResourceLocation blockId,
        Set<ResourceLocation> jeiTypes,
        Set<String> recipeFamilies,
        List<ExternalRecipeSnapshot> externalRecipes,
        long boundAt) {

    public MachineBinding {
        position = position.immutable();
        jeiTypes = Set.copyOf(jeiTypes);
        recipeFamilies = recipeFamilies.stream().map(f->switch(f){
            case "enderio:enchanter"->"enderio:enchanting";
            case "actuallyadditions:empowering"->"actuallyadditions:empower";
            case "mysticalagriculture:soul_extractor"->"mysticalagriculture:soul_extraction";
            default->f;
        }).collect(java.util.stream.Collectors.toUnmodifiableSet());
        // Older bindings stored JEI's single 0.5-soul display as a physical
        // output recipe. The native extractor adapter owns every jar stage.
        externalRecipes = blockId.toString().equals("mysticalagriculture:soul_extractor")
                ? List.of() : List.copyOf(externalRecipes);
    }
}
