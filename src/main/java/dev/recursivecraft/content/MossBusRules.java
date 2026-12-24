package dev.recursivecraft.content;

import com.google.gson.*;
import dev.recursivecraft.search.MossBusRuleMerge;
import dev.recursivecraft.search.MossBusRuleMerge.Rule;
import java.util.*;

/** Each book retains its own expression and accepted meanings; the execution predicate ORs the books. */
public final class MossBusRules {
    private MossBusRules() { }
    public static Rule combined(List<Rule> rules) {
        if (rules.size() > 63) throw new IllegalArgumentException("规则数量过多");
        var result = new Rule("", Map.of());
        for (var rule : rules) result = MossBusRuleMerge.merge(result.text(), result.bindings(), rule.text(), rule.bindings());
        return result;
    }
    public static JsonObject json(Rule rule) {
        var result = new JsonObject(); result.addProperty("text", rule.text());
        result.add("bindings", new Gson().toJsonTree(rule.bindings())); return result;
    }
    public static String encode(List<Rule> rules) {
        var result = new JsonArray(); rules.forEach(rule -> result.add(json(rule))); return result.toString();
    }
    public static Rule decodeRule(JsonObject value) {
        var bindings = new HashMap<String,String>();
        for (var entry : value.getAsJsonObject("bindings").entrySet()) bindings.put(entry.getKey(), entry.getValue().getAsString());
        return new Rule(value.get("text").getAsString(), bindings);
    }
    public static List<Rule> decode(String json) {
        if (json == null || json.isBlank()) return List.of();
        var array = JsonParser.parseString(json).getAsJsonArray();
        if (array.size() > 63) throw new IllegalArgumentException("规则数量过多");
        var result = new ArrayList<Rule>();
        for (var value : array) { var rule = decodeRule(value.getAsJsonObject());
            if (!rule.text().isBlank() && !rule.text().equals("!") && !rule.text().equals("！")) result.add(rule); }
        combined(result); return List.copyOf(result);
    }
    public static List<Rule> restore(String json, String legacyText, Map<String,String> legacyBindings) {
        if (json != null && !json.isBlank()) try { return decode(json); } catch (RuntimeException ignored) { }
        return legacyText.isBlank() ? List.of() : List.of(new Rule(legacyText, legacyBindings));
    }
}
