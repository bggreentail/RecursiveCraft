package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.client.JeiUpgradeUi;
import dev.recursivecraft.content.MimeticToolData;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.runtime.MimeticUpgradePlanning;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.gui.widgets.IRecipeExtrasBuilder;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Multiple upgrades inside the existing JEI category; all item slots remain native JEI slots. */
final class MimeticUpgradeJeiCategory implements IRecipeCategory<MimeticUpgradeJeiCategory.Display> {
    static final RecipeType<Display> TYPE=RecipeType.create(RecursiveCraftMod.MOD_ID,"mimetic_tool_upgrade",Display.class);
    private final IDrawable icon;
    private final int height;
    MimeticUpgradeJeiCategory(IGuiHelper gui) {
        icon=gui.createDrawableItemStack(ModContent.MIMETIC_TOOL.get().getDefaultInstance());
        height=JeiUpgradeLayout.pageHeight(JeiUpgradeLayout.PER_PAGE);
    }
    @Override public RecipeType<Display> getRecipeType() {return TYPE;}
    @Override public Component getTitle() {return Component.literal("拟态菌械升级");}
    @Override public IDrawable getIcon() {return icon;}
    @Override public int getWidth() {return JeiUpgradeLayout.WIDTH;}
    @Override public int getHeight() {return height;}

    @Override public void setRecipe(IRecipeLayoutBuilder builder,Display recipe,IFocusGroup focuses) {
        for(int index=0;index<recipe.entries().size();index++) {
            var entry=recipe.entries().get(index);
            for(int i=0;i<entry.inputs().size();i++) {
                var slot=JeiUpgradeLayout.input(index,i);
                builder.addInputSlot(slot.x(),slot.y()).setStandardSlotBackground().addItemStacks(entry.inputs().get(i));
            }
            var slot=JeiUpgradeLayout.output(index);
            builder.addOutputSlot(slot.x(),slot.y()).setOutputSlotBackground().addItemStack(entry.output());
        }
    }

    @Override public void createRecipeExtras(IRecipeExtrasBuilder builder,Display recipe,IFocusGroup focuses) {
        for(int index=0;index<recipe.entries().size();index++) {
            var upgrade=recipe.entries().get(index).upgrade();
            builder.addInputHandler(new JeiUpgradeInput(index,simulate->JeiUpgradeSelection.toggle(upgrade,simulate)));
        }
    }

    @Override public void draw(Display recipe,IRecipeSlotsView slots,GuiGraphics g,double mouseX,double mouseY) {
        var font=Minecraft.getInstance().font;
        g.drawString(font,recipe.title(),4,4,0xFF343747,false);
        String count="已选 "+JeiUpgradeSelection.count(true);
        g.drawString(font,count,getWidth()-font.width(count)-4,4,0xFF656B80,false);
        for(int index=0;index<recipe.entries().size();index++) {
            var entry=recipe.entries().get(index);
            var card=JeiUpgradeLayout.card(index);
            JeiUpgradeUi.card(g,card.x(),card.y(),card.width(),card.height(),entry.upgrade().title,
                    JeiUpgradeSelection.installed(entry.upgrade()),JeiUpgradeSelection.selected(entry.upgrade()),
                    JeiUpgradeLayout.header(index).contains(mouseX,mouseY));
        }
    }

    @Override public void getTooltip(ITooltipBuilder tooltip,Display recipe,IRecipeSlotsView slots,double mouseX,double mouseY) {
        for(int index=0;index<recipe.entries().size();index++) {
            if(!JeiUpgradeLayout.header(index).contains(mouseX,mouseY)) continue;
            var entry=recipe.entries().get(index);
            tooltip.add(Component.literal(entry.upgrade().title));
            tooltip.add(Component.translatable("jei.recursivecraft.mimetic_upgrade.effect."+entry.upgrade().id()));
            tooltip.add(Component.literal(JeiUpgradeSelection.installed(entry.upgrade())?"已安装":"勾选后点击 JEI 规划按钮统合合成"));
            if(entry.upgrade().chainStage>1) tooltip.add(Component.literal("自动补齐尚未安装的前置等级"));
        }
    }

    static List<Display> displays() {
        List<Entry> entries=new ArrayList<>();
        for(var upgrade:MimeticToolData.Upgrade.values()) {
            
            var snapshot = MimeticUpgradePlanning.snapshot(upgrade);
            if (snapshot == null) continue;
            var inputs = snapshot.ingredients().stream().map(material -> material.alternatives().stream().map(value -> new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(value.id()), (int)material.amount())).toList()).toList();
            var custom = dev.recursivecraft.recipe.WorldRecipeService.upgrade(MimeticUpgradePlanning.recipeId(upgrade).toString());
            var positions = custom == null ? java.util.stream.IntStream.range(0, inputs.size()).boxed().toList()
                    : custom.materials().stream().map(dev.recursivecraft.recipe.EditableUpgradeRecipe.Material::slot).toList();
            inputs = JeiUpgradeLayout.materialSlots(inputs, positions);
            entries.add(new Entry(upgrade,inputs,ModContent.VIRTUAL_MIMETIC_UPGRADES.get(upgrade).get().getDefaultInstance()));
        }
        List<Display> result=new ArrayList<>();
        var basic=entries.stream().filter(entry->entry.upgrade().chainStage==0).toList();
        var chain=entries.stream().filter(entry->entry.upgrade().chainStage>0).toList();
        for (var page : JeiUpgradeLayout.pages(basic)) result.add(new Display("基础升级",page));
        for (var page : JeiUpgradeLayout.pages(chain)) result.add(new Display("连锁攻击",page));
        return List.copyOf(result);
    }

    record Display(String title,List<Entry> entries) {
        Display {entries=List.copyOf(entries);if(entries.isEmpty()||entries.size()>JeiUpgradeLayout.PER_PAGE) throw new IllegalArgumentException("Invalid JEI upgrade page");}
    }
    record Entry(MimeticToolData.Upgrade upgrade,List<List<ItemStack>> inputs,ItemStack output) {
        Entry {inputs=List.copyOf(inputs);output=output.copy();}
    }
}
