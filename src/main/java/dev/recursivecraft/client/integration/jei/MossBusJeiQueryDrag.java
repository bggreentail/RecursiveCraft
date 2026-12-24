package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.client.*;
import java.lang.reflect.Field;
import java.util.Map;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.world.item.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.*;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** A drag starting at JEI's actual search field carries the query and stable bindings, never its result list. */
@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class MossBusJeiQueryDrag {
    private MossBusJeiQueryDrag() {}
    private static MossRuleDropTarget owner;
    private static double startX,startY;
    private static boolean dragging;
    private static JeiSearchBookmark.Search rule;
    private static void clear(){owner=null;rule=null;dragging=false;}
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void press(ScreenEvent.MouseButtonPressed.Pre event){
        clear();if(!(event.getScreen() instanceof MossRuleDropTarget screen)||event.getButton()!=0)return;
        var runtime=JeiBookmarkBridge.runtime();if(runtime==null||!runtime.getIngredientListOverlay().isListDisplayed())return;
        try{
            Field field=runtime.getIngredientListOverlay().getClass().getDeclaredField("searchField");field.setAccessible(true);
            var search=(EditBox)field.get(runtime.getIngredientListOverlay());
            if(!search.isMouseOver(event.getMouseX(),event.getMouseY())||search.getValue().isBlank())return;
            String text=search.getValue();Map<String,String> bindings=Map.of();
            if(dev.recursivecraft.search.EnhancedSearchIndex.enhanced(text)){
                runtime.getIngredientFilter().getFilteredIngredients(mezz.jei.api.constants.VanillaTypes.ITEM_STACK);
                var session=EnhancedJeiSearch.SESSION;session.observe(text,text.length());session.finish();bindings=session.bookmarkBindings();
            }
            owner=screen;rule=new JeiSearchBookmark.Search(text,bindings);startX=event.getMouseX();startY=event.getMouseY();
        }catch(ReflectiveOperationException|ClassCastException ignored){clear();}
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void drag(ScreenEvent.MouseDragged.Pre event){
        if(event.getScreen()!=owner||rule==null||event.getMouseButton()!=0)return;
        if(Math.hypot(event.getMouseX()-startX,event.getMouseY()-startY)>=6)dragging=true;
        if(dragging)event.setCanceled(true);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void release(ScreenEvent.MouseButtonReleased.Pre event){
        if(event.getScreen()!=owner||!dragging||event.getButton()!=0){clear();return;}
        owner.ruleDropDirection(event.getMouseX(),event.getMouseY()).ifPresent(input->{
            try{owner.importRule(input,rule.text(),rule.bindings());UpgradeClickSound.play();}catch(IllegalArgumentException ignored){}
        });event.setCanceled(true);clear();
    }
    @SubscribeEvent public static void render(ScreenEvent.Render.Post event){
        if(event.getScreen()!=owner){clear();return;}if(!dragging)return;
        var g=event.getGuiGraphics();g.pose().pushPose();g.pose().translate(0,0,600);
        owner.drawRuleDropTargets(g);
        g.renderItem(new ItemStack(Items.BOOK),event.getMouseX()+5,event.getMouseY()+5);
        g.drawString(net.minecraft.client.Minecraft.getInstance().font,"过滤规则",event.getMouseX()+23,event.getMouseY()+8,0x55D6BE,false);g.pose().popPose();
    }
}
