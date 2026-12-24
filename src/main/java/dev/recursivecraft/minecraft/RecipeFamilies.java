package dev.recursivecraft.minecraft;

import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeType;

public final class RecipeFamilies {
    private RecipeFamilies() {
    }

    public static String of(Recipe<?> recipe) {
        RecipeType<?> type = recipe.getType();
        if (type == RecipeType.CRAFTING) return "crafting";
        if (type == RecipeType.SMELTING) return "smelting";
        if (type == RecipeType.BLASTING) return "blasting";
        if (type == RecipeType.SMOKING) return "smoking";
        if (type == RecipeType.CAMPFIRE_COOKING) return "campfire_cooking";
        if (type == RecipeType.STONECUTTING) return "stonecutting";
        if (type == RecipeType.SMITHING) return "smithing";
        ResourceLocation id = BuiltInRegistries.RECIPE_TYPE.getKey(type);
        return id == null ? type.toString() : id.toString();
    }

    public static Resolution resolveJeiTypes(Set<ResourceLocation> requested, Set<String> loadedFamilies) {
        Set<ResourceLocation> acceptedTypes = new LinkedHashSet<>();
        Set<String> families = new LinkedHashSet<>();
        for (ResourceLocation jeiType : requested) {
            String family = ofJeiType(jeiType);
            if (loadedFamilies.contains(family)) {
                acceptedTypes.add(jeiType);
                families.add(family);
            }
        }
        return new Resolution(acceptedTypes, families);
    }

    public static String ofJeiType(ResourceLocation jeiType) {
        String id = jeiType.toString();
        if(id.equals("touhou_little_maid:altar"))return "touhou_little_maid:altar_recipe";
        if(id.equals("forbidden_arcanus:hephaestus_smithing"))return ForbiddenArcanusRecipes.FAMILY;
        if(id.equals("enderio:enchanter"))return "enderio:enchanting";
        if(id.equals("actuallyadditions:empowering"))return "actuallyadditions:empower";
        if(id.equals("mysticalagriculture:soul_extractor"))return "mysticalagriculture:soul_extraction";
        if (id.equals("mekanism:condensentrating") || id.equals("mekanism:decondensentrating")) {
            return "mekanism:rotary";
        }
        // Just Dire Things spells goo conversions differently in the serialiser, the recipe type and
        // the JEI category, so the JEI uid has to be folded onto the recipe type the planner indexes.
        String goo = dev.recursivecraft.runtime.JustDireGooCompat.canonicalFamily(id);
        if (goo != null) return goo;
        return jeiType.getNamespace().equals("minecraft") ? jeiType.getPath() : id;
    }

    public record Resolution(Set<ResourceLocation> jeiTypes, Set<String> families) {
        public Resolution {
            jeiTypes = Set.copyOf(jeiTypes);
            families = Set.copyOf(families);
        }

        public boolean isEmpty() {
            return families.isEmpty();
        }
    }
}
