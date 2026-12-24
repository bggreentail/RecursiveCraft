package dev.recursivecraft.minecraft;

import dev.recursivecraft.compat.automation.CompatibilityPipeline;
import dev.recursivecraft.compat.automation.CompatibilityPipeline.Adapter;
import dev.recursivecraft.planner.RecipeSpec;
import dev.recursivecraft.runtime.CraftResource;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.fml.ModList;
import java.util.List;

/** Native recipe adapters. A claimed empty result must never fall through to generic decoding. */
final class RecipeCompatibilityBindings {
    record Context(RecipeHolder<?> holder, HolderLookup.Provider registries) {}
    static final CompatibilityPipeline<Context,List<RecipeSpec<CraftResource>>> DECODERS =
            new CompatibilityPipeline<>(List.of(
        new Adapter<>("ProductiveBeeRecipes", c -> {
            if(ModList.get().isLoaded("productivebees")&&ProductiveBeeRecipes.supports(c.holder))return ProductiveBeeRecipes.specs(c.holder);
            return null;
        }),
        new Adapter<>("TouhouAltarRecipes", c -> {
            var holder=c.holder; var registries=c.registries;
            if(ModList.get().isLoaded("touhou_little_maid")&&TouhouAltarRecipes.supports(holder))return TouhouAltarRecipes.specs(holder);
            return null;
        }),
        new Adapter<>("SophisticatedStorageRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if (SophisticatedStorageRecipeSupport.supports(holder)) return SophisticatedStorageRecipeSupport.specsFor(holder, registries);
            return null;
        }),
        new Adapter<>("LightningRitualRecipes", c -> {
            var holder=c.holder; var registries=c.registries;

            var ritual=LightningRitualRecipes.specs(holder);
            if(!ritual.isEmpty())return ritual;
            return null;
        }),
        new Adapter<>("Ae2LtRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if(Ae2LtRecipeSupport.supports(holder))return Ae2LtRecipeSupport.specs(holder,registries);
            return null;
        }),
        new Adapter<>("ActuallyAdditionsRecipes", c -> {
            var holder=c.holder; var registries=c.registries;

            if(ModList.get().isLoaded("actuallyadditions")&&ActuallyAdditionsRecipes.supports(holder))return ActuallyAdditionsRecipes.specs(holder,registries);
            return null;
        }),
        new Adapter<>("GuiOnlyRecipes", c -> {
            var holder=c.holder; var registries=c.registries;

            if(GuiOnlyRecipes.supports(holder))return GuiOnlyRecipes.specs(holder,registries);
            return null;
        }),
        new Adapter<>("UselessRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if(UselessRecipeSupport.supports(holder))return UselessRecipeSupport.specsFor(holder,registries);
            return null;
        }),
        new Adapter<>("WorldInteractionRecipes", c -> {
            var holder=c.holder; var registries=c.registries;

            if(WorldInteractionRecipes.supports(holder))return WorldInteractionRecipes.specs(holder,registries);
            return null;
        }),
        new Adapter<>("EnderIoRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if(ModList.get().isLoaded("enderio")) {
                var ender=EnderIoRecipeSupport.specs(holder);if(!ender.isEmpty())return ender;
            }
            return null;
        }),
        new Adapter<>("AdvancedAeRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if (AdvancedAeRecipeSupport.supports(holder)) return AdvancedAeRecipeSupport.specsFor(holder);
            return null;
        }),
        new Adapter<>("IndustrialForegoingRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if (ModList.get().isLoaded("industrialforegoing") && IndustrialForegoingRecipeSupport.supports(holder))
                return IndustrialForegoingRecipeSupport.specs(holder);
            return null;
        }),
        new Adapter<>("PneumaticCraftRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if (ModList.get().isLoaded("pneumaticcraft") && PneumaticCraftRecipeSupport.supports(holder))
                return PneumaticCraftRecipeSupport.specs(holder);
            return null;
        }),
        new Adapter<>("ImmersiveEngineeringRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if (ModList.get().isLoaded("immersiveengineering") && ImmersiveEngineeringRecipeSupport.supports(holder))
                return ImmersiveEngineeringRecipeSupport.specs(holder);
            return null;
        }),
        new Adapter<>("OritechRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if(ModList.get().isLoaded("oritech")&&OritechRecipeSupport.supports(holder))return OritechRecipeSupport.specs(holder);
            return null;
        }),
        new Adapter<>("ForbiddenArcanusRecipes", c -> {
            var holder=c.holder; var registries=c.registries;

            if(ModList.get().isLoaded("forbidden_arcanus")&&ForbiddenArcanusRecipes.supports(holder))return ForbiddenArcanusRecipes.specs(holder);
            return null;
        }),
        new Adapter<>("EvilCraftRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if(ModList.get().isLoaded("evilcraft")&&EvilCraftRecipeSupport.supports(holder))return EvilCraftRecipeSupport.specs(holder,registries);
            return null;
        }),
        new Adapter<>("FarmersDelightRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if(ModList.get().isLoaded("farmersdelight")&&FoodRecipeSupport.farmers(holder))return FoodRecipeSupport.farmersSpecs(holder,registries);
            return null;
        }),
        new Adapter<>("CookingForBlockheadsRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if(ModList.get().isLoaded("cookingforblockheads")&&FoodRecipeSupport.toaster(holder))return FoodRecipeSupport.toasterSpecs(holder,registries);
            return null;
        }),
        new Adapter<>("NaturesAuraRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if(ModList.get().isLoaded("naturesaura")&&NaturesAuraRecipeSupport.supports(holder))return NaturesAuraRecipeSupport.specs(holder);
            return null;
        }),
        new Adapter<>("ExtendedAeRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if (ExtendedAeRecipeSupport.supports(holder)) return ExtendedAeRecipeSupport.specsFor(holder, registries);
            return null;
        }),
        new Adapter<>("MysticalAgricultureRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if (ModList.get().isLoaded("mysticalagriculture")) {
                List<RecipeSpec<CraftResource>> mystical =
                        MysticalAgricultureRecipeSupport.specsFor(holder, registries);
                if (!mystical.isEmpty()) return mystical;
            }
            return null;
        }),
        new Adapter<>("ArsNouveauRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if (ModList.get().isLoaded("ars_nouveau")) {
                List<RecipeSpec<CraftResource>> ars = ArsNouveauRecipeSupport.specsFor(holder, registries);
                if (!ars.isEmpty()) return ars;
            }
            return null;
        }),
        new Adapter<>("JdtGooRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            // JDT goo spread: block-to-block, and getResultItem() is deliberately empty, so this must be
            // decoded before any generic path can discard it.
            if (ModList.get().isLoaded("justdirethings") && JdtGooRecipeSupport.supports(holder)) {
                return JdtGooRecipeSupport.specsFor(holder, registries);
            }
            return null;
        }),
        new Adapter<>("OccultismRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if (ModList.get().isLoaded("occultism")) {
                if (holder.value() instanceof dev.recursivecraft.content.PentaclePackageRecipe pack) {
                    return List.of(dev.recursivecraft.runtime.PentacleBlueprint.get(pack)
                            .spec(holder.id().toString(), pack.getResultItem(registries)));
                }
                List<RecipeSpec<CraftResource>> occultism = OccultismRecipeSupport.specsFor(holder, registries);
                if (!occultism.isEmpty()) return occultism;
            }
            return null;
        }),
        new Adapter<>("DraconicEvolutionRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if (ModList.get().isLoaded("draconicevolution")
                    && DraconicEvolutionRecipeSupport.isRecipe(holder)) {
                return DraconicEvolutionRecipeSupport.specsFor(holder, registries);
            }
            return null;
        }),
        new Adapter<>("AeInscriber", c -> {
            var holder=c.holder; var registries=c.registries;

            RecipeSpec<CraftResource> inscriber = UnifiedRecipeIndex.inscriberSpec(holder);
            if (inscriber != null) return List.of(inscriber);
            return null;
        }),
        new Adapter<>("MekanismRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            if (ModList.get().isLoaded("mekanism")) {
                List<RecipeSpec<CraftResource>> mekanism = MekanismRecipeSupport.specs(holder);
                if (!mekanism.isEmpty()) return mekanism;
            }
            return null;
        }),
        new Adapter<>("ModernIndustrializationRecipeSupport", c -> {
            var holder=c.holder; var registries=c.registries;

            // MI's vanilla getIngredients implementation mutates Ingredient#getItems stacks.
            // AllTheLeaks deliberately locks those cached stacks, so use MI's own immutable
            // recipe records instead of entering the generic path.
            if (ModernIndustrializationRecipeSupport.isRecipe(holder)) {
                return ModernIndustrializationRecipeSupport.specsFor(holder);
            }
            return null;
        })
    ));
    private RecipeCompatibilityBindings() {}
}
