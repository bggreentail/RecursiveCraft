package dev.recursivecraft.mixin;

import appeng.client.gui.me.common.Repo;
import dev.recursivecraft.client.RecentCraftedItems;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Repo.class, remap = false)
public abstract class AeRecentCraftsMixin {
    @Inject(method = "updateView", at = @At("TAIL"))
    private void recursivecraft$recentFirst(CallbackInfo callback) {
        RecentCraftedItems.promote((Repo) (Object) this);
        if (net.minecraft.client.Minecraft.getInstance().screen instanceof
                dev.recursivecraft.client.NativeSmeltingTerminal terminal)
            terminal.recursivecraft$inventoryUpdated((Repo) (Object) this);
    }
}
