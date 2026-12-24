package dev.recursivecraft.mixin;

import dev.recursivecraft.runtime.MekanismDissolutionBudget;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalTank;
import mekanism.api.recipes.ChemicalDissolutionRecipe;
import mekanism.api.recipes.cache.CachedRecipe;
import mekanism.api.recipes.inputs.ILongInputHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Pseudo
@Mixin(targets = "com.jerry.mekextras.common.integration.mekaf.tile.factory.TileEntityExtraDissolvingFactory", remap = false)
public abstract class MekExtrasDissolutionBudgetMixin {
    @Shadow public IChemicalTank chemicalTank;
    @Shadow public abstract long getSavedUsedSoFar(int lane);

    @ModifyArgs(method = "createNewCachedRecipe(Lmekanism/api/recipes/ChemicalDissolutionRecipe;I)Lmekanism/api/recipes/cache/CachedRecipe;",
            at = @At(value = "INVOKE", target = "Lcom/jerry/mekextras/api/recipes/cache/StackableItemStackConstantChemicalToObjectCachedRecipe;dissolution(Lmekanism/api/recipes/ChemicalDissolutionRecipe;Ljava/util/function/BooleanSupplier;Lmekanism/api/recipes/inputs/IInputHandler;Lmekanism/api/recipes/inputs/ILongInputHandler;Lcom/jerry/mekextras/api/recipes/cache/StackableItemStackConstantChemicalToObjectCachedRecipe$StackableChemicalUsageMultiplier;Ljava/util/function/LongConsumer;Lmekanism/api/recipes/outputs/IOutputHandler;)Lcom/jerry/mekextras/api/recipes/cache/StackableItemStackConstantChemicalToObjectCachedRecipe;"), require = 1)
    private void receiptBudget(Args args, ChemicalDissolutionRecipe recipe, int lane) {
        var budget = new MekanismDissolutionBudget.Lane(this, recipe, MekanismDissolutionBudget.itemInput(this, lane),
                () -> MekanismDissolutionBudget.ticksRequired(this), () -> getSavedUsedSoFar(lane));
        args.set(3, budget.input(args.<ILongInputHandler<ChemicalStack>>get(3)));
        args.set(4, budget.usage(args.get(4)));
    }

    @Inject(method = "createNewCachedRecipe(Lmekanism/api/recipes/ChemicalDissolutionRecipe;I)Lmekanism/api/recipes/cache/CachedRecipe;",
            at = @At("RETURN"), require = 1)
    private void restorePaidUsage(ChemicalDissolutionRecipe recipe, int lane, CallbackInfoReturnable<CachedRecipe<ChemicalDissolutionRecipe>> cir) {
        if (recipe.perTickUsage() && dev.recursivecraft.runtime.MekanismFactoryInputGroups.ownedWait(
                (net.minecraft.world.level.block.entity.BlockEntity) (Object) this) != null)
            MekanismDissolutionBudget.restoreUsage(cir.getReturnValue(), getSavedUsedSoFar(lane));
    }

    @Inject(method = "getRecipe(I)Lmekanism/api/recipes/ChemicalDissolutionRecipe;", at = @At("HEAD"), cancellable = true, require = 1)
    private void resumePaidInput(int lane, CallbackInfoReturnable<ChemicalDissolutionRecipe> cir) {
        if (!chemicalTank.isEmpty()) return;
        var paid = MekanismDissolutionBudget.paidRecipe(this, lane, MekanismDissolutionBudget.itemInput(this, lane),
                () -> MekanismDissolutionBudget.ticksRequired(this), () -> getSavedUsedSoFar(lane));
        if (paid != null) cir.setReturnValue(paid);
    }
}
