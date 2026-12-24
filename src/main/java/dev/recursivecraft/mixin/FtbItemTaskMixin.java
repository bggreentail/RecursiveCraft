package dev.recursivecraft.mixin;

import dev.ftb.mods.ftbquests.quest.TeamData;
import dev.ftb.mods.ftbquests.quest.task.ItemTask;
import dev.recursivecraft.integration.ftb.FtbAeQuestIntegration;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds linked-AE extraction immediately before FTB's ordinary inventory submission. */
@Mixin(value = ItemTask.class, remap = false)
public abstract class FtbItemTaskMixin {
    @Inject(
            method = "submitTask(Ldev/ftb/mods/ftbquests/quest/TeamData;"
                    + "Lnet/minecraft/server/level/ServerPlayer;"
                    + "Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("HEAD"), require = 0)
    private void recursivecraft$submitFromAe(
            TeamData team, ServerPlayer player, ItemStack crafted, CallbackInfo callback) {
        FtbAeQuestIntegration.submitFromAe(team, player, (ItemTask) (Object) this);
    }
}
