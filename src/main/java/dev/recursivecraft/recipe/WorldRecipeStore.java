package dev.recursivecraft.recipe;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Versioned transport format independent of Minecraft registries and GUI classes. */
public final class WorldRecipeStore {
    public static final int FORMAT = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public record Document(long revision, Map<String, JsonObject> overrides, Map<String, JsonObject> defaults) {
        public Document { overrides = copy(overrides); defaults = copy(defaults); }
        private static Map<String, JsonObject> copy(Map<String, JsonObject> source) {
            var result = new LinkedHashMap<String, JsonObject>(); source.forEach((id, json) -> result.put(id, json.deepCopy())); return Collections.unmodifiableMap(result);
        }
    }
    private WorldRecipeStore() { }
    public static Document read(Path path) throws java.io.IOException {
        if (Files.size(path) > 40_000_000) throw new IllegalArgumentException("配方存档超过大小限制");
        var root = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8)).getAsJsonObject();
        if (root.get("format").getAsInt() != FORMAT) throw new IllegalArgumentException("未知配方文件版本，原文件已保留");
        long revision = root.get("revision").getAsLong(); if (revision < 0) throw new IllegalArgumentException("修订号无效");
        var overrides = objects(root.getAsJsonObject("overrides"));
        var defaults = root.has("defaults") ? objects(root.getAsJsonObject("defaults")) : Map.<String, JsonObject>of();
        return new Document(revision, overrides, defaults);
    }
    private static Map<String, JsonObject> objects(JsonObject values) {
        if (values == null || values.size() > 512) throw new IllegalArgumentException("配方条目无效或超过 512 条");
        var result = new LinkedHashMap<String, JsonObject>();
        values.entrySet().forEach(entry -> {
            if (!entry.getKey().matches("recursivecraft:[a-z0-9_./-]+")) throw new IllegalArgumentException("配方不属于 应用能源：共生网络");
            if (entry.getValue().toString().length() > 65536) throw new IllegalArgumentException("单条配方超过大小限制");
            result.put(entry.getKey(), entry.getValue().getAsJsonObject());
        });
        return result;
    }
    public static JsonObject encode(Document document) {
        var root = new JsonObject(); root.addProperty("format", FORMAT); root.addProperty("revision", document.revision());
        root.addProperty("mode", "world_overrides");
        var values = new JsonObject(); document.overrides().forEach(values::add); root.add("overrides", values);
        var defaults = new JsonObject(); document.defaults().forEach(defaults::add); root.add("defaults", defaults);
        // Defaults are historical evidence for promoting overrides into future hardcoded recipes.
        return root;
    }
    public static void write(Path path, Document document) throws java.io.IOException {
        objects(encode(document).getAsJsonObject("overrides")); objects(encode(document).getAsJsonObject("defaults"));
        if (document.revision() < 0) throw new IllegalArgumentException("修订号无效");
        Path temp = path.resolveSibling(path.getFileName() + ".tmp"); Files.createDirectories(path.getParent());
        byte[] bytes = GSON.toJson(encode(document)).getBytes(StandardCharsets.UTF_8);
        try (var channel = java.nio.channels.FileChannel.open(temp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            var buffer = java.nio.ByteBuffer.wrap(bytes); while (buffer.hasRemaining()) channel.write(buffer); channel.force(true);
        }
        if (Files.exists(path)) Files.copy(path, path.resolveSibling(path.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
        try { Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING); }
    }
}
