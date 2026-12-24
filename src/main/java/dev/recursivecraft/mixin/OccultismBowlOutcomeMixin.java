package dev.recursivecraft.mixin;

import com.klikli_dev.occultism.common.blockentity.GoldenSacrificialBowlBlockEntity;
import com.klikli_dev.occultism.common.ritual.Ritual;
import dev.recursivecraft.runtime.OccultismRitualOutcomes;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = GoldenSacrificialBowlBlockEntity.class, remap = false)
abstract class OccultismBowlOutcomeMixin {
    @Redirect(method = "stopRitual(ZZ)V", at = @At(value = "INVOKE", target =
            "Lcom/klikli_dev/occultism/common/ritual/Ritual;finish(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lcom/klikli_dev/occultism/common/blockentity/GoldenSacrificialBowlBlockEntity;Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/item/ItemStack;)V"), require = 1)
    private void recursivecraft$finish(Ritual ritual, Level level, BlockPos pos,
            GoldenSacrificialBowlBlockEntity bowl, ServerPlayer player, ItemStack activation) {
        OccultismRitualOutcomes.finish(ritual, level, pos, bowl, player, activation);
    }
}
