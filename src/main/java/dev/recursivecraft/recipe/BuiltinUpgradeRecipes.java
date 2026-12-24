package dev.recursivecraft.recipe;

import com.google.gson.*;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Packaged defaults promoted from approved world recipes; world overrides remain separate. */
public final class BuiltinUpgradeRecipes {
    private static final Map<String, JsonObject> DEFAULTS = load();
    private BuiltinUpgradeRecipes() { }
    private static Map<String, JsonObject> load() {
        String path = "/assets/recursivecraft/recipe_defaults/upgrades.json";
        try (var stream = BuiltinUpgradeRecipes.class.getResourceAsStream(path)) {
            if (stream == null) throw new IllegalStateException("Missing packaged upgrade defaults: " + path);
            var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            var values = new LinkedHashMap<String, JsonObject>();
            for (var entry : root.entrySet()) {
                String id = entry.getKey();
                if (!id.startsWith("recursivecraft:virtual_upgrade/") && !id.startsWith("recursivecraft:virtual_mimetic_upgrade/"))
                    throw new IllegalArgumentException("Invalid packaged upgrade ID: " + id);
                values.put(id, entry.getValue().getAsJsonObject().deepCopy());
            }
            return Map.copyOf(values);
        } catch (Exception error) { throw new IllegalStateException("Cannot load packaged upgrade defaults", error); }
    }
    /** Always returns a copy; callers cannot edit the shipped default catalog. */
    public static JsonObject json(String id) {
        var value = DEFAULTS.get(id); return value == null ? null : value.deepCopy();
    }
    public static EditableUpgradeRecipe get(String id) {
        var value = json(id); return value == null ? null : EditableUpgradeRecipe.parse(value, false);
    }
}
