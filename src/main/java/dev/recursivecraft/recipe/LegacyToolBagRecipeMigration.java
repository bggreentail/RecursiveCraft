package dev.recursivecraft.recipe;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** One-time retirement of the known legacy bag-based tools upgrade overrides. */
public final class LegacyToolBagRecipeMigration {
    public static final String ID = "recursivecraft:virtual_upgrade/tools";
    private LegacyToolBagRecipeMigration() { }

    public static boolean isLegacy(JsonObject json) {
        try {
            if (json == null || !Set.of("materials", "disabled").containsAll(json.keySet())
                    || !json.has("materials") || (json.has("disabled") && json.get("disabled").getAsBoolean())) return false;
            var items = new HashMap<String, Integer>();
            for (var element : json.getAsJsonArray("materials")) {
                var material = element.getAsJsonObject();
                if (!Set.of("ingredient", "count", "slot").containsAll(material.keySet())) return false;
                if (!material.has("count") || !material.get("count").getAsString().equals("1")) return false;
                var ingredient = material.getAsJsonObject("ingredient");
                if (!ingredient.keySet().equals(Set.of("item"))) return false;
                items.merge(ingredient.get("item").getAsString(), 1, Integer::sum);
            }
            return items.equals(Map.of("recursivecraft:tool_bag", 1))
                    || items.equals(Map.of("recursivecraft:tool_bag", 1, "recursivecraft:moss_cell_component_1k", 1))
                    || items.equals(Map.of("recursivecraft:tool_bag", 1, "minecraft:smithing_table", 1, "ae2:calculation_processor", 1));
        } catch (RuntimeException malformed) {
            return false; // Unknown custom data must not be interpreted as a retired default.
        }
    }

    public static WorldRecipeStore.Document migrate(Path path, WorldRecipeStore.Document saved) throws IOException {
        if (!isLegacy(saved.overrides().get(ID))) return saved;
        var overrides = new LinkedHashMap<>(saved.overrides());
        overrides.remove(ID); // Follow the new packaged default; retain historical defaults as evidence.
        var migrated = new WorldRecipeStore.Document(Math.addExact(saved.revision(), 1), overrides, saved.defaults());
        Path archive = path.resolveSibling(path.getFileName() + ".before-tools-materials-r" + saved.revision() + ".json");
        if (!Files.exists(archive)) Files.copy(path, archive);
        else if (!Arrays.equals(Files.readAllBytes(path), Files.readAllBytes(archive)))
            throw new IOException("工具袋配方迁移备份冲突，原配方文件已保留: " + archive);
        WorldRecipeStore.write(path, migrated);
        return migrated;
    }
}
