package dev.recursivecraft.client.integration.jei;

import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.client.JeiUpgradeUi;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.runtime.UpgradePlanning;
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
final class LinkerUpgradeJeiCategory implements IRecipeCategory<LinkerUpgradeJeiCategory.Display> {
    static final RecipeType<Display> TYPE=RecipeType.create(RecursiveCraftMod.MOD_ID,"network_linker_upgrade",Display.class);
    private final IDrawable icon;
    private final int height;
    LinkerUpgradeJeiCategory(IGuiHelper gui) {icon=gui.createDrawableItemStack(ModContent.NETWORK_LINKER.get().getDefaultInstance());height=JeiUpgradeLayout.pageHeight(JeiUpgradeLayout.PER_PAGE);}
    @Override public RecipeType<Display> getRecipeType() {return TYPE;}
    @Override public Component getTitle() {return Component.translatable("jei.recursivecraft.network_linker_upgrade");}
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
        String count="已选 "+JeiUpgradeSelection.count(false);
        g.drawString(font,count,getWidth()-font.width(count)-4,4,0xFF656B80,false);
        for(int index=0;index<recipe.entries().size();index++) {
            var entry=recipe.entries().get(index);
            var card=JeiUpgradeLayout.card(index);
            JeiUpgradeUi.card(g,card.x(),card.y(),card.width(),card.height(),Component.translatable("gui.recursivecraft.linker_upgrade."+entry.upgrade().id()).getString(),
                    JeiUpgradeSelection.installed(entry.upgrade()),JeiUpgradeSelection.selected(entry.upgrade()),
                    JeiUpgradeLayout.header(index).contains(mouseX,mouseY));
        }
    }

    @Override public void getTooltip(ITooltipBuilder tooltip,Display recipe,IRecipeSlotsView slots,double mouseX,double mouseY) {
        for(int index=0;index<recipe.entries().size();index++) {
            if(!JeiUpgradeLayout.header(index).contains(mouseX,mouseY)) continue;
            var entry=recipe.entries().get(index);
            tooltip.add(Component.literal(Component.translatable("gui.recursivecraft.linker_upgrade."+entry.upgrade().id()).getString()));
            tooltip.add(Component.translatable("jei.recursivecraft.upgrade.effect."+entry.upgrade().id()));
            tooltip.add(Component.literal(JeiUpgradeSelection.installed(entry.upgrade())?"已安装":"勾选后点击 JEI 规划按钮统合合成"));
            
        }
    }

    static List<Display> displays() {
        List<Entry> entries=new ArrayList<>();
        for(var upgrade:NetworkLinkerUpgradeData.Upgrade.values()) {
            if(UpgradePlanning.snapshot(upgrade)==null) continue;
            var snapshot = UpgradePlanning.snapshot(upgrade);
            if (snapshot == null) continue;
            var inputs = snapshot.ingredients().stream().map(material -> material.alternatives().stream().map(value -> new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(value.id()), (int)material.amount())).toList()).toList();
            var custom = dev.recursivecraft.recipe.WorldRecipeService.upgrade(UpgradePlanning.recipeId(upgrade).toString());
            var positions = custom == null ? java.util.stream.IntStream.range(0, inputs.size()).boxed().toList()
                    : custom.materials().stream().map(dev.recursivecraft.recipe.EditableUpgradeRecipe.Material::slot).toList();
            inputs = JeiUpgradeLayout.materialSlots(inputs, positions);
            entries.add(new Entry(upgrade,inputs,ModContent.VIRTUAL_UPGRADES.get(upgrade).get().getDefaultInstance()));
        }
        List<Display> result=new ArrayList<>();
        for(var page:JeiUpgradeLayout.pages(entries)) result.add(new Display("连接器升级",page));
        return List.copyOf(result);
    }

    record Display(String title,List<Entry> entries) {
        Display {entries=List.copyOf(entries);if(entries.isEmpty()||entries.size()>JeiUpgradeLayout.PER_PAGE) throw new IllegalArgumentException("Invalid JEI upgrade page");}
    }
    record Entry(NetworkLinkerUpgradeData.Upgrade upgrade,List<List<ItemStack>> inputs,ItemStack output) {
        Entry {inputs=List.copyOf(inputs);output=output.copy();}
    }
}
