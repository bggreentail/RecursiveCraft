package dev.recursivecraft.recipe;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;

/** One bounded transaction; staging never mutates the current saved override map. */
public final class RecipeEditorBatch {
    public static final int MAX_CHANGES = 512, MAX_CHARS = 1_000_000, MAX_BYTES = 900_000;
    private static final Gson GSON = new Gson();
    private RecipeEditorBatch() { }
    public record Change(String id, String operation, JsonObject json) {
        public Change { json = json == null ? null : json.deepCopy(); }
        @Override public JsonObject json() { return json == null ? null : json.deepCopy(); }
    }
    public static String encode(List<Change> changes) {
        var array = new JsonArray();
        for (var change : changes) {
            var entry = new JsonObject(); entry.addProperty("id", change.id()); entry.addProperty("operation", change.operation());
            if (change.json() != null) entry.add("json", change.json()); array.add(entry);
        }
        String encoded = GSON.toJson(array); checkSize(encoded); return encoded;
    }
    private static void checkSize(String encoded) {
        if (encoded.length() > MAX_CHARS || encoded.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES)
            throw new IllegalArgumentException("整批配方超过同步大小限制，请减少 JSON 体积");
    }
    public static List<Change> decode(String encoded) {
        checkSize(encoded); var array = JsonParser.parseString(encoded).getAsJsonArray(); var result = new ArrayList<Change>();
        if (array.isEmpty() || array.size() > MAX_CHANGES) throw new IllegalArgumentException("一次保存需要 1–512 个配方");
        for (var value : array) {
            var entry = value.getAsJsonObject();
            result.add(new Change(entry.get("id").getAsString(), entry.get("operation").getAsString(), entry.has("json") ? entry.getAsJsonObject("json") : null));
        }
        return List.copyOf(result);
    }
    public static Map<String, JsonObject> stage(Map<String, JsonObject> current, List<Change> changes,
                                               Predicate<String> exists, Predicate<String> active) {
        if (changes.isEmpty() || changes.size() > MAX_CHANGES) throw new IllegalArgumentException("一次保存需要 1–512 个配方");
        var next = new LinkedHashMap<String, JsonObject>(); current.forEach((id, value) -> next.put(id, value.deepCopy()));
        var ids = new HashSet<String>();
        for (var change : changes) {
            String id = change.id();
            if (!WorldRecipeService.owns(id) || !exists.test(id)) throw new IllegalArgumentException(id + "：只能编辑当前已加载的 应用能源：共生网络 配方");
            if (!ids.add(id)) throw new IllegalArgumentException(id + "：整批中重复的配方 ID");
            if (active.test(id)) throw new IllegalArgumentException(id + "：仍有订单或机器回收任务，整批未保存");
            switch (change.operation()) {
                case "save" -> {
                    var json = change.json();
                    if (json == null || GSON.toJson(json).length() > WorldRecipeService.MAX_JSON) throw new IllegalArgumentException(id + "：配方为空或超过大小限制");
                    next.put(id, json);
                }
                case "disable" -> { var off = new JsonObject(); off.addProperty("disabled", true); next.put(id, off); }
                case "restore" -> next.remove(id);
                default -> throw new IllegalArgumentException(id + "：未知编辑操作");
            }
        }
        if (next.size() > MAX_CHANGES) throw new IllegalArgumentException("世界自定义配方最多 512 条");
        return next;
    }
}
