package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.PentaclePackageRecipe;
import dev.recursivecraft.runtime.PentacleBlueprint;
import java.util.List;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

final class PentaclePackageJeiCategory implements IRecipeCategory<PentaclePackageJeiCategory.Display> {
    record Display(ResourceLocation id,PentaclePackageRecipe recipe) {}
    static final RecipeType<Display> TYPE=RecipeType.create("recursivecraft","pentacle_package",Display.class);
    private final IDrawable icon;
    PentaclePackageJeiCategory(IGuiHelper helper) {
        icon=helper.createDrawableItemStack(ModContent.PENTACLE_PACKAGES.values().iterator().next().get().getDefaultInstance());
    }
    @Override public RecipeType<Display> getRecipeType(){return TYPE;}
    @Override public ResourceLocation getRegistryName(Display display){return display.id();}
    @Override public Component getTitle(){return Component.translatable("jei.recursivecraft.pentacle_package");}
    @Override public IDrawable getIcon(){return icon;}
    @Override public int getWidth(){return 220;}
    @Override public int getHeight(){return 170;}
    @Override public void setRecipe(IRecipeLayoutBuilder builder,Display display,IFocusGroup focus){
        var blueprint=PentacleBlueprint.get(display.recipe());
        int tool=0,material=0;
        for(var group:blueprint.groups()){
            int n=group.chalk()?tool++:material++;
            builder.addInputSlot(6+(n%8)*23,(group.chalk()?22:70)+(n/8)*22).setStandardSlotBackground()
                    .addItemStacks(group.choices().stream().map(c->c.item().getDefaultInstance().copyWithCount(group.count())).toList());
        }
        builder.addOutputSlot(194,126).setStandardSlotBackground().addItemStack(display.recipe().getResultItem(Minecraft.getInstance().level.registryAccess()));
    }
    @Override public void draw(Display display,IRecipeSlotsView slots,GuiGraphics graphics,double x,double y){
        var font=Minecraft.getInstance().font;
        graphics.drawString(font,"粉笔：只需持有，不消耗",6,5,0x27663A,false);
        graphics.drawString(font,"封包材料（含供料碗，可替换同类材料）",6,54,0x404040,false);
        graphics.drawString(font,"仅在规划树制作  →",6,131,0x404040,false);
        graphics.drawString(font,"手持预览 · 对准地面或旧法阵中心右键放置",6,156,0x606060,false);
    }
    static List<Display> recipes(){
        var level=Minecraft.getInstance().level;
        return level==null?List.of():level.getRecipeManager().getAllRecipesFor(ModContent.PENTACLE_PACKAGE_TYPE.get())
                .stream().map(h->new Display(h.id(),h.value())).toList();
    }
}
