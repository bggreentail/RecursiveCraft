package dev.recursivecraft.runtime;

import java.util.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** Recipe predicates only. Actual cages always remain exact component-bearing AE keys. */
public final class BeeResources {
    private static final ResourceLocation CAGE=ResourceLocation.parse("productivebees:bee_cage");
    public static CraftResource of(ResourceLocation type, boolean adult) {
        return new CraftResource(CraftResource.Kind.ITEM,CAGE,(adult?"adult_bee@":"bee@")+type);
    }
    public static boolean predicate(CraftResource resource) {
        return resource!=null&&resource.kind()==CraftResource.Kind.ITEM&&resource.id().equals(CAGE)
                &&(resource.variant().startsWith("bee@")||resource.variant().startsWith("adult_bee@"));
    }
    public static ResourceLocation type(CraftResource resource) {
        return predicate(resource)?ResourceLocation.tryParse(resource.variant().substring(resource.variant().indexOf('@')+1)):null;
    }
    public static boolean cage(CraftResource resource) {
        if(resource==null||resource.kind()!=CraftResource.Kind.ITEM)return false;
        if(!resource.id().getNamespace().equals("productivebees"))return false;
        for(Class<?> c=BuiltInRegistries.ITEM.get(resource.id()).getClass();c!=null;c=c.getSuperclass())
            if(c.getName().equals("cy.jdkdigital.productivebees.common.item.BeeCage"))return true;
        return false;
    }
    public static boolean matches(CraftResource expected,CraftResource actual) {
        if(!predicate(expected)||actual==null)return false;
        var type=type(expected);if(type==null)return false;
        if(predicate(actual))return type.equals(type(actual))
                &&(!expected.variant().startsWith("adult_bee@")||actual.variant().startsWith("adult_bee@"));
        if(!cage(actual)||!actual.variant().startsWith("components@"))return false;
        try {
            // Read identity without reconstructing a bee, consuming registry holders, or dropping any data.
            var data=TagParser.parseTag(actual.variant().substring("components@".length())).getCompound("minecraft:custom_data");
            String entity=data.getString("entity");
            String bee=entity.equals("productivebees:configurable_bee")?data.getString("type"):entity;
            return type.toString().equals(bee)&&(!expected.variant().startsWith("adult_bee@")||data.getInt("Age")>=0);
        }catch(Exception malformed){return false;}
    }
    public static ItemStack display(CraftResource resource,HolderLookup.Provider registries) {
        if(!predicate(resource)||type(resource)==null||!net.neoforged.fml.ModList.get().isLoaded("productivebees"))return ItemStack.EMPTY;
        return Native.display(type(resource),resource.variant().startsWith("adult_bee@"));
    }
    static int specificity(CraftResource resource){return !predicate(resource)?0:resource.variant().startsWith("adult_bee@")?1:2;}
    static long amount(Map<CraftResource,Long> stock,CraftResource expected){
        if(!predicate(expected))return stock.getOrDefault(expected,0L);
        long total=0;for(var entry:stock.entrySet())if(matches(expected,entry.getKey()))
            total=entry.getValue()>Long.MAX_VALUE-total?Long.MAX_VALUE:total+entry.getValue();
        return total;
    }
    static boolean containsAll(Map<CraftResource,Long> stock,Map<CraftResource,Long> demands){
        if(demands.keySet().stream().noneMatch(BeeResources::predicate))
            return demands.entrySet().stream().allMatch(e->stock.getOrDefault(e.getKey(),0L)>=e.getValue());
        var remaining=new LinkedHashMap<>(stock);
        for(var demand:demands.entrySet().stream().sorted(Comparator.comparingInt(e->specificity(e.getKey()))).toList()){
            long needed=demand.getValue();
            for(var entry:remaining.entrySet())if(entry.getKey().equals(demand.getKey())||matches(demand.getKey(),entry.getKey())){
                long take=Math.min(needed,Math.max(0,entry.getValue()));entry.setValue(entry.getValue()-take);needed-=take;if(needed==0)break;
            }if(needed>0)return false;
        }return true;
    }
    private static final class Native {
        static ItemStack display(ResourceLocation type,boolean adult) {
            var supplier=cy.jdkdigital.productivebees.common.crafting.ingredient.BeeIngredientFactory.getIngredient(type);
            var bee=supplier==null?null:supplier.get();if(bee==null)return ItemStack.EMPTY;
            var stack=BuiltInRegistries.ITEM.get(CAGE).getDefaultInstance();
            var data=new CompoundTag();data.putString("entity",BuiltInRegistries.ENTITY_TYPE.getKey(bee.getBeeEntity()).toString());
            if(bee.isConfigurable())data.putString("type",type.toString());
            stack.set(DataComponents.CUSTOM_DATA,CustomData.of(data));
            String nameKey=bee.isConfigurable()?"entity."+type.getNamespace()+"."+type.getPath()+"_bee":bee.getBeeEntity().getDescriptionId();
            var name=net.minecraft.network.chat.Component.translatableWithFallback(nameKey,type.toString());
            if(adult)name.append(" · ").append(net.minecraft.network.chat.Component.translatable("order.recursivecraft.bee_adult"));
            stack.set(DataComponents.CUSTOM_NAME,name);return stack;
        }
    }
    private BeeResources(){}
}
