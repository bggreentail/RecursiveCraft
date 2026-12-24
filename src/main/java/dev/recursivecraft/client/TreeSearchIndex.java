package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads.TreeNodeView;
import java.util.*;
import java.util.function.Function;

/** Client-thread incremental search. Budget counts fields, including large recipe alternatives. */
final class TreeSearchIndex {
    record Field(char kind,String value) { }
    private List<TreeNodeView> nodes=List.of();
    private final Map<Field,PinyinSearch.Prepared> prepared=new HashMap<>();
    private final List<TreeNodeView> matches=new ArrayList<>();
    private List<Field> fields=List.of();
    private int nodeIndex,fieldIndex;
    private String query="";
    boolean running;
    void source(List<TreeNodeView> next) {
        // Keep entries only while their owning immutable search source remains identical.
        if(!sameSource(nodes,next))prepared.clear();
        nodes=next;
    }
    static boolean sameSource(List<TreeNodeView> a,List<TreeNodeView> b) {
        if(a==b)return true;
        if(a.size()!=b.size())return false;
        for(int i=0;i<a.size();i++) {
            var x=a.get(i);var y=b.get(i);
            if(x.id()!=y.id()||!x.item().equals(y.item())||!x.recipe().equals(y.recipe())
                    ||!x.family().equals(y.family())||!x.recipes().equals(y.recipes())||!x.alternatives().equals(y.alternatives()))return false;
        }
        return true;
    }
    void query(String value) {
        query=PinyinSearch.prepareQuery(value);nodeIndex=fieldIndex=0;fields=List.of();matches.clear();
        running=!query.isEmpty()&&!nodes.isEmpty();
    }
    void step(int budget,Function<Field,PinyinSearch.Prepared> resolver) {
        int remainingFields=budget*16;
        while(running && remainingFields-->0) {
            if(fields.isEmpty())fields=fields(nodes.get(nodeIndex));
            Field field=fields.get(fieldIndex);
            var terms=prepared.get(field);
            if(terms==null) {
                if(budget--<=0)break;
                terms=resolver.apply(field);prepared.put(field,terms);
            }
            fieldIndex++;
            boolean match=terms.matches(query);
            if(match)matches.add(nodes.get(nodeIndex));
            if(match||fieldIndex==fields.size()) {
                fields=List.of();fieldIndex=0;nodeIndex++;
                running=nodeIndex<nodes.size();
            }
        }
    }
    List<TreeNodeView> results(){return List.copyOf(matches);}
    private static List<Field> fields(TreeNodeView node) {
        var result=new ArrayList<Field>();result.add(new Field('r',node.item()));
        method(result,node.family(),node.recipe());
        for(var recipe:node.recipes()) {
            method(result,recipe.family(),recipe.recipe());
            for(String input:recipe.inputs())if(!input.isEmpty())result.add(new Field('r',input));
        }
        for(String alternative:node.alternatives())if(!alternative.isEmpty())result.add(new Field('r',alternative));
        return result;
    }
    private static void method(List<Field> fields,String family,String recipe) {
        if(!family.isBlank())fields.add(new Field('f',family));
        if(!recipe.isBlank())fields.add(new Field('i',recipe));
    }
}
