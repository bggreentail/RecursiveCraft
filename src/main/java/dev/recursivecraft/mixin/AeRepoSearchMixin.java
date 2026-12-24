package dev.recursivecraft.mixin;

import appeng.api.stacks.AEItemKey;
import appeng.client.gui.me.search.RepoSearch;
import appeng.menu.me.common.GridInventoryEntry;
import dev.recursivecraft.client.UneatenFoodSearchState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Adds a player-stat-aware virtual search token to every AE item terminal. */
@Mixin(value = RepoSearch.class, remap = false)
public abstract class AeRepoSearchMixin {
    private static final String UNEATEN = "#uneaten_food";
    @Shadow private String searchString;

    @Inject(method = "matches", at = @At("HEAD"), cancellable = true, remap = false)
    private void recursivecraft$matchUneaten(
            GridInventoryEntry entry, CallbackInfoReturnable<Boolean> callback) {
        if (!UNEATEN.equalsIgnoreCase(searchString == null ? "" : searchString.trim())) return;
        if (!(entry.getWhat() instanceof AEItemKey key)) {
            callback.setReturnValue(false);
            return;
        }
        callback.setReturnValue(UneatenFoodSearchState.matches(key.getReadOnlyStack()));
    }
}
