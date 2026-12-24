package dev.recursivecraft.mixin;

import dev.recursivecraft.content.MimeticToolItem;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Punchy compares CUSTOM_DATA itself instead of calling NeoForge's re-equip hook. */
@Pseudo
@Mixin(targets="punchy.client.state.HandEquipStateMachine", remap=false)
public abstract class PunchyMimeticEquipMixin {
    @Shadow private ItemStack renderedMain;
    @Shadow private ItemStack renderedOff;

    @Inject(method="hasItemChanged(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemStack;)Z",
            at=@At("HEAD"), cancellable=true, require=1)
    private void recursivecraft$stableHost(ItemStack before, ItemStack after, CallbackInfoReturnable<Boolean> result) {
        if (recursivecraft$sameHost(before, after)) result.setReturnValue(false);
    }

    @Inject(method="applyEquipOverrides(Lnet/minecraft/client/player/LocalPlayer;)V", at=@At("HEAD"), require=1)
    private void recursivecraft$refreshContents(LocalPlayer player, CallbackInfo ci) {
        // Keep Punchy's display snapshots current without starting another equip cycle.
        // Real swaps, pending transitions and the separate hotbar-change check remain intact.
        ItemStack main = player.getMainHandItem(), off = player.getOffhandItem();
        if (recursivecraft$sameHost(renderedMain, main)) renderedMain = main.copy();
        if (recursivecraft$sameHost(renderedOff, off)) renderedOff = off.copy();
    }

    @org.spongepowered.asm.mixin.Unique
    private static boolean recursivecraft$sameHost(ItemStack before, ItemStack after) {
        return before != null && after != null && before.getItem() instanceof MimeticToolItem item
                && item.sameHost(before, after);
    }
}
