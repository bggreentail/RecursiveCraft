package dev.recursivecraft.search;

import java.util.*;

/** OR imports whole expressions, preserving duplicate-word identities and accepted condition IDs. */
public final class MossBusRuleMerge {
    private MossBusRuleMerge() {}
    public record Rule(String text,Map<String,String> bindings) {
        public Rule {
            text = text == null ? "" : text;
            if (text.length() > 2048 || bindings.size() > 63) throw new IllegalArgumentException("过滤条件过长");
            bindings = Map.copyOf(bindings);
        }
    }
    private static String body(String text){return text.startsWith("!")||text.startsWith("！")?text.substring(1):text;}
    public static Rule merge(String oldText,Map<String,String> oldBindings,String added,Map<String,String> addedBindings){
        if(added==null||body(added).isBlank())return new Rule(oldText,oldBindings);
        if(oldText==null||body(oldText).isBlank())return new Rule(EnhancedSearchIndex.enhanced(added)?added:"!"+added,addedBindings);
        String text="!("+body(oldText)+") OR ("+body(added)+")";
        if(text.length()>2048)throw new IllegalArgumentException("过滤条件过长");
        var counts=new HashMap<String,Integer>();var bindings=new HashMap<>(oldBindings);
        var oldTerms=new EnhancedSearchIndex(List.of(),List.of()).parse("!"+body(oldText),oldText.length()+1,true,Map.of()).terms();
        for(String key:oldTerms.stream().map(t->t.token().bindingKey()).toList()){
            int split=key.lastIndexOf('\0');if(split>=0)try{counts.merge(key.substring(0,split),Integer.parseInt(key.substring(split+1)),Math::max);}catch(NumberFormatException ignored){}
        }
        addedBindings.forEach((key,id)->{int split=key.lastIndexOf('\0');
            if(split<0)bindings.put(key,id);else try{String word=key.substring(0,split);int occurrence=Integer.parseInt(key.substring(split+1));bindings.put(word+'\0'+(occurrence+counts.getOrDefault(word,0)),id);}catch(NumberFormatException ignored){}
        });
        return new Rule(text,bindings);
    }
}
