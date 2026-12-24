package dev.recursivecraft.client;

import appeng.api.stacks.*;
import dev.recursivecraft.client.integration.jei.JeiBookmarkBridge;
import dev.recursivecraft.search.EnhancedSearchIndex.Fact;
import java.util.*;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.fluids.FluidStack;

/** Prepared on the client thread. JEI and AE retain their own ingredient/key and renderer. */
public record EnhancedSearchResource(Fact fact,Renderer renderer) {
    private static final Set<String> failedTypes=new HashSet<>();
    @FunctionalInterface public interface Renderer {void render(GuiGraphics graphics,int x,int y);}
    public void render(GuiGraphics graphics,int x,int y){renderer.render(graphics,x,y);}
    private static Fact resource(String kind,String id,String name,Set<String> tags){
        return new Fact(id,name,false,tags,0,0,false,false,EnhancedSearchCatalog.modName(id.substring(0,id.indexOf(':'))),kind);
    }
    public static <T> EnhancedSearchResource jei(ITypedIngredient<T> typed){
        try{return jeiSnapshot(typed);}catch(RuntimeException|LinkageError error){
            String type=typed.getIngredient().getClass().getName();
            if(failedTypes.add(type))org.slf4j.LoggerFactory.getLogger("RecursiveCraftSearch").warn("Skipped unsupported search ingredient {}",type,error);
            return null;
        }
    }
    private static <T> EnhancedSearchResource jeiSnapshot(ITypedIngredient<T> typed){
        Object value=typed.getIngredient();
        if(value instanceof ItemStack stack){var copy=stack.copy();return new EnhancedSearchResource(EnhancedSearchCatalog.fact(copy),(g,x,y)->g.renderItem(copy,x,y));}
        if(value instanceof FluidStack fluid){var copy=fluid.copy();copy.setAmount(1000);
            String id=BuiltInRegistries.FLUID.getKey(copy.getFluid()).toString();var tags=new HashSet<String>();
            copy.getFluid().builtInRegistryHolder().tags().forEach(tag->tags.add("minecraft:fluid|"+tag.location()));
            return new EnhancedSearchResource(resource("fluid",id,copy.getHoverName().getString(),tags),(g,x,y)->drawJei(g,copy,x,y));
        }
        if(ModList.get().isLoaded("mekanism")){var chemical=ChemicalAdapter.jei(value);if(chemical!=null)return chemical;}
        var helper=JeiBookmarkBridge.searchHelper(typed.getType());if(helper==null)return null;
        // Other registered JEI types retain their real names/IDs; never infer a fluid from a name.
        var copy=helper.copyIngredient(typed.getIngredient());var id=helper.getResourceLocation(copy);
        return new EnhancedSearchResource(resource("other",id.toString(),helper.getDisplayName(copy),Set.of()),(g,x,y)->drawJei(g,copy,x,y));
    }
    private static void drawJei(GuiGraphics graphics,Object value,int x,int y){
        JeiBookmarkBridge.render(graphics,value,x,y);
    }
    public static EnhancedSearchResource ae(AEKey key){
        Fact fact;
        if(key instanceof AEItemKey item)fact=EnhancedSearchCatalog.fact(item.toStack());
        else if(key instanceof AEFluidKey fluid){var tags=new HashSet<String>();
            fluid.getFluid().builtInRegistryHolder().tags().forEach(tag->tags.add("minecraft:fluid|"+tag.location()));
            fact=resource("fluid",key.getId().toString(),key.getDisplayName().getString(),tags);
        }else{
            Fact chemical=ModList.get().isLoaded("mekanism")&&ModList.get().isLoaded("appmek")?MekanismAeAdapter.fact(key):null;
            fact=chemical!=null?chemical:resource("other",key.getId().toString(),key.getDisplayName().getString(),Set.of());
        }
        return new EnhancedSearchResource(fact,(g,x,y)->appeng.api.client.AEKeyRendering.drawInGui(Minecraft.getInstance(),g,x,y,key));
    }
    /** Optional types occur only in this guarded class, so packs without Mekanism can load the main adapter. */
    private static final class ChemicalAdapter {
        static Fact fact(mekanism.api.chemical.ChemicalStack stack){
            var tags=new HashSet<String>();stack.getTags().forEach(tag->tags.add("mekanism:chemical|"+tag.location()));
            return resource("chemical",stack.getTypeRegistryName().toString(),stack.getTextComponent().getString(),tags);
        }
        static EnhancedSearchResource jei(Object value){
            if(!(value instanceof mekanism.api.chemical.ChemicalStack stack))return null;
            var copy=stack.copyWithAmount(1000);return new EnhancedSearchResource(fact(copy),(g,x,y)->drawJei(g,copy,x,y));
        }
    }
    private static final class MekanismAeAdapter {
        static Fact fact(AEKey key){return key instanceof me.ramidzkh.mekae2.ae2.MekanismKey chemical?ChemicalAdapter.fact(chemical.getStack()):null;}
    }
}
