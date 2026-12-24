package dev.recursivecraft.planner;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Order-independent JSON object encoding; arrays retain recipe/ingredient order. */
public final class RecipeContentHash {
    private RecipeContentHash() {}
    public static String canonical(JsonElement value) { return normalized(value).toString(); }
    private static JsonElement normalized(JsonElement value) {
        if(value.isJsonObject()) {
            JsonObject ordered=new JsonObject();
            value.getAsJsonObject().keySet().stream().sorted().forEach(key->ordered.add(key,normalized(value.getAsJsonObject().get(key))));
            return ordered;
        }
        if(value.isJsonArray()) {
            JsonArray ordered=new JsonArray();
            for(var element:value.getAsJsonArray())ordered.add(normalized(element));
            return ordered;
        }
        return value;
    }
    public static String hash(String value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
}
