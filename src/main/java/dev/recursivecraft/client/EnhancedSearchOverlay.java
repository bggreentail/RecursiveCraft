package dev.recursivecraft.client;

import dev.recursivecraft.search.EnhancedSearchIndex;
import dev.recursivecraft.search.SearchDrawerLayout;
import dev.recursivecraft.search.SearchDrawerInput;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import org.lwjgl.glfw.GLFW;

/** Keeps the host EditBox focused. Only the drawer's own gestures are consumed. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class EnhancedSearchOverlay {
    private record Binding(Screen owner,EditBox box,EnhancedSearchSession session,Runnable prepare,EnhancedSearchSyntax.Installation syntax,boolean widerPreview){}
    private static final Map<EditBox,Binding> fields=new WeakHashMap<>();
    private static Binding active;
    private static SearchDrawerLayout layout;
    private static boolean consumedClick;
    private static final Set<EditBox> nativeDrawing=Collections.newSetFromMap(new WeakHashMap<>());
    // Cache only rows actually drawn. Keys use identity to avoid hashing large membership sets.
    private static List<EnhancedSearchIndex.Suggestion> cachedSuggestions=List.of();
    private static final Map<EnhancedSearchIndex.Suggestion,RowText> rowTexts=new IdentityHashMap<>();
    private static final class RowText {
        final String name,detail,source;
        final SearchIndicator indicator;
        List<Component> tooltip;
        RowText(EnhancedSearchIndex.Suggestion suggestion){var c=suggestion.condition();name=SearchSuggestionText.name(c);detail=SearchSuggestionText.detail(c);source=SearchSuggestionText.source(c);indicator=SearchIndicator.of(c);}
        List<Component> tooltip(EnhancedSearchIndex.Suggestion suggestion){if(tooltip==null)tooltip=SearchSuggestionText.tooltip(suggestion);return tooltip;}
    }
    private static List<Component> tooltipInput;
    private static List<net.minecraft.util.FormattedCharSequence> tooltipLines=List.of();
    private static net.minecraft.client.gui.Font tooltipFont;
    private static int tooltipWidthCached,tooltipMaxLines;
    private static void clearDrawingCache(){cachedSuggestions=List.of();rowTexts.clear();tooltipInput=null;tooltipLines=List.of();tooltipFont=null;}
    private EnhancedSearchOverlay(){}
    public static void attach(EditBox field,EnhancedSearchSession session,Runnable prepare){
        attach(field,session,prepare,false);
    }
    public static void attach(EditBox field,EnhancedSearchSession session,Runnable prepare,boolean widerPreview){
        Screen screen=Minecraft.getInstance().screen;if(screen==null)return;
        Binding previous=fields.get(field);
        if(previous==null||previous.owner()!=screen){if(previous!=null&&previous.syntax!=null)previous.syntax.restore(field);fields.put(field,new Binding(screen,field,session,prepare,EnhancedSearchSyntax.install(field),widerPreview));}
        // Restored enhanced text also needs publication when its EditBox is not focused.
        session.pollSnapshot();if(session.takeSnapshotRefresh())session.refresh();
        if(field.isFocused()&&field.visible&&field.active){
            Binding next=fields.get(field);
            if(active!=next){if(active!=null)active.session.open=false;active=next;session.open=true;layout=null;clearDrawingCache();}
            sync();
        }
    }
    public static void detach(EditBox field){if(active!=null&&active.box==field){active.session.open=false;active=null;layout=null;}}
    public static int cursorFor(EnhancedSearchSession session,String text){
        return active!=null&&active.session==session&&active.owner==Minecraft.getInstance().screen&&active.box.isFocused()&&active.box.getValue().equals(text)?active.box.getCursorPosition():text.length();
    }
    public static List<EnhancedSearchSession.ColorSpan> conditionColors(EditBox field){
        var binding=fields.get(field);return binding==null?List.of():binding.session.conditionColors(field.getValue());
    }
    private static boolean sync(){
        if(active==null)return false;
        if(active.owner!=Minecraft.getInstance().screen||!active.box.isFocused()||!active.box.visible){detach(active.box);return false;}
        active.session.pollSnapshot();active.prepare.run();
        boolean changed=active.session.observe(active.box.getValue(),active.box.getCursorPosition());
        boolean installed=active.session.takeSnapshotRefresh();
        if(changed||installed)active.session.refresh();
        active.session.update();
        return EnhancedSearchIndex.enhanced(active.box.getValue());
    }
    private static SearchDrawerLayout geometry(){
        Screen screen=active.owner;EditBox box=active.box;var s=active.session;
        int width=active.widerPreview?Math.max(box.getWidth(),Math.min(220,Math.max(160,box.getWidth()+64))):box.getWidth();
        double scale = screen instanceof FittedMachineScreen<?> machine ? machine.contentScale() : 1;
        return SearchDrawerLayout.fit(screen.width,screen.height,(int)(box.getX()*scale),(int)(box.getY()*scale),
            (int)Math.ceil(width*scale),(int)Math.ceil(box.getHeight()*scale),
            s.waiting()?1:Math.max(1,s.suggestions().size()),s.query().terms().size()+(s.query().previewLabel().isEmpty()?0:1));
    }
    private static void apply(String text,int cursor){active.box.setValue(text);active.box.moveCursorTo(Math.min(text.length(),cursor),false);active.box.setFocused(true);sync();active.session.refresh();}
    private static void accept(int i){var s=active.session;var suggestion=s.suggestions().get(i);if(suggestion.removal()!=null&&suggestion.pending())return;int cursor=s.acceptCursor(suggestion);apply(s.accept(suggestion),cursor);}
    public static boolean key(EditBox field,int key,int modifiers){
        if(active==null||active.box!=field||!sync())return false;
        var s=active.session;
        var action=SearchDrawerInput.key(key,modifiers,true,s.open,s.selected,s.suggestions().size(),s.waiting(),SearchImeGuard.composing());
        if(action==SearchDrawerInput.Action.FINISH){s.finish();return false;}
        if(action==SearchDrawerInput.Action.CLOSE){s.open=false;return true;}
        if(action==SearchDrawerInput.Action.ACCEPT){accept(s.selected);return true;}
        if(action==SearchDrawerInput.Action.DOWN||action==SearchDrawerInput.Action.UP){
            s.selected=Math.floorMod(s.selected+(key==GLFW.GLFW_KEY_DOWN?1:-1),s.suggestions().size());
            layout=geometry();if(s.selected<s.scroll)s.scroll=s.selected;if(s.selected>=s.scroll+layout.rows())s.scroll=Math.max(0,s.selected-layout.rows()+1);return true;}
        return false;
    }
    public static boolean click(double x,double y,int button){
        if(!sync()||!active.session.open)return false;layout=geometry();
        if(!layout.panel().contains(x,y))return false;
        var s=active.session;
        if(button==0){
            for(int i=0;i<layout.chipRows();i++){int at=s.chipScroll+i;if(at<s.query().terms().size()&&layout.chip(i).contains(x,y)){
                var term=s.query().terms().get(at);apply(s.remove(term),1);return true;}}
            for(int i=0;i<layout.rows();i++){int at=s.scroll+i;if(at<s.suggestions().size()&&layout.row(i).contains(x,y)){
                var suggestion=s.suggestions().get(at);if(suggestion.removal()==null||!suggestion.pending())accept(at);return true;}}
        }
        return true;
    }
    public static boolean scroll(double x,double y,double delta){
        if(!sync()||!active.session.open)return false;layout=geometry();if(!layout.panel().contains(x,y))return false;
        var s=active.session;
        if(layout.chipRows()>0&&y<layout.row(0).y())s.chipScroll=Math.clamp(s.chipScroll-(int)Math.signum(delta),0,Math.max(0,s.query().terms().size()+(s.query().previewLabel().isEmpty()?0:1)-layout.chipRows()));
        else s.scroll=Math.clamp(s.scroll-(int)Math.signum(delta),0,Math.max(0,s.suggestions().size()-layout.rows()));return true;
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void key(ScreenEvent.KeyPressed.Pre e){if(active!=null&&active.owner==e.getScreen()&&key(active.box,e.getKeyCode(),e.getModifiers()))e.setCanceled(true);}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void click(ScreenEvent.MouseButtonPressed.Pre e){if(click(e.getMouseX(),e.getMouseY(),e.getButton())){consumedClick=true;e.setCanceled(true);}}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void release(ScreenEvent.MouseButtonReleased.Pre e){if(consumedClick){consumedClick=false;e.setCanceled(true);}}
    @SubscribeEvent(priority=EventPriority.HIGHEST) public static void scroll(ScreenEvent.MouseScrolled.Pre e){if(scroll(e.getMouseX(),e.getMouseY(),e.getScrollDeltaY()))e.setCanceled(true);}
    @SubscribeEvent public static void close(ScreenEvent.Closing e){fields.entrySet().removeIf(v->{var binding=v.getValue();if(binding.owner!=e.getScreen())return false;if(binding.syntax!=null)binding.syntax.restore(binding.box);return true;});if(active!=null&&active.owner==e.getScreen()){active.session.open=false;active=null;layout=null;clearDrawingCache();}consumedClick=false;}
    @SubscribeEvent public static void tags(TagsUpdatedEvent e){
        if(e.getUpdateCause()!=TagsUpdatedEvent.UpdateCause.CLIENT_PACKET_RECEIVED)return;
        Minecraft.getInstance().execute(EnhancedSearchCatalog::tagsUpdated);
    }
    @SubscribeEvent public static void login(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingIn e){EnhancedSearchCatalog.warmup();}
    @SubscribeEvent public static void logout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut e){
        fields.values().forEach(b->{if(b.syntax!=null)b.syntax.restore(b.box);});
        active=null;layout=null;fields.clear();nativeDrawing.clear();clearDrawingCache();consumedClick=false;EnhancedSearchCatalog.disconnected();
    }
    @SubscribeEvent(priority=EventPriority.LOWEST) public static void render(ScreenEvent.Render.Post e){
        if(active!=null&&nativeDrawing.contains(active.box))return;
        draw(e.getGuiGraphics(),e.getMouseX(),e.getMouseY());
    }
    public static void renderNative(EditBox field,GuiGraphics g,int mouseX,int mouseY){
        nativeDrawing.add(field);
        if(active!=null&&active.box==field)draw(g,mouseX,mouseY);
    }
    private static void draw(GuiGraphics g,int mouseX,int mouseY){
        if(!sync()||!active.session.open)return;
        layout=geometry();var s=active.session;s.countWindow(layout.rows());var font=Minecraft.getInstance().font;
        var suggestions=s.suggestions();
        if(cachedSuggestions!=suggestions){cachedSuggestions=suggestions;rowTexts.clear();tooltipInput=null;}
        g.pose().pushPose();g.pose().translate(0,0,700);
        String title=!s.snapshotError().isEmpty()?"增强搜索 · "+s.snapshotError():s.waiting()?"增强搜索 · 等待计数…":!s.query().error().isEmpty()?s.query().error():s.query().terms().stream().anyMatch(t->t.ambiguous())?"增强搜索 · 条件待选择":
            s.resultCount()==0?"增强搜索 · 没有匹配物品":"增强搜索 · "+s.resultCount()+" 种";
        SearchDrawerUi.frame(g,font,layout,title);
        List<Component> tooltip=null;
        if(mouseX>=layout.x()&&mouseX<layout.x()+layout.width()&&mouseY>=layout.y()&&mouseY<layout.y()+SearchDrawerLayout.HEADER){
            tooltip=new ArrayList<>();tooltip.add(Component.literal(title));
            if(!s.query().explanation().isEmpty())tooltip.add(EnhancedSearchSyntax.styled(s.query().explanation()));
            tooltip.add(EnhancedSearchSyntax.styled("AND 同时满足 · OR 任选其一 · NOT 排除"));}
        for(int i=0;i<layout.chipRows();i++){int at=s.chipScroll+i;if(at<s.query().terms().size()){
            var r=layout.chip(i);var term=s.query().terms().get(at);String relation=s.query().relation(term);
            String label=term.condition()==null?term.label():term.condition().category()+"："+SearchSuggestionText.name(term.condition());
            SearchDrawerUi.chip(g,font,r,relation.substring(0,Math.min(3,relation.length()))+" · "+label,r.contains(mouseX,mouseY),term.condition()==null?null:SearchIndicator.of(term.condition()));
            if(r.contains(mouseX,mouseY))tooltip=List.of(EnhancedSearchSyntax.styled(relation+term.label()),EnhancedSearchSyntax.styled(s.query().explanation()),Component.literal("点击删除此条件"));}
            else if(at==s.query().terms().size()&&!s.query().previewLabel().isEmpty()){
                var r=layout.chip(i);SearchDrawerUi.preview(g,font,r,s.query().previewLabel().replace("输入中 · 名称包含：","名称：").replace("（含拼音）",""));
                if(r.contains(mouseX,mouseY))tooltip=List.of(Component.literal(s.query().previewLabel()),Component.literal("名称直接匹配中文、拼音全拼及首字母；接受建议后才绑定分类条件"));}}
        for(int i=0;i<layout.rows();i++){int at=s.scroll+i;if(at>=suggestions.size())break;var suggestion=suggestions.get(at);var r=layout.row(i);
            if(rowTexts.size()>=32&&!rowTexts.containsKey(suggestion))rowTexts.clear();
            var rowText=rowTexts.computeIfAbsent(suggestion,RowText::new);
            boolean hover=r.contains(mouseX,mouseY);SearchDrawerUi.row(g,font,r,rowText.name,rowText.detail,rowText.source,suggestion.pending()?"…":suggestion.count()<0?"":suggestion.count()+" 种",s.selected==at||hover,rowText.indicator);
            int icons=SearchDrawerUi.iconCount(r.width());
            for(int j=0;j<Math.min(icons,suggestion.examples().size());j++)s.renderExample(g,suggestion.examples().get(j),r.x()+r.width()-icons*18+j*18,r.y()+17);
            if(hover)tooltip=rowText.tooltip(suggestion);
        }
        if(!s.waiting()&&s.suggestions().isEmpty()&&layout.rows()>0){var r=layout.row(0);SearchDrawerUi.row(g,font,r,"没有补全建议","未知词完成后按名称包含筛选","", "",false);}
        if(tooltip!=null){
            int tooltipWidth=Math.max(1,Math.min(300,active.owner.width-24));
            int maxLines=Math.max(1,(active.owner.height-24)/(font.lineHeight+1));
            if(tooltipFont!=font||tooltipWidthCached!=tooltipWidth||tooltipMaxLines!=maxLines||!tooltip.equals(tooltipInput)){
                var wrapped=new ArrayList<net.minecraft.util.FormattedCharSequence>();
                for(var line:tooltip)if(!line.getString().isBlank())wrapped.addAll(font.split(line,tooltipWidth));
                if(wrapped.size()>maxLines){wrapped.subList(Math.max(0,maxLines-1),wrapped.size()).clear();wrapped.add(Component.literal("…").getVisualOrderText());}
                tooltipInput=List.copyOf(tooltip);tooltipFont=font;tooltipWidthCached=tooltipWidth;tooltipMaxLines=maxLines;tooltipLines=List.copyOf(wrapped);
            }
            g.renderTooltip(font,tooltipLines,mouseX,mouseY);
        }
        g.pose().popPose();
    }
}
