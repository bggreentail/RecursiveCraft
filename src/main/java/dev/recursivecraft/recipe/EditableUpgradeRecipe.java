package dev.recursivecraft.recipe;

import com.google.gson.*;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;

/** Immutable, bounded ingredient definition shared by editing, JEI and execution. */
public record EditableUpgradeRecipe(List<Material> materials) {
    public static final int MAX_MATERIALS = 9;
    public EditableUpgradeRecipe { materials = List.copyOf(materials); }
    public record Material(JsonElement ingredient, int count, int slot) {
        public Material { ingredient = ingredient.deepCopy(); }
        public List<Item> items() {
            var result = new LinkedHashSet<Item>();
            collect(ingredient, result);
            return List.copyOf(result);
        }
        private static void collect(JsonElement value, Set<Item> items) {
            if (value.isJsonArray()) { value.getAsJsonArray().forEach(v -> collect(v, items)); return; }
            var object = value.getAsJsonObject();
            if (object.has("item")) items.add(BuiltInRegistries.ITEM.get(ResourceLocation.parse(object.get("item").getAsString())));
            else BuiltInRegistries.ITEM.getTag(ItemTags.create(ResourceLocation.parse(object.get("tag").getAsString())))
                    .ifPresent(tag -> tag.forEach(holder -> items.add(holder.value())));
        }
    }
    public static EditableUpgradeRecipe parse(JsonObject json) { return parse(json, true); }
    public static EditableUpgradeRecipe parse(JsonObject json, boolean resolveTags) {
        var materials = new ArrayList<Material>();
        var array = json.getAsJsonArray("materials");
        if (array == null || array.isEmpty() || array.size() > MAX_MATERIALS) throw new IllegalArgumentException("升级需要 1–9 个材料位");
        var occupied = new HashSet<Integer>();
        for (var value : array) {
            var object = value.getAsJsonObject();
            int count = object.get("count").getAsInt();
            if (count < 1 || count > 64 || object.get("count").getAsDouble() != count)
                throw new IllegalArgumentException("每个材料位的数量必须是 1–64 的整数");
            int slot = object.has("slot") ? object.get("slot").getAsInt() : materials.size();
            if (slot < 0 || slot >= MAX_MATERIALS || (object.has("slot") && object.get("slot").getAsDouble() != slot) || !occupied.add(slot))
                throw new IllegalArgumentException("材料格位必须是互不重复的 0–8 整数");
            validateIngredient(object.get("ingredient"), 0);
            var material = new Material(object.get("ingredient"), count, slot);
            if (resolveTags && material.items().isEmpty()) throw new IllegalArgumentException("材料标签为空或不存在");
            materials.add(material);
        }
        return new EditableUpgradeRecipe(materials);
    }
    public static void validateIngredient(JsonElement ingredient, int depth) {
        if (ingredient == null || depth > 1) throw new IllegalArgumentException("材料格式无效");
        if (ingredient.isJsonArray()) {
            var array = ingredient.getAsJsonArray();
            if (array.isEmpty() || array.size() > 32) throw new IllegalArgumentException("备选材料需要 1–32 项");
            array.forEach(value -> validateIngredient(value, depth + 1));
            return;
        }
        if (!ingredient.isJsonObject()) throw new IllegalArgumentException("材料必须为物品、标签或备选数组");
        var object = ingredient.getAsJsonObject();
        if (object.has("item") == object.has("tag")) throw new IllegalArgumentException("材料必须指定一个 item 或 tag");
        var id = ResourceLocation.parse(object.get(object.has("item") ? "item" : "tag").getAsString());
        if (object.has("item") && (!BuiltInRegistries.ITEM.containsKey(id) || id.equals(ResourceLocation.parse("minecraft:air"))
                || id.getPath().startsWith("virtual_upgrade/") || id.getPath().startsWith("virtual_upgrade_")
                || id.getPath().startsWith("virtual_mimetic_upgrade"))) throw new IllegalArgumentException("不能使用空物品或虚拟升级标记作为材料");
    }
    public static JsonObject fromSlots(List<List<Item>> slots) {
        var object = new JsonObject(); var array = new JsonArray();
        for (var slot : slots) {
            var alternatives = new JsonArray();
            for (var item : slot) { var choice = new JsonObject(); choice.addProperty("item", BuiltInRegistries.ITEM.getKey(item).toString()); alternatives.add(choice); }
            var material = new JsonObject(); material.add("ingredient", alternatives.size() == 1 ? alternatives.get(0) : alternatives);
            material.addProperty("count", 1); array.add(material);
        }
        object.add("materials", array); return object;
    }
}
