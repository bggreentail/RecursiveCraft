package dev.recursivecraft.client.integration.jei;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** One indexed recipe: every supported source leads to the complete speed table. */
final class HeatSourceJeiCategory implements IRecipeCategory<HeatSourceJeiCategory.Summary> {
    static final RecipeType<Summary> TYPE=RecipeType.create("recursivecraft","heat_source_summary",Summary.class);
    record Row(int tier,List<ItemStack> sources) {}
    record Summary(List<Row> rows) {}
    private final IDrawable icon;
    HeatSourceJeiCategory(IGuiHelper helper){icon=helper.createDrawableItemStack(Items.CAMPFIRE.getDefaultInstance());}
    @Override public RecipeType<Summary> getRecipeType(){return TYPE;}
    @Override public Component getTitle(){return Component.literal("烧制热源速度汇总");}
    @Override public IDrawable getIcon(){return icon;}
    @Override public int getWidth(){return 204;}
    @Override public int getHeight(){return 198;}
    @Override public void setRecipe(IRecipeLayoutBuilder builder,Summary value,IFocusGroup focus){
        var all=new ArrayList<ItemStack>();
        for(int i=0;i<value.rows().size();i++){
            var row=value.rows().get(i);
            builder.addInputSlot(6,21+i*21).setStandardSlotBackground().addItemStacks(row.sources());
            all.addAll(row.sources());
        }
        // Both recipe lookup and usage lookup on any source open this same table.
        builder.addInvisibleIngredients(RecipeIngredientRole.OUTPUT).addItemStacks(all);
    }
    @Override public void draw(Summary value,IRecipeSlotsView slots,GuiGraphics g,double mx,double my){
        var font=Minecraft.getInstance().font;
        g.drawString(font,"热源类型",6,4,0xff404040,false);
        g.drawString(font,"额外进度 / 刻",120,4,0xff404040,false);
        for(int i=0;i<value.rows().size();i++){
            var row=value.rows().get(i);
            String label=switch(row.tier()){case 6->"6 · 熔炉";case 5->"5 · 龙息";
                case 4->"4 · 岩浆块";case 3->"3 · 熔岩类";case 2->"2 · 营火类";default->"1 · 火把类";};
            g.drawString(font,label,30,25+i*21,0xff404040,false);
            var inputs=slots.getSlotViews(RecipeIngredientRole.INPUT);
            ItemStack shown=i<inputs.size()?inputs.get(i).getDisplayedItemStack().orElse(ItemStack.EMPTY):ItemStack.EMPTY;
            double speed=dev.recursivecraft.content.SmeltingHeat.bonus(shown,Minecraft.getInstance().level);
            String text=row.tier()==6&&speed<=0?"未识别":String.format(java.util.Locale.ROOT,"+%.2f",speed);
            g.drawString(font,text,146,25+i*21,0xff404040,false);
        }
        g.drawString(font,"熔炉加成 = 200 / 实际单次耗时",6,157,0xff404040,false);
        g.drawString(font,"总速度 = 基础 1 + 单格热源加成",6,173,0xff404040,false);
        g.drawString(font,"燃料从网络扣取；电力 20 FE / 进度",6,187,0xff606060,false);
    }
    static Summary summary(){
        var groups=new TreeMap<Integer,List<ItemStack>>(java.util.Comparator.reverseOrder());
        for(var item:BuiltInRegistries.ITEM){
            var stack=item.getDefaultInstance();
            int tier=dev.recursivecraft.content.SmeltingHeat.tier(stack);
            if(tier>0)groups.computeIfAbsent(tier,ignored->new ArrayList<>()).add(stack);
        }
        return new Summary(groups.entrySet().stream().map(e->new Row(e.getKey(),List.copyOf(e.getValue()))).toList());
    }
}
