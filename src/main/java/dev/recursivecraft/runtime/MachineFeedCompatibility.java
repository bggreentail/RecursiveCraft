package dev.recursivecraft.runtime;

import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.neoforged.fml.ModList;
import appeng.blockentity.misc.InscriberBlockEntity;
import appeng.recipes.handlers.InscriberRecipe;

import dev.recursivecraft.compat.automation.CompatibilityPipeline;
import dev.recursivecraft.compat.automation.CompatibilityPipeline.Adapter;
import dev.recursivecraft.runtime.MachineExecutor.FeedResult;

/** Native feed adapters in explicit compatibility priority order. */
final class MachineFeedCompatibility {
    static final CompatibilityPipeline<MachineCompatibilityBindings.FeedContext, FeedResult> PIPELINE = new CompatibilityPipeline<>(List.of(
        new Adapter<>("productive-bees", c -> {
            if(ModList.get().isLoaded("productivebees")&&dev.recursivecraft.minecraft.ProductiveBeeRecipes.supports(c.holder)) {
                if(c.requestedOperations<1||c.spec==null||!c.spec.output().equals(c.outputResource))return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
                return ProductiveBeeExecutor.feed(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources);
            }
            return null;
        }),
        new Adapter<>("vanilla-brewing-1", c -> {
            if(c.level!=null&&c.level.isLoaded(c.binding.position())
                    &&c.level.getBlockEntity(c.binding.position()) instanceof net.minecraft.world.level.block.entity.BrewingStandBlockEntity)
                return BrewingExecutor.feed(c.player,c.grid,c.binding,c.spec,c.preferredResources,c.requestedOperations);
            return null;
        }),
        new Adapter<>("mekanism-conversion-1", c -> {
            if(ModList.get().isLoaded("mekanism")&&MekanismConversionExecutor.supports(c.holder))
                return MekanismConversionExecutor.feed(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources,c.requestedOperations);
            return null;
        }),
        new Adapter<>("mystical-soul-extractor-1", c -> {
            if(ModList.get().isLoaded("mysticalagriculture")&&SoulExtractorExecutor.isRecipe(c.holder))
                return SoulExtractorExecutor.feed(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources,c.requestedOperations);
            return null;
        }),
        new Adapter<>("lightning-ritual-1", c -> {
            if(dev.recursivecraft.minecraft.LightningRitualRecipes.definition(c.holder)!=null)
                return LightningRitualExecutor.feed(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources);
            return null;
        }),
        new Adapter<>("gui-only-1", c -> {
            if(dev.recursivecraft.minecraft.GuiOnlyRecipes.supports(c.holder))
                return GuiOnlyRecipeExecutor.feed(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources,c.requestedOperations);
            return null;
        }),
        new Adapter<>("actually-additions-1", c -> {
            if(ModList.get().isLoaded("actuallyadditions")&&dev.recursivecraft.minecraft.ActuallyAdditionsRecipes.supports(c.holder))
                return ActuallyAdditionsExecutor.feed(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources);
            return null;
        }),
        new Adapter<>("world-interaction-1", c -> {
            if (c.binding.blockId().equals(WorldInteractionExecutor.VIRTUAL)
                    || c.binding.recipeFamilies().contains(LightningGeneration.FAMILY))
                return WorldInteractionExecutor.feed(c.player, c.grid, c.binding, c.holder, c.spec, c.preferredResources, c.requestedOperations);
            return null;
        }),
        new Adapter<>("touhou-altar-1", c -> {
            if(TouhouAltarAccess.supports(c.level,c.binding.position()))return TouhouAltarAccess.feed(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources);
            return null;
        }),
        new Adapter<>("batch-policy-1", c -> {

            c.requestedOperations = MachineBatchPolicy.limit(c.binding.blockId(), c.requestedOperations);
            return null;
        }),
        new Adapter<>("evilcraft-1", c -> {
            if(EvilCraftMachineAccess.supports(c.level,c.binding.position())){
                if(c.spec==null||c.requestedOperations<1||!c.spec.output().equals(c.outputResource))return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
                if(EvilCraftMachineAccess.environmental(c.level,c.binding.position()))return EvilCraftMachineAccess.feedEnvironmental(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources);
                if(!EvilCraftMachineAccess.canFeed(c.level,c.binding.position(),c.holder,c.spec,c.preferredResources))return FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
                c.requestedOperations=Math.min(1,c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("food-1", c -> {
            if(FoodMachineAccess.supports(c.level,c.binding.position()))return c.spec==null||c.requestedOperations<1||!c.spec.output().equals(c.outputResource)?FeedResult.fatal("order.recursivecraft.recipe_unavailable"):FoodMachineAccess.feed(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources);
            return null;
        }),
        new Adapter<>("natures-aura-1", c -> {
            if(NaturesAuraMachineAccess.supports(c.level,c.binding.position())){
                if(c.spec==null||c.requestedOperations<1||!c.spec.output().equals(c.outputResource))return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
                if(dev.recursivecraft.minecraft.RecipeFamilies.of(c.holder.value()).equals("naturesaura:tree_ritual")||dev.recursivecraft.minecraft.RecipeFamilies.of(c.holder.value()).equals("naturesaura:offering"))return NaturesAuraMachineAccess.feed(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources);
                if(!NaturesAuraMachineAccess.canFeed(c.level,c.binding.position(),c.holder,c.preferredResources))return FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
                c.requestedOperations=Math.min(1,c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("forbidden-arcanus-1", c -> {
            if(ForbiddenArcanusMachineAccess.supports(c.level,c.binding.position())){
                if(c.spec==null||c.requestedOperations<1||!c.spec.output().equals(c.outputResource))return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
                if(ModList.get().isLoaded("forbidden_arcanus")&&dev.recursivecraft.minecraft.ForbiddenArcanusRecipes.supports(c.holder))return ForbiddenArcanusMachineAccess.feedRitual(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources);
                if(!ForbiddenArcanusMachineAccess.canFeed(c.level,c.binding.position(),c.holder,c.preferredResources))return FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
                c.requestedOperations=Math.min(1,c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("oritech-1", c -> {
            if(OritechMachineAccess.supports(c.level,c.binding.position())){
                if(c.spec==null||c.requestedOperations<1||!c.spec.output().equals(c.outputResource))return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
                if(!OritechMachineAccess.canFeed(c.level,c.binding.position(),c.holder,c.spec,c.preferredResources))return FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
                c.requestedOperations=Math.min(1,c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("immersive-engineering-1", c -> {
            if(ImmersiveEngineeringMachineAccess.supports(c.level,c.binding.position())) {
                if(c.spec==null||c.requestedOperations<1)return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
                if(!BuiltInRegistries.BLOCK.getKey(c.level.getBlockState(c.binding.position()).getBlock()).equals(c.binding.blockId()))return FeedResult.retryable("order.recursivecraft.machine_offline");
                if(!ImmersiveEngineeringMachineAccess.canFeed(c.level,c.binding.position(),c.holder,c.preferredResources))return FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
                if(ImmersiveEngineeringMachineAccess.arc(c.level,c.binding.position()))return ImmersiveEngineeringMachineAccess.feedArc(c.player,c.grid,c.binding,c.holder,c.spec,c.preferredResources);
                c.requestedOperations=Math.min(1,c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("pneumaticcraft-1", c -> {
            // MI templates/chanced consumption remain physically in input slots. One native frame
            // at a time allows the next frame to reuse leftovers instead of multiplying templates.
            if (PneumaticCraftMachineAccess.pressure(c.player.server.getLevel(c.binding.dimension()),c.binding.position()))
                return c.spec==null||c.requestedOperations<1?FeedResult.fatal("order.recursivecraft.recipe_unavailable")
                        :PneumaticCraftMachineAccess.feedPressure(c.player,c.grid,c.binding,c.spec,c.preferredResources);
            return null;
        }),
        new Adapter<>("modern-industrialization-1", c -> {
            if (ModernIndustrializationMachineAccess.supports(c.player.server.getLevel(c.binding.dimension()),c.binding.position())
                    || c.binding.blockId().getNamespace().equals("pneumaticcraft"))
                c.requestedOperations = Math.min(1, c.requestedOperations);
            return null;
        }),
        new Adapter<>("modern-industrialization-2", c -> {
            if(ModernIndustrializationMachineAccess.supports(c.level,c.binding.position())&&ModernIndustrializationMachineAccess.busy(c.level,c.binding.position()))
                return FeedResult.retryable("order.recursivecraft.machine_materials_blocked");
            return null;
        }),
        new Adapter<>("enderio-1", c -> {
            if(ModList.get().isLoaded("enderio")) {
                var level=c.player.server.getLevel(c.binding.dimension());
                if(level!=null&&level.isLoaded(c.binding.position())&&EnderIoMachineAccess.impossible(level,c.binding.position(),c.holder,c.outputResource))
                    return FeedResult.fatal("order.recursivecraft.probability_zero");
            }
            return null;
        }),
        new Adapter<>("batch-policy-2", c -> {
            if (MachineBatchPolicy.singleRecipe(c.binding.blockId())) {
                if (c.spec == null || c.requestedOperations < 1) {
                    return FeedResult.fatal("order.recursivecraft.recipe_unavailable");
                }
                ServerLevel orbLevel = c.player.server.getLevel(c.binding.dimension());
                if (orbLevel == null || !orbLevel.isLoaded(c.binding.position())
                        || !BuiltInRegistries.BLOCK.getKey(orbLevel.getBlockState(c.binding.position()).getBlock())
                                .equals(c.binding.blockId())
                        || !MachineAccess.isAutomatable(orbLevel, c.binding.position())) {
                    return FeedResult.retryable("order.recursivecraft.machine_offline");
                }
                // One complete operation only. A reserved orb is never fed again until collection finishes.
                FeedResult cleanup = MachineExecutor.cleanupBeforeFeed(c.player, c.grid, c.binding);
                if (cleanup != null) return cleanup;
            }
            return null;
        }),
        new Adapter<>("mystical-agriculture-1", c -> {
            if (ModList.get().isLoaded("mysticalagriculture")
                    && MysticalAgricultureMachineExecutor.isRecipe(c.holder)) {
                FeedResult cleanup = MachineExecutor.cleanupBeforeFeed(c.player, c.grid, c.binding);
                if (cleanup != null) return cleanup;
                return MysticalAgricultureMachineExecutor.feedBatch(
                        c.player, c.grid, c.binding, c.holder, c.spec, c.outputResource,
                        c.preferredResources, c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("ars-nouveau-1", c -> {
            if (ModList.get().isLoaded("ars_nouveau")
                    && ArsNouveauMachineExecutor.isRecipe(c.holder)) {
                FeedResult cleanup = MachineExecutor.cleanupBeforeFeed(c.player, c.grid, c.binding);
                if (cleanup != null) return cleanup;
                return ArsNouveauMachineExecutor.feedBatch(
                        c.player, c.grid, c.binding, c.holder, c.spec, c.outputResource,
                        c.preferredResources, c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("jdt-goo-1", c -> {
            // Goo needs no pre-feed cleanup: a face is either free, converting, or finished, so the
            // executor's own re-validation is the whole story and clearing a face would cancel a run.
            if (ModList.get().isLoaded("justdirethings") && JdtGooExecutor.isRecipe(c.holder)) {
                return JdtGooExecutor.feedBatch(
                        c.player, c.grid, c.binding, c.holder, c.spec, c.outputResource,
                        c.preferredResources, c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("spirit-fire-1", c -> {
            if (ModList.get().isLoaded("occultism") && SpiritFireExecutor.isRecipe(c.holder)) {
                var cleanup = SpiritFireExecutor.reclaim(c.player, c.grid,
                        net.minecraft.core.GlobalPos.of(c.binding.dimension(), c.binding.position()));
                if (!cleanup.complete()) return FeedResult.retryable(cleanup.message());
                return SpiritFireExecutor.feed(c.player, c.grid, c.binding, c.holder, c.spec, c.outputResource,
                        c.preferredResources, c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("occultism-1", c -> {
            if (ModList.get().isLoaded("occultism")
                    && OccultismMachineExecutor.isRecipe(c.holder)) {
                FeedResult cleanup = MachineExecutor.cleanupBeforeFeed(c.player, c.grid, c.binding);
                if (cleanup != null) return cleanup;
                return OccultismMachineExecutor.feedBatch(
                        c.player, c.grid, c.binding, c.holder, c.spec, c.outputResource,
                        c.preferredResources, c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("draconic-evolution-1", c -> {
            if (ModList.get().isLoaded("draconicevolution")
                    && DraconicEvolutionMachineExecutor.isRecipe(c.holder)) {
                FeedResult cleanup = MachineExecutor.cleanupBeforeFeed(c.player, c.grid, c.binding);
                if (cleanup != null) return cleanup;
                return DraconicEvolutionMachineExecutor.feedBatch(
                        c.player, c.grid, c.binding, c.holder, c.spec,
                        c.preferredResources, c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("campfire-1", c -> {
            if (c.holder != null && c.holder.value() instanceof CampfireCookingRecipe) {
                return CampfireExecutor.feedBatch(
                        c.player, c.grid, c.binding, c.holder, c.spec, c.outputResource,
                        c.preferredResources, c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("ae-inscriber-1", c -> {
            if (c.holder != null && c.holder.value() instanceof InscriberRecipe
                    && c.player.server.getLevel(c.binding.dimension()) != null
                    && c.player.server.getLevel(c.binding.dimension()).getBlockEntity(c.binding.position())
                            instanceof InscriberBlockEntity) {
                FeedResult cleanup = MachineExecutor.cleanupBeforeFeed(c.player, c.grid, c.binding);
                if (cleanup != null) return cleanup;
                return AeInscriberExecutor.feedBatch(
                        c.player, c.grid, c.binding, c.holder, c.outputResource, c.preferredResources, c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("packet-capability-1", c -> {
            if (c.level != null && OptionalPacketCraftingSupport.isCapabilityMachine(
                    c.level, c.binding.position())) {
                return CapabilityMachineExecutor.feedBatch(
                        c.player, c.grid, c.binding, c.spec, c.outputResource,
                        c.preferredResources, c.requestedOperations);
            }
            return null;
        }),
        new Adapter<>("mekanism-1", c -> {
            if (ModList.get().isLoaded("mekanism") && (MekanismMachineExecutor.isRecipe(c.holder)
                    || (c.level != null && MekanismMachineAccess.isMekanismMachine(
                            c.level, c.binding.position()))
                    || c.outputResource.kind() != CraftResource.Kind.ITEM
                    || (c.spec != null && c.spec.ingredients().stream().anyMatch(input ->
                            input.alternatives().stream().anyMatch(
                                    value -> value.kind() != CraftResource.Kind.ITEM))))) {
                FeedResult cleanup = MachineExecutor.cleanupBeforeFeed(c.player, c.grid, c.binding);
                if (cleanup != null) return cleanup;
                return MekanismMachineExecutor.feedBatch(
                        c.player, c.grid, c.binding, c.spec, c.outputResource, c.preferredResources, c.requestedOperations);
            }
            return null;
        })
    ));
    private MachineFeedCompatibility() {}
}
