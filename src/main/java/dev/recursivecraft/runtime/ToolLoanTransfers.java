package dev.recursivecraft.runtime;

import dev.recursivecraft.content.ToolManagementData;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;

/** The transaction engine has no game bootstrap dependency; adapters use real ItemStacks. */
public final class ToolLoanTransfers {
    private ToolLoanTransfers(){}
    public interface Slots<T>{int size();T get(int slot);void set(int slot,T item);}
    public interface Loan<T>{T stored();void stored(T item);String token();default int origin(){return -1;}default void origin(int slot){} }
    public interface Items<T>{boolean empty(T item);T empty();String token(T item);void token(T item,String token);default String displaced(T item){return "";}default void displaced(T item,String token){} }
    public static <T> String take(Slots<T> slots,int selected,int mainSlots,Loan<T> loan,Items<T> items) {
        T hand=slots.get(selected);int free=-1;
        if(!items.empty(hand)) {
            for(int i=0;i<Math.min(mainSlots,slots.size());i++)if(i!=selected&&items.empty(slots.get(i))){free=i;break;}
            if(free<0)return "背包没有空格，主手与工具保持原位";
        }
        T tool=loan.stored();if(items.empty(tool))return "工具已被取出";
        loan.origin(selected);
        if(!items.empty(hand)){items.displaced(hand,loan.token());slots.set(free,hand);}
        items.token(tool,loan.token());slots.set(selected,tool);loan.stored(items.empty());return "";
    }
    public static <T> String putBack(Slots<T> slots,Loan<T> loan,Items<T> items) {
        if(!items.empty(loan.stored()))return "原槽位已有工具";
        int found=-1;
        for(int i=0;i<slots.size();i++)if(!items.empty(slots.get(i))&&loan.token().equals(items.token(slots.get(i)))){found=i;break;}
        if(found<0)return "原工具不在身上，归还位已保留";
        T tool=slots.get(found);items.token(tool,"");items.displaced(tool,"");loan.stored(tool);slots.set(found,items.empty());
        for(int i=0;i<slots.size();i++) {
            T old=slots.get(i);if(items.empty(old)||!loan.token().equals(items.displaced(old)))continue;
            items.displaced(old,"");int origin=loan.origin();
            if(origin>=0&&origin<slots.size()&&items.empty(slots.get(origin))){slots.set(i,items.empty());slots.set(origin,old);}
            break;
        }
        loan.origin(-1);return "";
    }
    private static Slots<ItemStack> slots(Container inv){return new Slots<>(){
        public int size(){return inv.getContainerSize();}public ItemStack get(int i){return inv.getItem(i);}public void set(int i,ItemStack item){inv.setItem(i,item);}
    };}
    private static Loan<ItemStack> loan(ToolManagementData d,ToolManagementData.Entry e){return new Loan<>(){
        public ItemStack stored(){return e.stack;}public String token(){return d.token(e);}
        public void stored(ItemStack item){e.stack=item;if(!item.isEmpty())e.preview=item.copy();}
        public int origin(){return e.displacedOrigin;}public void origin(int slot){e.displacedOrigin=slot;}
    };}
    private static Items<ItemStack> items(){return new Items<>(){
        public boolean empty(ItemStack item){return item.isEmpty();}public ItemStack empty(){return ItemStack.EMPTY;}
        public String token(ItemStack item){return ToolManagementData.loan(item);}public void token(ItemStack item,String value){ToolManagementData.setLoan(item,value);}
        public String displaced(ItemStack item){return item.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).copyTag().getString("recursivecraft_displaced_hand");}
        public void displaced(ItemStack item,String value){
            var tag=item.getOrDefault(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.EMPTY).copyTag();
            if(value.isEmpty())tag.remove("recursivecraft_displaced_hand");else tag.putString("recursivecraft_displaced_hand",value);
            if(tag.isEmpty())item.remove(net.minecraft.core.component.DataComponents.CUSTOM_DATA);else item.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA,net.minecraft.world.item.component.CustomData.of(tag));
        }
    };}
    public static String take(Container inv,int selected,int mainSlots,ToolManagementData d,ToolManagementData.Entry e){return take(slots(inv),selected,mainSlots,loan(d,e),items());}
    public static String putBack(Container inv,ToolManagementData d,ToolManagementData.Entry e){return putBack(slots(inv),loan(d,e),items());}
}
