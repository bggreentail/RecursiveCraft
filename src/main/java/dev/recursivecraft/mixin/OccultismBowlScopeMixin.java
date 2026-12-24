package dev.recursivecraft.mixin;

import com.klikli_dev.occultism.common.blockentity.SacrificialBowlBlockEntity;
import com.klikli_dev.occultism.common.ritual.Ritual;
import com.klikli_dev.occultism.crafting.recipe.RitualRecipe;
import dev.recursivecraft.runtime.OccultismBowlScope;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = Ritual.class, remap = false)
abstract class OccultismBowlScopeMixin {
    @Shadow public RitualRecipe recipe;
    @Inject(method = "getSacrificialBowls", at = @At("HEAD"), cancellable = true, require = 1)
    private void recursivecraft$localBowls(Level level, BlockPos center,
            CallbackInfoReturnable<List<SacrificialBowlBlockEntity>> ci) {
        if (level instanceof ServerLevel server) ci.setReturnValue(OccultismBowlScope.bowls(server, center, recipe));
    }
}
