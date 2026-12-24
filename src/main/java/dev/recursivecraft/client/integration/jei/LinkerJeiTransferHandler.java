package dev.recursivecraft.client.integration.jei;

import appeng.api.implementations.menuobjects.ItemMenuHost;
import appeng.menu.me.common.MEStorageMenu;
import dev.recursivecraft.client.NetworkLinkerUpgradeClient;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.content.ToolBagData;
import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import java.util.List;
import java.util.Optional;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandlerHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/** JEI's transfer arrow follows the displayed alternatives into an installed portable workstation. */
final class LinkerJeiTransferHandler<R> implements IRecipeTransferHandler<MEStorageMenu, R> {
    private final RecipeType<R> type;
    private final NetworkLinkerUpgradeData.Upgrade upgrade;
    private final IRecipeTransferHandlerHelper helper;

    LinkerJeiTransferHandler(RecipeType<R> type, NetworkLinkerUpgradeData.Upgrade upgrade,
                             IRecipeTransferHandlerHelper helper) {
        this.type = type;
        this.upgrade = upgrade;
        this.helper = helper;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Override public Class<? extends MEStorageMenu> getContainerClass() { return (Class) MEStorageMenu.class; }
    @Override public Optional<MenuType<MEStorageMenu>> getMenuType() { return Optional.empty(); }
    @Override public RecipeType<R> getRecipeType() { return type; }

    @Override public IRecipeTransferError transferRecipe(MEStorageMenu menu, R recipe,
                                                          IRecipeSlotsView slots, Player player,
                                                          boolean maxTransfer, boolean doTransfer) {
        ItemStack linker = linker(menu);
        if (linker.isEmpty() || !NetworkLinkerUpgradeData.load(linker).has(upgrade)) {
            return helper.createUserErrorWithTooltip(Component.translatable(
                    "jei.recursivecraft.linker_upgrade_required",
                    Component.translatable("gui.recursivecraft.linker_upgrade." + upgrade.id())));
        }
        List<ItemStack> inputStacks = slots.getSlotViews(RecipeIngredientRole.INPUT).stream()
                .map(slot -> slot.getDisplayedItemStack().orElse(ItemStack.EMPTY))
                .filter(stack -> !stack.isEmpty())
                .map(stack -> stack.copyWithCount(1)).limit(8).toList();
        if (!doTransfer) return null;
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.JeiFill(upgrade.id(), inputStacks,
                slots.getSlotViews(RecipeIngredientRole.OUTPUT).stream().map(slot->slot.getDisplayedItemStack().orElse(ItemStack.EMPTY)).filter(stack->!stack.isEmpty()).findFirst().orElse(ItemStack.EMPTY)));
        NetworkLinkerUpgradeClient.afterJeiTransfer(upgrade.id());
        return null;
    }

    private static ItemStack linker(MEStorageMenu menu) {
        if (!(menu.getHost() instanceof ItemMenuHost<?> host)) return ItemStack.EMPTY;
        ItemStack stack = host.getItemStack();
        if (stack.is(ModContent.NETWORK_LINKER.get())) return stack;
        if (stack.is(ModContent.TOOL_BAG.get())) {
            ItemStack selected = ToolBagData.selectedShadow(stack);
            if (selected.is(ModContent.NETWORK_LINKER.get())) return selected;
        }
        return ItemStack.EMPTY;
    }
}
