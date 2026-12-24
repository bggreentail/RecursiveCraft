package dev.recursivecraft.recipe;

import com.google.gson.*;
import java.util.*;

/** Lossless for untouched recipes. Visual changes touch only the chosen ingredient/result. */
public final class RecipeEditorDraft {
    private JsonObject json;
    private final boolean upgrade;
    private final List<JsonElement> cells = new ArrayList<>();
    private final List<Integer> counts = new ArrayList<>();
    public RecipeEditorDraft(JsonObject json, boolean upgrade) { this.json = json.deepCopy(); this.upgrade = upgrade; readCells(); }
    public JsonObject json() { return json.deepCopy(); }
    public boolean upgrade() { return upgrade; }
    public String type() { return upgrade ? "升级材料" : json.has("type") ? json.get("type").getAsString() : ""; }
    public boolean visual() { return upgrade || Set.of("minecraft:crafting_shaped", "minecraft:crafting_shapeless", "minecraft:smelting", "minecraft:blasting", "minecraft:smoking", "minecraft:campfire_cooking", "minecraft:stonecutting", "minecraft:smithing_transform").contains(type()); }
    private void readCells() {
        cells.clear(); counts.clear(); for (int i = 0; i < 9; i++) { cells.add(JsonNull.INSTANCE); counts.add(1); }
        if (upgrade) {
            var array = json.getAsJsonArray("materials"); var occupied = new HashSet<Integer>();
            if (array == null || array.size() > 9) throw new IllegalArgumentException("升级最多 9 个材料位");
            for (int i = 0; i < array.size(); i++) {
                var material = array.get(i).getAsJsonObject(); int slot = material.has("slot") ? material.get("slot").getAsInt() : i;
                if (slot < 0 || slot > 8 || (material.has("slot") && material.get("slot").getAsDouble() != slot) || !occupied.add(slot)) throw new IllegalArgumentException("材料格位必须是互不重复的 0–8 整数");
                cells.set(slot, material.get("ingredient").deepCopy()); counts.set(slot, material.get("count").getAsInt());
            }
        }
        else if (type().equals("minecraft:crafting_shaped")) {
            var pattern = json.getAsJsonArray("pattern"); var keys = json.getAsJsonObject("key");
            for (int row = 0; row < pattern.size(); row++) { String line = pattern.get(row).getAsString(); for (int col = 0; col < line.length(); col++) if (line.charAt(col) != ' ') cells.set(row * 3 + col, keys.get(String.valueOf(line.charAt(col))).deepCopy()); }
        } else if (type().equals("minecraft:crafting_shapeless")) {
            var array = json.getAsJsonArray("ingredients"); for (int i = 0; i < Math.min(9, array.size()); i++) cells.set(i, array.get(i).deepCopy());
        } else if (type().equals("minecraft:smithing_transform")) {
            int i = 0; for (String key : List.of("template", "base", "addition")) cells.set(i++, json.get(key).deepCopy());
        } else if (json.has("ingredient")) cells.set(0, json.get("ingredient").deepCopy());
    }
    public JsonElement ingredient(int index) { return cells.get(index).deepCopy(); }
    public int count(int index) {
        if (index == 9) { var result = json.get("result"); return result != null && result.isJsonObject() && result.getAsJsonObject().has("count") ? result.getAsJsonObject().get("count").getAsInt() : json.has("count") ? json.get("count").getAsInt() : 1; }
        if (upgrade) return counts.get(index);
        return 1;
    }
    public String resultId() {
        var result = json.get("result"); if (result == null) return "";
        return result.isJsonPrimitive() ? result.getAsString() : result.getAsJsonObject().get("id").getAsString();
    }
    public static String ingredientText(JsonElement value) {
        if (value.isJsonNull()) return "";
        if (value.isJsonArray()) return value.getAsJsonArray().asList().stream().map(RecipeEditorDraft::ingredientText).collect(java.util.stream.Collectors.joining(" | "));
        var object = value.getAsJsonObject(); return object.has("item") ? object.get("item").getAsString() : object.has("tag") ? "#" + object.get("tag").getAsString() : value.toString();
    }
    public static JsonElement ingredientFromText(String text) {
        if (text.isBlank()) return JsonNull.INSTANCE;
        if (text.stripLeading().startsWith("{" ) || text.stripLeading().startsWith("[")) return JsonParser.parseString(text);
        var alternatives = new JsonArray();
        for (String token : text.split("\\|")) { token = token.trim(); var object = new JsonObject(); object.addProperty(token.startsWith("#") ? "tag" : "item", token.startsWith("#") ? token.substring(1) : token); alternatives.add(object); }
        return alternatives.size() == 1 ? alternatives.get(0) : alternatives;
    }
    public void set(int index, String text, int count) {
        if (index < 0 || index > 9) throw new IllegalArgumentException("材料格位范围 0–8");
        if (!visual()) throw new IllegalArgumentException("此类型请使用 JSON 编辑");
        if (count < 1 || count > 64) throw new IllegalArgumentException("数量范围 1–64");
        if (index == 9) {
            if (upgrade) throw new IllegalArgumentException("升级目标不可改变");
            var old = json.get("result");
            if (old.isJsonPrimitive() && !type().equals("minecraft:stonecutting") && count != 1) throw new IllegalArgumentException("此配方产出固定为 1");
            if (old.isJsonPrimitive()) { json.addProperty("result", text.trim()); if (type().equals("minecraft:stonecutting")) json.addProperty("count", count); else if (count != 1) throw new IllegalArgumentException("此配方产出固定为 1"); }
            else { var result = old.getAsJsonObject().deepCopy(); result.addProperty("id", text.trim()); result.addProperty("count", count); json.add("result", result); }
            return;
        }
        int slots = upgrade ? EditableUpgradeRecipe.MAX_MATERIALS : type().contains("crafting_") ? 9 : type().equals("minecraft:smithing_transform") ? 3 : 1;
        if (index >= slots) throw new IllegalArgumentException("该配方不使用这个材料位");
        if (!upgrade && count != 1) throw new IllegalArgumentException("原版材料位每次消耗 1 件");
        JsonElement value = ingredientFromText(text); cells.set(index, value);
        if (upgrade) {
            counts.set(index, count); var materials = new JsonArray();
            for (int i = 0; i < 9; i++) if (!cells.get(i).isJsonNull()) {
                var material = new JsonObject(); material.add("ingredient", cells.get(i)); material.addProperty("count", counts.get(i)); material.addProperty("slot", i); materials.add(material);
            }
            json.add("materials", materials);
        } else if (type().equals("minecraft:crafting_shaped")) {
            var keys = new JsonObject(); var pattern = new JsonArray();
            int minRow = 3, maxRow = -1, minCol = 3, maxCol = -1;
            for (int i = 0; i < 9; i++) if (!cells.get(i).isJsonNull()) { minRow = Math.min(minRow, i / 3); maxRow = Math.max(maxRow, i / 3); minCol = Math.min(minCol, i % 3); maxCol = Math.max(maxCol, i % 3); }
            for (int row = minRow; row <= maxRow; row++) { String line = ""; for (int col = minCol; col <= maxCol; col++) { int i = row * 3 + col; char key = (char)('A' + i); line += cells.get(i).isJsonNull() ? ' ' : key; if (!cells.get(i).isJsonNull()) keys.add(String.valueOf(key), cells.get(i)); } pattern.add(line); }
            json.add("pattern", pattern); json.add("key", keys);
        } else if (type().equals("minecraft:crafting_shapeless")) { var array = new JsonArray(); cells.stream().filter(v -> !v.isJsonNull()).forEach(array::add); json.add("ingredients", array); }
        else if (type().equals("minecraft:smithing_transform")) json.add(List.of("template", "base", "addition").get(index), value);
        else json.add("ingredient", value);
    }
}
