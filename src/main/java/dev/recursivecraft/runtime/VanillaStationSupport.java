package dev.recursivecraft.runtime;

import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.BlastFurnaceBlock;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.EnchantingTableBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.SmithingTableBlock;
import net.minecraft.world.level.block.SmokerBlock;
import net.minecraft.world.level.block.StonecutterBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/** Server-side classification for vanilla workstations without a normal automation capability. */
public final class VanillaStationSupport {
    private VanillaStationSupport() {
    }

    public static boolean isStation(BlockState state) {
        return isSpiritFire(state) || state.getBlock() instanceof BrewingStandBlock
                || state.getBlock() instanceof EnchantingTableBlock
                || state.getBlock() instanceof FurnaceBlock
                || state.getBlock() instanceof BlastFurnaceBlock
                || state.getBlock() instanceof SmokerBlock
                || state.getBlock() instanceof CampfireBlock;
    }

    public static boolean isDefaultRecipeStation(BlockState state) {
        return state.getBlock() instanceof SmithingTableBlock || state.getBlock() instanceof StonecutterBlock;
    }

    public static boolean isSpiritFire(BlockState state) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock())
                .equals(net.minecraft.resources.ResourceLocation.parse("occultism:spirit_fire"));
    }

    static boolean supports(ServerLevel level, BlockPos position) {
        if (level.getBlockEntity(position) instanceof dev.recursivecraft.content.ManualPatternProviderBlockEntity) return true;
        return !explicitFamilies(level.getBlockState(position)).isEmpty() || (ModList.get().isLoaded("mekanism")
                        && MekanismMachineAccess.supports(level, position))
                || (ModList.get().isLoaded("mysticalagriculture")
                        && MysticalAgricultureMachineExecutor.isAltar(level, position))
                || (ModList.get().isLoaded("ars_nouveau")
                        && ArsNouveauMachineExecutor.isMachine(level, position))
                || (ModList.get().isLoaded("justdirethings")
                        && JustDireGooCompat.isGoo(level, position))
                || (ModList.get().isLoaded("occultism")
                        && OccultismMachineExecutor.isMachine(level, position))
                || OptionalPacketCraftingSupport.supports(level, position)
                || isStation(level.getBlockState(position));
    }

    public static Set<String> explicitFamilies(BlockState state){
        if(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("forbidden_arcanus")&&net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().startsWith("hephaestus_forge_tier_"))return Set.of(dev.recursivecraft.minecraft.ForbiddenArcanusRecipes.FAMILY);
        return switch(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()){
            case "productivebees:breeding_chamber"->Set.of("productivebees:bee_breeding");
            case "touhou_little_maid:altar"->Set.of("touhou_little_maid:altar_recipe");
            case "evilcraft:blood_infuser"->Set.of("evilcraft:blood_infuser");
            case "evilcraft:environmental_accumulator"->Set.of("evilcraft:environmental_accumulator");
            case "farmersdelight:cooking_pot"->Set.of("farmersdelight:cooking");
            case "farmersdelight:cutting_board"->Set.of("farmersdelight:cutting");
            case "cookingforblockheads:toaster"->Set.of("cookingforblockheads:toaster");
            case "naturesaura:nature_altar"->Set.of("naturesaura:altar");
            case "naturesaura:offering_table"->Set.of("naturesaura:offering");
            case "naturesaura:wood_stand"->Set.of("naturesaura:tree_ritual");
            case "actuallyadditions:atomic_reconstructor"->Set.of("actuallyadditions:laser");
            case "actuallyadditions:empowerer"->Set.of("actuallyadditions:empower");
            case "enderio:enchanter"->Set.of("enderio:enchanting");
            case "mysticalagriculture:enchanter"->Set.of("mysticalagriculture:enchanter");
            case "mysticalagriculture:soul_extractor"->Set.of("mysticalagriculture:soul_extraction");
            default->Set.of();
        };
    }
    static Set<String> families(BlockState state) {
        if(!explicitFamilies(state).isEmpty())return explicitFamilies(state);
        if (JustDireGooCompat.isGoo(state)) return JustDireGooCompat.families();
        if (isSpiritFire(state)) return Set.of("occultism:spirit_fire");
        if (net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()
                .equals("occultism:golden_sacrificial_bowl")) return Set.of("occultism:ritual");
        if (state.getBlock() instanceof BrewingStandBlock) return Set.of("brewing");
        if (state.getBlock() instanceof EnchantingTableBlock) return Set.of("enchanting");
        if (state.getBlock() instanceof BlastFurnaceBlock) return Set.of("blasting");
        if (state.getBlock() instanceof SmokerBlock) return Set.of("smoking");
        if (state.getBlock() instanceof FurnaceBlock) return Set.of("smelting");
        if (state.getBlock() instanceof CampfireBlock) return Set.of("campfire_cooking");
        return Set.of();
    }
}
