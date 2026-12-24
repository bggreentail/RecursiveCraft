package dev.recursivecraft.client.integration.jei;

import com.mojang.blaze3d.platform.InputConstants;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.client.RecursiveCraftClient;
import mezz.jei.api.gui.IRecipeLayoutDrawable;
import mezz.jei.api.gui.builder.ITooltipBuilder;
import mezz.jei.api.gui.buttons.IButtonState;
import mezz.jei.api.gui.buttons.IIconButtonController;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.inputs.IJeiUserInput;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

final class JeiPlanButtonController<T> implements IIconButtonController {
    private final IRecipeLayoutDrawable<T> layout;
    private final IDrawable icon;
    private Selection displayedSelection;

    private JeiPlanButtonController(IRecipeLayoutDrawable<T> layout, IDrawable icon) {
        this.layout = layout;
        this.icon = icon;
    }

    static <T> IIconButtonController create(IRecipeLayoutDrawable<T> layout, IDrawable icon) {
        return new JeiPlanButtonController<>(layout, icon);
    }

    @Override
    public boolean onPress(IJeiUserInput input) {
        if (!RecipeEditorJeiBridge.currentRecipe(layout.getRecipe())) return false;
        if (input.getKey().getType() != InputConstants.Type.MOUSE || input.getKey().getValue() != 0) return false;
        if ((input.getModifiers() & org.lwjgl.glfw.GLFW.GLFW_MOD_SHIFT) != 0) {
            String editable = editableId();
            if (editable != null) { if (!input.isSimulate()) dev.recursivecraft.client.RecipeEditorClient.open(editable); return true; }
        }
        if (layout.getRecipeCategory().getRecipeType().equals(MimeticUpgradeJeiCategory.TYPE)
                || layout.getRecipeCategory().getRecipeType().equals(LinkerUpgradeJeiCategory.TYPE)) {
            if (!input.isSimulate()) {
                var goals=JeiUpgradeSelection.goals(layout.getRecipeCategory().getRecipeType().equals(MimeticUpgradeJeiCategory.TYPE));
                if (!goals.isEmpty()) RecursiveCraftClient.planJeiSelection(goals);
            }
            return true;
        }
        Selection selection = displayedSelection != null ? displayedSelection : selection();
        if (selection == null) return false;
        if (!input.isSimulate()) {
            long requestId = RecursiveCraftClient.beginPlanSwitch(selection.target(), selection.count(), selection.preview());
            PacketDistributor.sendToServer(new CraftlinePayloads.PlanFromJei(
                    selection.target(), selection.recipe(), selection.fallbackRecipe(), selection.count(), requestId));
        }
        return true;
    }

    private String editableId() {
        Object recipe = layout.getRecipe();
        if (recipe instanceof LinkerUpgradeJeiCategory.Display page) return dev.recursivecraft.runtime.UpgradePlanning.recipeId(page.entries().getFirst().upgrade()).toString();
        if (recipe instanceof MimeticUpgradeJeiCategory.Display page) return dev.recursivecraft.runtime.MimeticUpgradePlanning.recipeId(page.entries().getFirst().upgrade()).toString();
        ResourceLocation id = layout.getRecipeCategory().getRegistryName(layout.getRecipe());
        if (id == null && recipe instanceof net.minecraft.world.item.crafting.RecipeHolder<?> holder) id = holder.id();
        if (id == null) id = nativeRecipeId(recipe);
        return id != null && dev.recursivecraft.recipe.WorldRecipeService.owns(id.toString()) ? id.toString() : null;
    }

    @Override
    public void getTooltips(ITooltipBuilder tooltip) {
        if (editableId() != null) tooltip.add(Component.literal("Shift + 点击：编辑世界配方（管理员）"));
        if(layout.getRecipeCategory().getRecipeType().equals(MimeticUpgradeJeiCategory.TYPE)
                || layout.getRecipeCategory().getRecipeType().equals(LinkerUpgradeJeiCategory.TYPE)) {
            tooltip.add(Component.literal("统合合成（已选 "+JeiUpgradeSelection.count(layout.getRecipeCategory().getRecipeType().equals(MimeticUpgradeJeiCategory.TYPE))+"）"));
            tooltip.add(Component.literal("多选统合合成；选择高等级自动补齐前置等级"));
            return;
        }
        tooltip.add(Component.translatable("jei.recursivecraft.plan_button"));
        tooltip.add(Component.translatable("jei.recursivecraft.plan_button_hint"));
    }

