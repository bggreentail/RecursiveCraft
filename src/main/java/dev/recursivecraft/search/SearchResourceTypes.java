package dev.recursivecraft.search;

/** Shared, stable search categories. Membership comes from the host's actual resource type. */
public final class SearchResourceTypes {
    private SearchResourceTypes(){}
    public static boolean isResourceKind(String kind){return switch(kind){case "item","fluid","chemical","other"->true;default->false;};}
    public static boolean supportedPredicate(String predicate){return isResourceKind(predicate)||switch(predicate){case "block","food","tool","stackable"->true;default->false;};}
    public static String tagCategory(String registry){return switch(registry){
        case "minecraft:item"->"物品标签";case "minecraft:block"->"方块标签";
        case "minecraft:fluid"->"流体标签";case "mekanism:chemical"->"化学品标签";default->"标签";};}
}
