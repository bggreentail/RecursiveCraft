package dev.recursivecraft.recipe;

import com.google.gson.JsonObject;
import java.util.*;

/** Local multi-recipe drafts, kept across selection changes and rejected/stale server replies. */
public final class RecipeEditorSession {
    private final Map<String, RecipeEditorDraft> drafts = new LinkedHashMap<>();
    private final Map<String, String> operations = new LinkedHashMap<>();
    private static String id(JsonObject entry) { return entry.get("id").getAsString(); }
    public RecipeEditorDraft select(JsonObject entry) {
        return drafts.computeIfAbsent(id(entry), ignored -> new RecipeEditorDraft(entry.getAsJsonObject("json"), WorldRecipeService.virtual(id(entry))));
    }
    public void edit(JsonObject entry, RecipeEditorDraft draft) {
        String id = id(entry); drafts.put(id, draft);
        if (!entry.get("disabled").getAsBoolean() && draft.json().equals(entry.getAsJsonObject("json"))) operations.remove(id);
        else operations.put(id, "save");
    }
    public RecipeEditorDraft restore(JsonObject entry) {
        String id = id(entry); var draft = new RecipeEditorDraft(entry.getAsJsonObject("original"), WorldRecipeService.virtual(id)); drafts.put(id, draft);
        if (entry.get("custom").getAsBoolean()) operations.put(id, "restore"); else operations.remove(id);
        return draft;
    }
    public void disable(JsonObject entry) { select(entry); operations.put(id(entry), "disable"); }
    public boolean disabled(JsonObject entry) {
        String operation = operations.get(id(entry));
        return operation == null ? entry.get("disabled").getAsBoolean() : operation.equals("disable");
    }
    public boolean changed(String id) { return operations.containsKey(id); }
    public int size() { return operations.size(); }
    public boolean dirty() { return !operations.isEmpty(); }
    public List<RecipeEditorBatch.Change> changes() {
        return operations.entrySet().stream().map(entry -> new RecipeEditorBatch.Change(entry.getKey(), entry.getValue(),
                entry.getValue().equals("save") ? drafts.get(entry.getKey()).json() : null)).toList();
    }
    public void refresh() { drafts.keySet().retainAll(operations.keySet()); }
    public void saved() { operations.clear(); drafts.clear(); }
}
