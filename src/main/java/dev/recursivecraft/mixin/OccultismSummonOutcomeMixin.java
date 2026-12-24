package dev.recursivecraft.mixin;

import com.klikli_dev.occultism.common.ritual.SummonRitual;
import dev.recursivecraft.runtime.OccultismRitualOutcomes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = SummonRitual.class, remap = false)
abstract class OccultismSummonOutcomeMixin {
    @Inject(method = "spawnEntity", at = @At("RETURN"), require = 1)
    private void recursivecraft$spawned(Entity entity, Level level, CallbackInfo ci) {
        OccultismRitualOutcomes.spawned(entity, level);
    }
    @Redirect(method = "finishBookOfCallingSetup", at = @At(value = "INVOKE", target =
            "Lnet/neoforged/neoforge/items/ItemHandlerHelper;giveItemToPlayer(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)V"), require = 1)
    private void recursivecraft$boundBook(Player player, ItemStack book) {
        if (!OccultismRitualOutcomes.capture(book)) ItemHandlerHelper.giveItemToPlayer(player, book);
    }
}
