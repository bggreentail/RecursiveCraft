package dev.recursivecraft.integration.spawner;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import java.util.*;
import java.util.function.Function;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;

/** Traverse the real table, not scanner samples. Native contextual predicates/functions remain active. */
public final class SpawnerLootTraversal {
    private record Cached(RegistryAccess registries, Optional<LootTable> table) { }
    private static final Map<LootTable,Cached> CACHE=Collections.synchronizedMap(new WeakHashMap<>());
    private SpawnerLootTraversal() { }
    public static Optional<LootTable> resolve(ServerLevel level,LootTable original) {
        var found=CACHE.get(original);
        if(found!=null && found.registries()==level.registryAccess())return found.table();
        Optional<LootTable> result;
        try {
            var ops=RegistryOps.create(JsonOps.INSTANCE,level.registryAccess());
            Function<LootTable,JsonObject> encode=table->LootTable.DIRECT_CODEC.encodeStart(ops,table).getOrThrow().getAsJsonObject();
            var rewritten=transform(encode.apply(original), id->encode.apply(level.getServer().reloadableRegistries()
                    .getLootTable(ResourceKey.create(Registries.LOOT_TABLE,ResourceLocation.parse(id)))), id->{
                var condition=level.getServer().reloadableRegistries().lookup().lookupOrThrow(Registries.PREDICATE)
                        .getOrThrow(ResourceKey.create(Registries.PREDICATE,ResourceLocation.parse(id))).value();
                return LootItemCondition.DIRECT_CODEC.encodeStart(ops,condition).getOrThrow().getAsJsonObject();
            });
            LootTable table=LootTable.DIRECT_CODEC.parse(ops,rewritten).getOrThrow();
            if(original.getLootTableId()!=null)table.setLootTableId(original.getLootTableId());
            result=Optional.of(table);
        } catch(RuntimeException error) {
            dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Cannot traverse spawner loot table: {}",error.toString());
            result=Optional.empty();
        }
        CACHE.put(original,new Cached(level.registryAccess(),result));return result;
    }
    public static JsonObject transform(JsonObject original,Function<String,JsonObject> tables,
            Function<String,JsonObject> predicates) {
        return new Rewriter(tables,predicates).table(original,0);
    }
    private static final class Rewriter {
        private final Function<String,JsonObject> tables,predicates;
        private final Set<String> activeTables=new HashSet<>(),activePredicates=new HashSet<>();
        private int budget=1024;
        Rewriter(Function<String,JsonObject> tables,Function<String,JsonObject> predicates) { this.tables=tables;this.predicates=predicates; }
        private void visit(int depth) { if(depth>32 || --budget<0)throw new IllegalArgumentException("Loot traversal exceeds bounded tree"); }
        JsonObject table(JsonObject source,int depth) {
            visit(depth);JsonObject result=source.deepCopy();JsonArray pools=new JsonArray();
            for(JsonElement raw:array(source,"pools")) {
                JsonObject pool=raw.getAsJsonObject();JsonArray entries=array(pool,"entries");
                if(!hasPositive(pool.get("rolls")))continue;
                var leaves=new ArrayList<JsonObject>();
                for(JsonElement entry:entries)flatten(entry.getAsJsonObject(),array(pool,"conditions"),leaves,depth+1);
                for(JsonObject leaf:leaves) {
                    boolean rare=entries.size()>1 || leaf.has("_traversal_chance");leaf.remove("_traversal_chance");
                    JsonObject next=pool.deepCopy();next.remove("name");
                    next.remove("conditions");next.add("entries",one(leaf));
                    next.add("rolls",rare?new JsonPrimitive(1):positive(pool.get("rolls")));
                    if(rare)next.addProperty("bonus_rolls",0);
                    rewriteFunctions(next,depth+1);pools.add(next);
                }
            }
            result.add("pools",pools);rewriteFunctions(result,depth+1);return result;
        }
        private void flatten(JsonObject entry,JsonArray inherited,List<JsonObject> leaves,int depth) {
            visit(depth);String type=text(entry,"type");
            JsonArray conditions=inherited.deepCopy();array(entry,"conditions").forEach(v->conditions.add(v.deepCopy()));
            if(entry.has("children")) {
                if(!Set.of("minecraft:alternatives","minecraft:sequence","minecraft:group").contains(type))
                    throw new IllegalArgumentException("Unsupported composite entry: "+type);
                var guards=new JsonArray();
                for(JsonElement raw:array(entry,"children")) {
                    JsonObject child=raw.getAsJsonObject();JsonArray branch=conditions.deepCopy();
                    if(type.equals("minecraft:alternatives"))guards.forEach(v->branch.add(v.deepCopy()));
                    flatten(child,branch,leaves,depth+1);
                    JsonArray childConditions=array(child,"conditions");
                    if(type.equals("minecraft:alternatives") && !hasRandom(childConditions)) {
                        if(childConditions.isEmpty())guards.add(alwaysFalse());
                        else {
                            JsonObject all=new JsonObject();all.addProperty("condition","minecraft:all_of");all.add("terms",childConditions.deepCopy());
                            JsonObject not=new JsonObject();not.addProperty("condition","minecraft:inverted");not.add("term",all);guards.add(not);
                        }
                    }
                    if(type.equals("minecraft:sequence"))childConditions.forEach(v->conditions.add(v.deepCopy()));
                }
                return;
            }
            if(type.equals("minecraft:empty"))return;
            if(!Set.of("minecraft:item","minecraft:tag","minecraft:loot_table","minecraft:dynamic").contains(type))
                throw new IllegalArgumentException("Unsupported loot entry: "+type);
            JsonObject leaf=entry.deepCopy();leaf.add("conditions",rewriteConditions(conditions,depth+1));
            if(hasRandom(conditions))leaf.addProperty("_traversal_chance",true);
            leaf.addProperty("weight",1);leaf.addProperty("quality",0);
            if(type.equals("minecraft:tag"))leaf.addProperty("expand",false);
            if(type.equals("minecraft:loot_table")) {
                JsonElement value=leaf.get("value");
                if(value==null)throw new IllegalArgumentException("Nested loot entry has no value");
                if(value.isJsonObject())leaf.add("value",table(value.getAsJsonObject(),depth+1));
                else {
                    String id=value.getAsString();if(!activeTables.add(id))throw new IllegalArgumentException("Recursive loot table: "+id);
                    leaf.add("value",table(tables.apply(id),depth+1));activeTables.remove(id);
                }
            }
            rewriteFunctions(leaf,depth+1);leaves.add(leaf);
        }
        private JsonArray rewriteConditions(JsonArray source,int depth) {
            JsonArray result=new JsonArray();for(JsonElement raw:source) {
                JsonObject condition=condition(raw.getAsJsonObject(),depth+1);
                if(condition!=null)result.add(condition);
            }return result;
        }
        private JsonObject condition(JsonObject source,int depth) {
            visit(depth);String type=text(source,"condition");
            if(type.equals("minecraft:reference")) {
                String id=text(source,"name");if(!activePredicates.add(id))throw new IllegalArgumentException("Recursive predicate: "+id);
                JsonObject result=condition(predicates.apply(id),depth+1);activePredicates.remove(id);return result;
            }
            if(random(type)) {
                if(source.has("chance") && source.get("chance").isJsonPrimitive() && source.get("chance").getAsDouble()<=0)
                    return alwaysFalse();
                return null; // Guaranteed success; null represents true.
            }
            if(type.equals("minecraft:inverted"))return negative(source.getAsJsonObject("term"),depth+1);
            JsonObject result=source.deepCopy();
            if(source.has("terms")) {
                JsonArray rewritten=rewriteConditions(array(source,"terms"),depth+1);
                if(type.equals("minecraft:any_of") && rewritten.size()<array(source,"terms").size())return null;
                result.add("terms",rewritten);
            }
            return result;
        }
        // Possible failure of a probability predicate must be handled as well as success.
        // De Morgan expansion retains contextual constraints under nested inversions.
        private JsonObject negative(JsonObject source,int depth) {
            visit(depth);String type=text(source,"condition");
            if(type.equals("minecraft:reference")) {
                String id=text(source,"name");if(!activePredicates.add(id))throw new IllegalArgumentException("Recursive predicate: "+id);
                JsonObject result=negative(predicates.apply(id),depth+1);activePredicates.remove(id);return result;
            }
            if(random(type))return source.has("chance") && source.get("chance").isJsonPrimitive()
                    && source.get("chance").getAsDouble()>=1?alwaysFalse():null;
            if(type.equals("minecraft:inverted"))return condition(source.getAsJsonObject("term"),depth+1);
            if(type.equals("minecraft:all_of")||type.equals("minecraft:any_of")) {
                boolean any=type.equals("minecraft:all_of");JsonArray terms=new JsonArray();
                for(JsonElement raw:array(source,"terms")) {
                    JsonObject term=negative(raw.getAsJsonObject(),depth+1);
                    if(term==null) {if(any)return null;}else terms.add(term);
                }
                if(terms.isEmpty())return any?alwaysFalse():null;
                JsonObject result=new JsonObject();result.addProperty("condition",any?"minecraft:any_of":"minecraft:all_of");result.add("terms",terms);return result;
            }
            JsonObject result=new JsonObject();result.addProperty("condition","minecraft:inverted");result.add("term",source.deepCopy());return result;
        }
        private void rewriteFunctions(JsonObject object,int depth) {
            for(JsonElement raw:array(object,"functions")) {
                JsonObject function=raw.getAsJsonObject();
                if(function.has("conditions"))function.add("conditions",rewriteConditions(array(function,"conditions"),depth+1));
                if(text(function,"function").equals("minecraft:set_count") && hasPositive(function.get("count")))
                    function.add("count",positive(function.get("count")));
            }
        }
        private boolean hasRandom(JsonArray conditions) {
            for(JsonElement raw:conditions) {
                JsonObject c=raw.getAsJsonObject();String type=text(c,"condition");
                if(random(type)||type.equals("minecraft:reference")||c.has("terms")&&hasRandom(array(c,"terms"))
                        ||c.has("term")&&hasRandom(one(c.get("term"))))return true;
            }return false;
        }
    }
    private static boolean random(String type) { return Set.of("minecraft:random_chance","minecraft:random_chance_with_enchanted_bonus").contains(type); }
    private static JsonObject alwaysFalse() { JsonObject result=new JsonObject();result.addProperty("condition","minecraft:random_chance");result.addProperty("chance",0);return result; }
    private static JsonArray array(JsonObject source,String key) { return source.has(key)?source.getAsJsonArray(key):new JsonArray(); }
    private static JsonArray one(JsonElement value) { JsonArray result=new JsonArray();result.add(value);return result; }
    private static String text(JsonObject object,String key) { return object.has(key)?object.get(key).getAsString():""; }
    private static boolean hasPositive(JsonElement value) {
        if(value==null)return true;
        if(value.isJsonPrimitive())return value.getAsDouble()>0;
        JsonObject number=value.getAsJsonObject();
        if(text(number,"type").equals("minecraft:constant"))return hasPositive(number.get("value"));
        if(text(number,"type").equals("minecraft:binomial"))return number.get("n").getAsInt()>0 && number.get("p").getAsDouble()>0;
        return !number.has("max") || !number.get("max").isJsonPrimitive() || number.get("max").getAsDouble()>0;
    }
    private static JsonElement positive(JsonElement value) {
        if(value==null)return new JsonPrimitive(1);
        if(value.isJsonPrimitive())return value.deepCopy();
        JsonObject number=value.getAsJsonObject().deepCopy();
        if(text(number,"type").equals("minecraft:constant"))return number;
        if(text(number,"type").equals("minecraft:uniform") && number.get("min").isJsonPrimitive() && number.get("max").isJsonPrimitive()) {
            if(number.get("min").getAsDouble()<1)number.addProperty("min",1);
            if(number.get("max").getAsDouble()<1)number.addProperty("max",1);
        } else if(text(number,"type").equals("minecraft:binomial"))return new JsonPrimitive(1);
        return number;
    }
}
