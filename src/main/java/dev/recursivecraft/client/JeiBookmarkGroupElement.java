package dev.recursivecraft.client;

import java.util.Optional;
import java.lang.reflect.*;
import mezz.jei.gui.overlay.elements.IElement;
import mezz.jei.common.gui.JeiTooltip;
import dev.recursivecraft.client.integration.jei.JeiSearchBookmark;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** A native grid cell owned by a plain group; blank cells reserve real space, never duplicate icons. */
public final class JeiBookmarkGroupElement implements InvocationHandler {
    public final String group;
    public final ItemStack folder;
    public final boolean blank;
    public final boolean result;
    public final boolean stock;
    public final IElement<?> original;
    private JeiBookmarkGroupElement(IElement<?> original,String group,ItemStack folder,boolean blank,boolean result,boolean stock){
        this.original=original;this.group=group;this.folder=folder;
        this.blank=blank;this.result=result;this.stock=stock;
    }
    public static <T>IElement<T> wrap(IElement<T> original,String group,ItemStack folder,boolean blank,boolean result){return wrap(original,group,folder,blank,result,false);}
    @SuppressWarnings("unchecked") public static <T>IElement<T> wrap(IElement<T> original,String group,ItemStack folder,boolean blank,boolean result,boolean stock){
        return (IElement<T>)Proxy.newProxyInstance(IElement.class.getClassLoader(),new Class<?>[]{IElement.class},
            new JeiBookmarkGroupElement(original,group,folder,blank,result,stock));
    }
    public static JeiBookmarkGroupElement of(IElement<?> element){
        if(element!=null&&Proxy.isProxyClass(element.getClass())){
            var handler=Proxy.getInvocationHandler(element);if(handler instanceof JeiBookmarkGroupElement group)return group;
        }
        return null;
    }
    /** Delegate runtime interface methods, including the tooltip type relocated in JEI 19.44. */
    @Override public Object invoke(Object proxy,Method method,Object[] arguments)throws Throwable {
        if(method.getName().equals("equals"))return proxy==arguments[0];
        if(method.getName().equals("hashCode"))return System.identityHashCode(proxy);
        if(method.getName().equals("toString"))return "BookmarkGroup["+group+"]";
        if(blank)switch(method.getName()){
            case "isVisible":return true;
            case "getBookmark":return Optional.empty();
            case "createRenderOverlay","show","getTooltip","tick":return null;
            case "handleClick":return false;
        }
        try{
            Object value=method.invoke(original,arguments);
            if(method.getName().equals("getTooltip")&&result&&!folder.isEmpty())
                JeiSearchBookmark.read(folder).ifPresent(search->{
                    var tooltip=(JeiTooltip)arguments[0];tooltip.add(Component.literal("收藏条件："+search.text()));

                });
            if(method.getName().equals("getTooltip")&&!result&&!folder.isEmpty()){
                var tooltip=(JeiTooltip)arguments[0];tooltip.add(Component.literal("拖动调整位置 · 拖入物品添加收藏 · 右键管理"));
                tooltip.add(Component.literal("右下角拖动缩放 · 滚轮浏览夹内物品"));
                JeiSearchBookmark.read(folder).filter(q->dev.recursivecraft.search.EnhancedSearchIndex.usesStock(q.text())&&!SearchInventory.available())
                    .ifPresent(q->tooltip.add(Component.literal("库存不可用：请打开 AE 终端")));
            }
            if(method.getName().equals("getTooltip")&&!blank){
                var stack=original.getTypedIngredient().getItemStack().orElse(ItemStack.EMPTY);
                if(!stack.isEmpty()&&JeiManualFolders.id(stack).isEmpty()){
                    long amount=SearchInventory.amount(stack);
                    if(amount>0)((JeiTooltip)arguments[0]).add(Component.literal((SearchInventory.live()?"AE 库存：":"AE 库存（上次快照）：")+amount));
                }
            }
            return value;
        }catch(InvocationTargetException error){throw error.getCause();}
    }
}
