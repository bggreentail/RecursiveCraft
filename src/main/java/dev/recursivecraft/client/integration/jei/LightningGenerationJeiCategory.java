package dev.recursivecraft.client.integration.jei;

import appeng.api.stacks.AEKey;
import dev.recursivecraft.integration.ae2.AeLightningBridge;
import dev.recursivecraft.runtime.CraftResource;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.recipe.*;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;

/** Uses AE2LT's real ingredient type, helper and lightning artwork. No proxy items. */
final class LightningGenerationJeiCategory implements IRecipeCategory<Boolean> {
    static final RecipeType<Boolean> TYPE=RecipeType.create("recursivecraft","lightning_generation",Boolean.class);
    static final CraftResource OUTPUT=new CraftResource(CraftResource.Kind.LIGHTNING,AeLightningBridge.HIGH);
    @SuppressWarnings("unchecked") static IIngredientType<AEKey> ingredientType() {
        try {return (IIngredientType<AEKey>)Class.forName("com.moakiee.ae2lt.integration.jei.LightningJeiIngredients").getField("TYPE").get(null);}
        catch(ReflectiveOperationException e){throw new IllegalStateException("AE2LT lightning JEI integration unavailable",e);}
    }
    static void exposeIngredients(IJeiRuntime runtime) {
        if(!net.neoforged.fml.ModList.get().isLoaded("ae2lt"))return;
        var type=ingredientType();var manager=runtime.getIngredientManager();
        var existing=manager.getAllIngredients(type);
        var values=java.util.stream.Stream.of(AeLightningBridge.HIGH,AeLightningBridge.EXTREME)
                .map(id->AeLightningBridge.key(new CraftResource(CraftResource.Kind.LIGHTNING,id)))
                .filter(java.util.Objects::nonNull).filter(key->!existing.contains(key)).toList();
        if(!values.isEmpty())manager.addIngredientsAtRuntime(type,values);
    }
    private final IDrawable icon;
    LightningGenerationJeiCategory(IGuiHelper helper){icon=helper.createDrawableIngredient(ingredientType(),AeLightningBridge.key(OUTPUT));}
    @Override public RecipeType<Boolean> getRecipeType(){return TYPE;}
    @Override public Component getTitle(){return Component.literal("世界闪电生产");}
    @Override public IDrawable getIcon(){return icon;}
    @Override public int getWidth(){return 174;}
    @Override public int getHeight(){return 78;}
    @Override public void setRecipe(IRecipeLayoutBuilder b,Boolean recipe,IFocusGroup focus){
        var mother=BuiltInRegistries.ITEM.get(ResourceLocation.parse("ae2lt:flawless_budding_overload_crystal"));
        b.addSlot(RecipeIngredientRole.CATALYST,22,30).setStandardSlotBackground().addItemStack(mother.getDefaultInstance());
        b.addSlot(RecipeIngredientRole.CATALYST,22,8).setStandardSlotBackground().addItemStack(Items.LIGHTNING_ROD.getDefaultInstance());
        b.addOutputSlot(143,25).setStandardSlotBackground().addIngredient(ingredientType(),AeLightningBridge.key(OUTPUT));
    }
    @Override public void draw(Boolean recipe,IRecipeSlotsView slots,GuiGraphics g,double x,double y){
        var f=Minecraft.getInstance().font;
        g.drawString(f,"→",96,29,0xFF413F54,false);
        g.drawString(f,"中键绑定避雷针",4,57,0xFF413F54,false);
        g.drawString(f,"需闪电存储空间",4,68,0xFF696D88,false);
    }
}
