package dev.recursivecraft.runtime;

import java.util.List;
import net.neoforged.fml.ModList;
import appeng.blockentity.misc.InscriberBlockEntity;

import dev.recursivecraft.compat.automation.CompatibilityPipeline;
import dev.recursivecraft.compat.automation.CompatibilityPipeline.Adapter;
import dev.recursivecraft.runtime.MachineExecutor.CollectResult;

/** Native collect adapters in explicit compatibility priority order. */
final class MachineCollectionCompatibility {
    static final CompatibilityPipeline<MachineCompatibilityBindings.CollectContext, CollectResult> PIPELINE = new CompatibilityPipeline<>(List.of(
        new Adapter<>("productive-bees", c -> {
            if(ModList.get().isLoaded("productivebees")&&ProductiveBeeExecutor.owns(c.player(),c.receipt().dimension(),c.receipt().position()))
                return ProductiveBeeExecutor.collect(c.player(),c.grid(),c.receipt());
            return null;
        }),
        new Adapter<>("world-interaction-1", c -> {
            if (WorldInteractionExecutor.owns(c.player(), net.minecraft.core.GlobalPos.of(c.receipt().dimension(), c.receipt().position())))
                return WorldInteractionExecutor.collect(c.player(), c.grid(), c.receipt());
            return null;
        }),
        new Adapter<>("collect-1", c -> {
            if (dev.recursivecraft.minecraft.GuiOnlyRecipes.family(c.receipt().blockId().toString()))
                return CollectResult.failed("order.recursivecraft.machine_changed");
            return null;
        }),
        new Adapter<>("spirit-fire-1", c -> {
            if (ModList.get().isLoaded("occultism") && c.receipt().blockId().toString().equals("occultism:spirit_fire"))
                return SpiritFireExecutor.collect(c.player(), c.grid(), c.receipt());
            return null;
        }),
        new Adapter<>("touhou-altar-1", c -> {
            if(TouhouAltarAccess.supports(c.level(),c.receipt().position()))return TouhouAltarAccess.collect(c.player(),c.grid(),c.receipt(),c.returnLimit());
            return null;
        }),
        new Adapter<>("evilcraft-1", c -> {
            if(EvilCraftMachineAccess.environmental(c.level(),c.receipt().position())){var result=EvilCraftMachineAccess.collect(c.player(),c.grid(),c.receipt(),c.returnLimit());if(result!=null)return result;}
            return null;
        }),
        new Adapter<>("food-1", c -> {
            if(FoodMachineAccess.supports(c.level(),c.receipt().position())){var result=FoodMachineAccess.collect(c.player(),c.grid(),c.receipt(),c.returnLimit());if(result!=null)return result;}
            return null;
        }),
        new Adapter<>("natures-aura-1", c -> {
            if(NaturesAuraMachineAccess.supports(c.level(),c.receipt().position())){var result=NaturesAuraMachineAccess.collect(c.player(),c.grid(),c.receipt(),c.returnLimit());if(result!=null)return result;}
            return null;
        }),
        new Adapter<>("draconic-evolution-1", c -> {
            if (ModList.get().isLoaded("draconicevolution")
                    && c.level() != null
                    && DraconicEvolutionMachineExecutor.isMachine(
                            c.level(), c.receipt().position())) {
                return DraconicEvolutionMachineExecutor.collect(c.player(), c.grid(), c.receipt());
            }
            return null;
        }),
        new Adapter<>("mystical-agriculture-1", c -> {
            if (ModList.get().isLoaded("mysticalagriculture")
                    && c.level() != null
                    && MysticalAgricultureMachineExecutor.isAltar(c.level(), c.receipt().position())) {
                return MysticalAgricultureMachineExecutor.collect(c.player(), c.grid(), c.receipt());
            }
            return null;
        }),
        new Adapter<>("mystical-soul-extractor-1", c -> {
            if(ModList.get().isLoaded("mysticalagriculture")&&SoulExtractorExecutor.isMachine(c.level(),c.receipt().position()))
                return SoulExtractorExecutor.collect(c.player(),c.grid(),c.receipt());
            return null;
        }),
        new Adapter<>("ars-nouveau-1", c -> {
            if (ModList.get().isLoaded("ars_nouveau")
                    && c.level() != null
                    && ArsNouveauMachineExecutor.isMachine(c.level(), c.receipt().position())) {
                return ArsNouveauMachineExecutor.collect(c.player(), c.grid(), c.receipt());
            }
            return null;
        }),
        new Adapter<>("jdt-goo-1", c -> {
            if (ModList.get().isLoaded("justdirethings")
                    && c.level() != null
                    && JdtGooExecutor.isMachine(c.level(), c.receipt().position())) {
                return JdtGooExecutor.collect(c.player(), c.grid(), c.receipt());
            }
            return null;
        }),
        new Adapter<>("occultism-1", c -> {
            if (ModList.get().isLoaded("occultism")
                    && c.level() != null
                    && OccultismMachineExecutor.isMachine(c.level(), c.receipt().position())) {
                return OccultismMachineExecutor.collect(c.player(), c.grid(), c.receipt());
            }
            return null;
        }),
        new Adapter<>("campfire-1", c -> {
            if (c.level() != null
                    && c.level().getBlockEntity(c.receipt().position())
                            instanceof net.minecraft.world.level.block.entity.CampfireBlockEntity) {
                return CampfireExecutor.collect(c.player(), c.grid(), c.receipt());
            }
            return null;
        }),
        new Adapter<>("ae-inscriber-1", c -> {
            if (c.level() != null
                    && c.level().getBlockEntity(c.receipt().position()) instanceof InscriberBlockEntity) {
                return AeInscriberExecutor.collect(c.player(), c.grid(), c.receipt());
            }
            return null;
        }),
        new Adapter<>("packet-capability-1", c -> {
            if (c.level() != null && OptionalPacketCraftingSupport.isCapabilityMachine(
                    c.level(), c.receipt().position())) {
                return CapabilityMachineExecutor.collect(c.player(), c.grid(), c.receipt(), c.byproducts(), c.returnLimit());
            }
            return null;
        }),
        new Adapter<>("mekanism-1", c -> {
            if (ModList.get().isLoaded("mekanism")
                    && c.level() != null && MekanismMachineAccess.isMekanismMachine(
                    c.level(), c.receipt().position())) {
                return MekanismMachineExecutor.collect(c.player(), c.grid(), c.receipt(), c.byproducts(), c.returnLimit());
            }
            return null;
        }),
        new Adapter<>("mekanism-2", c -> {
            if (ModList.get().isLoaded("mekanism")
                    && c.receipt().output().kind() != CraftResource.Kind.ITEM) {
                return MekanismMachineExecutor.collect(c.player(), c.grid(), c.receipt(), c.byproducts(), c.returnLimit());
            }
            return null;
        })
    ));
    private MachineCollectionCompatibility() {}
}
