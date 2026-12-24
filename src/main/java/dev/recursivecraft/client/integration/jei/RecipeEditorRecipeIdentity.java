package dev.recursivecraft.client.integration.jei;

import io.netty.buffer.Unpooled;
import java.util.Base64;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.item.crafting.Recipe;

/** Client recipes retain network contents, but shaped patterns no longer retain datapack JSON. */
public final class RecipeEditorRecipeIdentity {
    private RecipeEditorRecipeIdentity() { }
    public static String fingerprint(Recipe<?> recipe, RegistryAccess registries) {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
        try {
            Recipe.STREAM_CODEC.encode(buffer, recipe);
            byte[] bytes = new byte[buffer.readableBytes()];
            buffer.readBytes(bytes);
            return Base64.getEncoder().encodeToString(bytes);
        } finally { buffer.release(); }
    }
}
