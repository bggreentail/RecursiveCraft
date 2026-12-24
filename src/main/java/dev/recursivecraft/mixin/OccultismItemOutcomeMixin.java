package dev.recursivecraft.mixin;

import com.klikli_dev.occultism.common.blockentity.GoldenSacrificialBowlBlockEntity;
import com.klikli_dev.occultism.common.ritual.Ritual;
import dev.recursivecraft.runtime.OccultismRitualOutcomes;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Ritual.class, remap = false)
abstract class OccultismItemOutcomeMixin {
    @Inject(method = "dropResult", at = @At("HEAD"), cancellable = true, require = 1)
    private void recursivecraft$result(Level level, BlockPos pos, GoldenSacrificialBowlBlockEntity bowl,
            Player player, ItemStack result, boolean realDrop, CallbackInfo ci) {
        if (realDrop && OccultismRitualOutcomes.capture(result)) ci.cancel();
    }
}
