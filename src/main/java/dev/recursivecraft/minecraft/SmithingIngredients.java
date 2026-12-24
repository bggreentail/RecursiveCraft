package dev.recursivecraft.minecraft;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.SmithingRecipe;

/** Smithing uses three named inputs, not Recipe's empty default getIngredients(). */
public final class SmithingIngredients {
    private static final Map<SmithingRecipe, List<Ingredient>> CACHE = new WeakHashMap<>();
    private SmithingIngredients() { }

    public static synchronized List<Ingredient> read(SmithingRecipe recipe, HolderLookup.Provider registries) {
        return CACHE.computeIfAbsent(recipe, ignored -> {
            var listed = recipe.getIngredients();
            if (listed.size() == 3) return List.copyOf(listed);
            var ops = registries.createSerializationContext(JsonOps.INSTANCE);
            // Use the registered serializer so tags and custom ingredients survive intact.
            JsonElement encoded = Recipe.CODEC.encodeStart(ops, recipe).getOrThrow();
            return decode(encoded.getAsJsonObject(), value -> Ingredient.CODEC.parse(ops, value).getOrThrow());
        });
    }

    static <T> List<T> decode(com.google.gson.JsonObject object, java.util.function.Function<JsonElement, T> decoder) {
        return List.of("template", "base", "addition").stream().map(name -> {
            if (!object.has(name)) throw new IllegalArgumentException("Missing smithing input: " + name);
            return decoder.apply(object.get(name));
        }).toList();
    }
}
