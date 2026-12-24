package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.content.ModContent;
import java.util.List;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.resources.ResourceLocation;

/** Hidden legacy carrier; the virtual tool-management upgrade remains available. */
@JeiPlugin
public final class RetiredToolBagJeiPlugin implements IModPlugin {
    @Override public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", "retired_tool_bag");
    }

    @Override public void onRuntimeAvailable(IJeiRuntime runtime) {
        runtime.getIngredientManager().removeIngredientsAtRuntime(VanillaTypes.ITEM_STACK,
                List.of(ModContent.TOOL_BAG.get().getDefaultInstance()));
    }
}
