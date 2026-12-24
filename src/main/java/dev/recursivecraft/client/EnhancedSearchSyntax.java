package dev.recursivecraft.client;

import java.util.*;
import java.util.function.BiFunction;
import java.util.regex.Pattern;
import dev.recursivecraft.search.EnhancedSearchIndex;
import dev.recursivecraft.mixin.EnhancedSearchEditBoxAccessor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.*;
import net.minecraft.util.FormattedCharSequence;

/** Native EditBox still owns input, scrolling, cursor, selection and IME. Only glyph styles change. */
public final class EnhancedSearchSyntax {
    private EnhancedSearchSyntax(){}
    public record Installation(BiFunction<String,Integer,FormattedCharSequence> original,BiFunction<String,Integer,FormattedCharSequence> decorated){
        public void restore(EditBox box){if(box instanceof EnhancedSearchEditBoxAccessor access&&access.recursivecraft$searchFormatter()==decorated)box.setFormatter(original);}
    }
    public static Installation install(EditBox box){
        if(!(box instanceof EnhancedSearchEditBoxAccessor access))return null;
        var original=access.recursivecraft$searchFormatter();String[] cached={null};
        @SuppressWarnings("unchecked") List<EnhancedSearchIndex.OperatorSpan>[] spans=new List[]{List.of()};
        BiFunction<String,Integer,FormattedCharSequence> decorated=(segment,offset)->{
            var base=original.apply(segment,offset);String full=box.getValue();if(!EnhancedSearchIndex.enhanced(full))return base;
            if(!full.equals(cached[0])){cached[0]=full;spans[0]=EnhancedSearchIndex.operators(full);}
            var operators=spans[0];var conditions=EnhancedSearchOverlay.conditionColors(box);return sink->base.accept((index,style,codepoint)->{
                int position=offset+index;
                for(var span:conditions)if(position>=span.start()&&position<span.end()){style=style.withColor(conditionColor(span.category()));break;}
                if(position<full.length()&&(full.charAt(position)=='('||full.charAt(position)==')'))style=style.withColor(0xB8C0D4);
                for(var span:operators)if(position>=span.start()&&position<span.end()){style=style.withColor(color(span.operator()));break;}
                return sink.accept(index,style,codepoint);});
        };
        box.setFormatter(decorated);return new Installation(original,decorated);
    }
    public static int color(String operator){return switch(operator.toUpperCase(Locale.ROOT)){case "AND"->0x55D6BE;case "OR"->0xE6BD61;case "NOT"->0xF08090;default->0xFFFFFF;};}
    public static int conditionColor(String category){return switch(category){
        case "词根"->0x92BFFF;case "材料"->0xE7BF7D;case "用途"->0xD4ABF2;case "模组"->0x91C98A;
        case "类型","属性"->0x9CCFE1;default->0xBDB3EA;};}
    private static final Pattern WORD=Pattern.compile("(?i)(?<![\\p{L}\\p{N}_:/|#])(AND|OR|NOT)(?![\\p{L}\\p{N}_:/|#])");
    public static Component styled(String text){
        var result=Component.empty();var matcher=WORD.matcher(text);int end=0;
        while(matcher.find()){result.append(text.substring(end,matcher.start()));result.append(Component.literal(matcher.group()).withStyle(s->s.withColor(color(matcher.group()))));end=matcher.end();}
        result.append(text.substring(end));return result;
    }
}
