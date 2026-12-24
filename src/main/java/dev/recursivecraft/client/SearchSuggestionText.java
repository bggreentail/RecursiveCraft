package dev.recursivecraft.client;

import dev.recursivecraft.search.EnhancedSearchIndex.Condition;
import dev.recursivecraft.search.EnhancedSearchIndex.Suggestion;
import java.util.*;
import net.minecraft.network.chat.Component;

/** Presentation only. Names used by the parser, stable bindings and membership stay unchanged. */
public final class SearchSuggestionText {
    private static final java.util.regex.Pattern HAN_SPACES=java.util.regex.Pattern.compile("(?<=\\p{IsHan}) +(?=\\p{IsHan})");
    private SearchSuggestionText(){}
    public static String name(Condition condition){
        if(condition.id().equals("type:food"))return "食物类（可食用）";
        if(condition.category().equals("类型")&&!condition.name().endsWith("类"))return condition.name()+"类";
        return HAN_SPACES.matcher(condition.name().replace("[","").replace("]","")).replaceAll("");
    }
    private static boolean tag(Condition condition){return condition.id().startsWith("tag:");}
    private static String naming(Condition condition){
        if(condition.description().equals("暂无中文说明"))return "未翻译";
        if(condition.description().contains("方括号"))return "部分译名";
        if(condition.source().contains("统一词根组合")||condition.source().contains("限定路径命名"))return "组合译名";
        return "中文词典";
    }
    public static String detail(Condition condition){
        if(tag(condition))return condition.category()+" · "+naming(condition);
        return condition.category()+(condition.description().isBlank()?"":" · "+condition.description());
    }
    private static String tagId(String key){int split=key.indexOf('|');return split<0?key:key.substring(split+1);}
    public static String source(Condition condition){
        if(!condition.tags().isEmpty())return tagId(new TreeSet<>(condition.tags()).first());
        if(condition.id().startsWith("mod:"))return condition.id().substring(4);
        if(condition.blocks()||!condition.predicate().isEmpty())return "物品属性";
        if(condition.category().equals("词根"))return condition.source();
        if(!condition.roots().isEmpty())return "材料词根";
        if(condition.id().startsWith("selector:"))return "模组筛选";
        if(condition.id().startsWith("operator:"))return "NOT > AND > OR";
        if(condition.id().startsWith("relax:"))return "删除此条件";
        return "用途映射";
    }
    public static List<Component> tooltip(Suggestion suggestion){
        var condition=suggestion.condition();var lines=new ArrayList<Component>();
        lines.add(Component.literal(name(condition)));
        lines.add(Component.literal(condition.category()+(suggestion.count()<0?"":" · "+suggestion.count()+" 种物品")));
        if(suggestion.pending())lines.add(Component.literal("等待计数"));
        if(tag(condition)){
            String status=naming(condition);
            lines.add(Component.literal(status.equals("部分译名")?"部分译名，英文词保留原文":status));
        }else if(!condition.description().isBlank())lines.add(Component.literal(condition.description()));
        String match=suggestion.matchSource();
        if(!match.isBlank()){
            String shortMatch=match.startsWith("成员名称匹配")?"成员名称匹配（仅用于发现标签）":match.contains("精确")?"名称或别名匹配":match.contains("拼音")?"拼音匹配":match.contains("标签路径")?"标签 ID 匹配":match.contains("类别")?"类别匹配":"名称或别名部分匹配";
            lines.add(Component.literal("匹配："+shortMatch));
        }
        var tags=new TreeSet<>(condition.tags());
        for(String key:tags.stream().limit(3).toList()){
            int split=key.indexOf('|');
            if(split>=0)lines.add(Component.literal("注册表："+key.substring(0,split)));
            lines.add(Component.literal("标签："+tagId(key)));
        }
        if(tags.size()>3)lines.add(Component.literal("另有 "+(tags.size()-3)+" 个标签"));
        if(tags.isEmpty())lines.add(Component.literal("来源："+source(condition)));
        return List.copyOf(lines);
    }
}
