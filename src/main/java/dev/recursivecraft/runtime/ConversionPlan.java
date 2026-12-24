package dev.recursivecraft.runtime;

import dev.recursivecraft.planner.HomogeneousSupplyPlanner;
import dev.recursivecraft.planner.RecipeSpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** Versioned exact-batch program transported through the existing occurrence-choice channel.
 * Server replay resolves recipe id + content fingerprint, never an approximate recipe match.
 */
final class ConversionPlan {
    static final String TREE="conversion_program:v1";
    static final String PREFIX=RecipeTreePlanner.RECIPE_OCCURRENCE_PREFIX+"conversion/";
    static final String INPUT=RecipeTreePlanner.INGREDIENT_OCCURRENCE_PREFIX+"conversion/";
    private static final ResourceLocation MARKER=ResourceLocation.parse("recursivecraft:conversion_v1");
    private ConversionPlan() {}
    static boolean hasMarkers(Map<String,ResourceLocation> recipes,Map<String,CraftResource> inputs) {
        return recipes.keySet().stream().anyMatch(k->k.startsWith(PREFIX))
                ||inputs.keySet().stream().anyMatch(k->k.startsWith(INPUT));
    }
    static String digest(String value) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static void field(StringBuilder s,String v){s.append(v.length()).append(':').append(v);}
    static String fingerprint(RecipeSpec<CraftResource> r) {
        var s=new StringBuilder();field(s,r.id());field(s,r.output().wire());s.append('/').append(r.outputCount());
        for(var i:r.ingredients()) {
            s.append('/').append(i.amount()).append('/').append(i.alternatives().size());
            for(var a:i.alternatives()){field(s,a.wire());s.append('/').append(i.usesFor(a));}
        }
        for(var b:r.byproducts()){field(s,b.resource().wire());s.append('/').append(b.amount()).append('/').append(b.probabilityPpm());}
        return digest(s.toString());
    }
    static RecipeTreePlanner.Node tree(RecipeTreePlanner host,CraftResource target,long amount,
            List<HomogeneousSupplyPlanner.Batch<CraftResource>> batches,Map<CraftResource,Long> missing) {
        var children=new ArrayList<RecipeTreePlanner.Node>();int index=0;
        var shortages=new HashMap<>(missing);
        for(var b:batches) {
            var r=b.recipe();var c=HomogeneousSupplyPlanner.conversion(r);
            long consumed=Math.multiplyExact(b.operations(),c.inputCount());
            long shortage=Math.min(consumed,shortages.getOrDefault(b.input(),0L));
            if(shortage>0)shortages.compute(b.input(),(k,n)->n==shortage?null:n-shortage);
            var leaf=new RecipeTreePlanner.Node(b.input(),consumed,host.baseStock().getOrDefault(b.input(),0L),consumed-shortage,
                    shortage,0,0,"",RecipeTreePlanner.ingredientKey(c.alternatives()),c.alternatives(),host.recipeOptions(b.input()),List.of(),false,false,false);
            children.add(new RecipeTreePlanner.Node(r.output(),Math.multiplyExact(b.operations(),r.outputCount()),
                    host.baseStock().getOrDefault(r.output(),0L),0,0,b.operations(),r.outputCount(),r.id(),
                    "conversion_batch:v1/"+(index++)+"/"+fingerprint(r),List.of(),host.recipeOptions(r.output()),List.of(leaf),false,false,false));
        }
        shortages.forEach((resource,n)->children.add(new RecipeTreePlanner.Node(resource,n,host.baseStock().getOrDefault(resource,0L),0,n,
                0,0,"","",List.of(),host.recipeOptions(resource),List.of(),false,false,false)));
        // One goal may have several producer batches. The wrapper is a goal, not
        // a made-up recipe. Children are the actual ordered program, like startup prefixes.
        return new RecipeTreePlanner.Node(target,amount,host.baseStock().getOrDefault(target,0L),0,
                0,0,0,"",TREE,List.of(),host.recipeOptions(target),List.copyOf(children),false,false,false);
    }
    static void collect(RecipeTreePlanner.Node root,Map<String,ResourceLocation> recipes,Map<String,CraftResource> inputs) {
        recipes.put(PREFIX+"v1/target/"+root.required()+"/"+digest(root.item().wire()),MARKER);
        for(var node:root.children()) {
            if(!node.ingredientKey().startsWith("conversion_batch:v1/"))continue;
            String suffix=node.ingredientKey().substring("conversion_batch:v1/".length());
            int split=suffix.indexOf('/');String index=suffix.substring(0,split),hash=suffix.substring(split+1);
            recipes.put(PREFIX+"v1/"+index+"/"+node.operations()+"/"+hash,ResourceLocation.parse(node.recipeId()));
            inputs.put(INPUT+"v1/"+index,node.children().getFirst().item());
        }
    }
    static List<HomogeneousSupplyPlanner.Batch<CraftResource>> read(CraftResource target,long amount,
            Map<String,ResourceLocation> selected,Map<String,CraftResource> inputs,List<RecipeSpec<CraftResource>> catalog) {
        String header=PREFIX+"v1/target/"+amount+"/"+digest(target.wire());
        if(!MARKER.equals(selected.get(header)) || selected.size()<2 || selected.size()>129 || inputs.size()!=selected.size()-1)return null;
        record Encoded(int index,long operations,String hash,String recipe,CraftResource input){}
        var encoded=new ArrayList<Encoded>();var ids=new HashSet<String>();
        try {
            for(var e:selected.entrySet()) {
                if(e.getKey().equals(header))continue;
                if(!e.getKey().startsWith(PREFIX+"v1/"))return null;
                var parts=e.getKey().substring((PREFIX+"v1/").length()).split("/",-1);
                if(parts.length!=3 || !parts[2].matches("[0-9a-f]{64}"))return null;
                int index=Integer.parseInt(parts[0]);long count=Long.parseLong(parts[1]);
                if(index<0 || index>=128 || count<=0 || !parts[0].equals(Integer.toString(index)) || !parts[1].equals(Long.toString(count)))return null;
                var input=inputs.get(INPUT+"v1/"+index);if(input==null)return null;
                encoded.add(new Encoded(index,count,parts[2],e.getValue().toString(),input));ids.add(e.getValue().toString());
            }
        } catch(IllegalArgumentException malformed){return null;}
        encoded.sort(Comparator.comparingInt(Encoded::index));
        var specs=new HashMap<String,RecipeSpec<CraftResource>>();
        for(var r:catalog)if(ids.contains(r.id()))specs.put(r.id()+"/"+fingerprint(r),r);
        var result=new ArrayList<HomogeneousSupplyPlanner.Batch<CraftResource>>();
        for(int i=0;i<encoded.size();i++) {
            var e=encoded.get(i);if(e.index()!=i)return null;
            var recipe=specs.get(e.recipe()+"/"+e.hash());
            if(recipe==null)return null;
            var c=HomogeneousSupplyPlanner.conversion(recipe);
            if(c==null || !c.alternatives().contains(e.input()))return null;
            result.add(new HomogeneousSupplyPlanner.Batch<>(recipe,e.operations(),e.input()));
        }
        return List.copyOf(result);
    }
}