    @Override
    public void initState(IButtonState state) {
        state.setIcon(icon);
        updateState(state);
    }

    @Override
    public void updateState(IButtonState state) {
        if (layout.getRecipeCategory().getRecipeType().equals(MimeticUpgradeJeiCategory.TYPE)
                || layout.getRecipeCategory().getRecipeType().equals(LinkerUpgradeJeiCategory.TYPE)) {
            state.setVisible(true);
            state.setActive(editableId() != null || !JeiUpgradeSelection.goals(layout.getRecipeCategory().getRecipeType().equals(MimeticUpgradeJeiCategory.TYPE)).isEmpty());
            return;
        }
        displayedSelection = selection();
        boolean valid = displayedSelection != null;
        state.setVisible(valid || editableId() != null);
        state.setActive(valid || editableId() != null);
    }

    private Selection selection() {
        try {
            return captureSelection();
        } catch (RuntimeException invalidDisplay) {
            return null;
        }
    }

    private Selection captureSelection() {
        var bees=ProductiveBeeJeiRecipes.capture(layout);
        if(bees!=null){
            if(bees.isEmpty())return null;
            var bee=bees.getFirst();return new Selection(bee.output(),bee.id(),"",bee.outputCount(),bee);
        }
        if(layout.getRecipeCategory().getRecipeType().equals(LightningGenerationJeiCategory.TYPE))
            return new Selection(LightningGenerationJeiCategory.OUTPUT.wire(),"","",1);
        var enchanter = GuiEnchanterJeiRecipes.capture(layout);
        if (enchanter != null) {
            var displayed = GuiEnchanterJeiRecipes.displayed(layout, enchanter);
            return displayed == null ? null : new Selection(displayed.output(), displayed.id(), "", displayed.outputCount(), displayed);
        }
        var snapshots = JeiCatalystIndex.recipeSnapshotsForLayout(layout);
        if (snapshots.isEmpty()) return null;
        var snapshot = snapshots.getFirst();
        ResourceLocation nativeId = layout.getRecipeCategory().getRegistryName(layout.getRecipe());
        ResourceLocation storageId = dev.recursivecraft.minecraft.SophisticatedStorageRecipeSupport.displayRecipeId(layout.getRecipe());
        if (storageId != null) nativeId = storageId;
        if (nativeId == null && layout.getRecipe() instanceof net.minecraft.world.item.crafting.RecipeHolder<?> holder)
            nativeId = holder.id();
        // AE2LT ritual categories expose the recipe value rather than a RecipeHolder and
        // leave getRegistryName null. Resolve against the synchronized native
        // manager, otherwise the button submits an unbound JEI snapshot id.
        if(nativeId==null)nativeId=nativeRecipeId(layout.getRecipe());
        return new Selection(snapshot.output(), nativeId == null ? "" : nativeId.toString(),
                snapshot.id(), Math.max(1, snapshot.outputCount()), snapshot);
    }

    private static Object recipeSource;
    private static final java.util.Map<Object,ResourceLocation> NATIVE_IDS=new java.util.IdentityHashMap<>();
    private static ResourceLocation nativeRecipeId(Object recipe){
        var editedId = RecipeEditorJeiBridge.nativeId(recipe); if (editedId != null) return editedId;
        var mc=net.minecraft.client.Minecraft.getInstance();if(mc.level==null)return null;
        var recipes=mc.level.getRecipeManager().getOrderedRecipes();
        if(recipeSource!=recipes){recipeSource=recipes;NATIVE_IDS.clear();for(var holder:recipes)NATIVE_IDS.put(holder.value(),holder.id());}
        return NATIVE_IDS.get(recipe);
    }

    private record Selection(String target, String recipe, String fallbackRecipe, long count,
            CraftlinePayloads.ExternalRecipeView preview) {
        Selection(String target, String recipe, String fallbackRecipe, long count) {
            this(target, recipe, fallbackRecipe, count, null);
        }
    }
}
