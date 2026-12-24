package dev.recursivecraft.runtime;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.fml.ModList;

/** Namespace-scoped optional machine compatibility; none of these mods are prerequisites. */
final class OptionalPacketCraftingSupport {
    private static final Set<String> CAPABILITY_MODS = Set.of(
            "draconicevolution", "industrialforegoing", "evilcraft", "useless_mod",
            "modern_industrialization", "extended_industrialization", "industrialization_overdrive",
            "pneumaticcraft",
            "immersiveengineering",
            "oritech",
            "forbidden_arcanus",
            "naturesaura",
            "ae2", "advanced_ae", "extendedae", "extendedae_plus", "appflux", "megacells",
            "ae2cs", "ae2ct", "ae2lt", "ae2ltpp", "enderio", "enderio_evolution");

    private OptionalPacketCraftingSupport() {
    }

    static boolean supports(ServerLevel level, BlockPos position) {
        if (DraconicEvolutionMachineExecutor.isMachine(level, position)) return true;
        return isCapabilityMachine(level, position);
    }

    static boolean isCapabilityMachine(ServerLevel level, BlockPos position) {
        if (level == null || !level.isLoaded(position)) return false;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(
                level.getBlockState(position).getBlock());
        return id != null && ((CAPABILITY_MODS.contains(id.getNamespace())
                && ModList.get().isLoaded(id.getNamespace()))
                || level.getBlockEntity(position) instanceof appeng.blockentity.AEBaseInvBlockEntity
                || AeGenericMachineAccess.supports(level, position))
                && CapabilityMachineAccess.supports(level, position);
    }
}
