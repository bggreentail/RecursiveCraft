package dev.recursivecraft.runtime;

import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;
import appeng.blockentity.misc.InscriberBlockEntity;

import dev.recursivecraft.compat.automation.CompatibilityPipeline;
import dev.recursivecraft.compat.automation.CompatibilityPipeline.Adapter;
import dev.recursivecraft.runtime.MachineExecutor.ReclaimResult;

/** Native reclaim adapters in explicit compatibility priority order. */
final class MachineRecoveryCompatibility {
    static final CompatibilityPipeline<MachineCompatibilityBindings.ReclaimContext, ReclaimResult> PIPELINE = new CompatibilityPipeline<>(List.of(
        new Adapter<>("productive-bees", c -> {
            if(ModList.get().isLoaded("productivebees")&&ProductiveBeeExecutor.owns(c.player(),c.level().dimension(),c.position()))
                return ProductiveBeeExecutor.reclaim(c.player(),c.grid(),net.minecraft.core.GlobalPos.of(c.level().dimension(),c.position()));
            return null;
        }),
        new Adapter<>("manual-pattern-1", c -> {
            if (c.level().getBlockEntity(c.position()) instanceof dev.recursivecraft.content.ManualPatternProviderBlockEntity provider)
                return ManualPatternExecutor.reclaim(c.player(), c.grid(), provider);
            return null;
        }),
        new Adapter<>("spirit-fire-1", c -> {
            if (ModList.get().isLoaded("occultism") && VanillaStationSupport.isSpiritFire(c.level().getBlockState(c.position())))
                return SpiritFireExecutor.reclaim(c.player(), c.grid(), net.minecraft.core.GlobalPos.of(c.level().dimension(), c.position()));
            return null;
        }),
        new Adapter<>("draconic-evolution-1", c -> {
            if (ModList.get().isLoaded("draconicevolution")
                    && DraconicEvolutionMachineExecutor.isMachine(c.level(), c.position())) {
                return DraconicEvolutionMachineExecutor.reclaimAll(
                        c.player(), c.grid(), c.level(), c.position());
            }
            return null;
        }),
        new Adapter<>("mystical-agriculture-1", c -> {
            if (ModList.get().isLoaded("mysticalagriculture")
                    && MysticalAgricultureMachineExecutor.isAltar(c.level(), c.position())) {
                return MysticalAgricultureMachineExecutor.reclaimAll(c.player(), c.grid(), c.level(), c.position());
            }
            return null;
        }),
        new Adapter<>("mystical-soul-extractor-1", c -> {
            if(ModList.get().isLoaded("mysticalagriculture")&&SoulExtractorExecutor.isMachine(c.level(),c.position()))
                return SoulExtractorExecutor.reclaim(c.player(),c.grid(),c.level(),c.position(),c.force());
            return null;
        }),
        new Adapter<>("ars-nouveau-1", c -> {
            if (ModList.get().isLoaded("ars_nouveau")
                    && ArsNouveauMachineExecutor.isMachine(c.level(), c.position())) {
                return ArsNouveauMachineExecutor.reclaimAll(c.player(), c.grid(), c.level(), c.position(), c.force());
            }
            return null;
        }),
        new Adapter<>("jdt-goo-1", c -> {
            if (ModList.get().isLoaded("justdirethings")
                    && JdtGooExecutor.isMachine(c.level(), c.position())) {
                return JdtGooExecutor.reclaimAll(c.player(), c.grid(), c.level(), c.position(), c.force());
            }
            return null;
        }),
        new Adapter<>("occultism-1", c -> {
            if (ModList.get().isLoaded("occultism")
                    && OccultismMachineExecutor.isMachine(c.level(), c.position())) {
                return OccultismMachineExecutor.reclaimAll(c.player(), c.grid(), c.level(), c.position());
            }
            return null;
        }),
        new Adapter<>("actually-additions-1", c -> {
            if(c.force()&&ModList.get().isLoaded("actuallyadditions")&&c.level().getBlockState(c.position()).is(net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(ResourceLocation.parse("actuallyadditions:empowerer"))))
                return ActuallyAdditionsExecutor.reclaim(c.player(),c.grid(),c.level(),c.position());
            return null;
        }),
        new Adapter<>("ae-inscriber-1", c -> {
            if (c.level().getBlockEntity(c.position()) instanceof InscriberBlockEntity) {
                return AeInscriberExecutor.reclaimAll(c.player(), c.grid(), c.level(), c.position());
            }
            return null;
        }),
        new Adapter<>("touhou-altar-1", c -> {
            if(TouhouAltarAccess.supports(c.level(),c.position()))return TouhouAltarAccess.reclaim(c.player(),c.grid(),c.level(),c.position());
            return null;
        }),
        new Adapter<>("forbidden-arcanus-1", c -> {
            if(c.force()&&ForbiddenArcanusMachineAccess.supports(c.level(),c.position()))return ForbiddenArcanusMachineAccess.reclaim(c.player(),c.grid(),c.level(),c.position());
            return null;
        }),
        new Adapter<>("native-materials-1", c -> {
            if (MachineMaterialAccess.titanium(c.level(), c.position()))
                return MachineMaterialAccess.reclaim(c.player(), c.grid(), c.level(), c.position());
            return null;
        })
    ));
    private MachineRecoveryCompatibility() {}
}
