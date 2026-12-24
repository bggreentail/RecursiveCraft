package dev.recursivecraft.client;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEItemKey;
import appeng.util.prioritylist.IPartitionList;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.integration.ae2.ExperienceFluidCompat;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;

/** Client-local upgrade filtering must not serialize registry-backed item components. */
public final class UpgradeInventoryPartition implements IPartitionList {
    private final String page;
    private final Map<AEKey, Boolean> accepted = new HashMap<>();
    public UpgradeInventoryPartition(String page) { this.page = page; }
    @Override public boolean isListed(AEKey key) { return page.equals("acceleration")?accepts(key):accepted.computeIfAbsent(key, this::accepts); }

    private boolean accepts(AEKey key) {
        if(page.equals("power"))return dev.recursivecraft.integration.ae2.AeFeFuelBridge.isFE(key)||key instanceof AEItemKey item&&!(item.getItem() instanceof dev.recursivecraft.content.NetworkLinkerItem)&&(item.getReadOnlyStack().getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.ITEM)!=null||item.getItem() instanceof appeng.api.implementations.items.IAEItemPowerStorage);
        if(page.equals("tools") || page.equals("detector") || page.equals("replenishment"))return true;
        if(page.equals("acceleration"))return dev.recursivecraft.client.AccelerationUpgradeClient.isTime(key)||dev.recursivecraft.client.AccelerationUpgradeClient.isFluid(key);
        if (page.equals("fluid")) return !(key instanceof AEItemKey) && AeStorageAccess.resource(key) != null;
        if (page.equals("experience")) return key instanceof appeng.api.stacks.AEFluidKey fluid
                && ExperienceFluidCompat.isExperience(fluid.getFluid());
        if(page.equals("smelting") && (dev.recursivecraft.integration.ae2.AeFeFuelBridge.isFE(key)
                || key instanceof appeng.api.stacks.AEFluidKey fluid && fluid.getFluid()==net.minecraft.world.level.material.Fluids.LAVA))return true;
        if (!(key instanceof AEItemKey item)) return false;
        Minecraft minecraft = Minecraft.getInstance();
        // Filtering is local: keep the actual components without an NBT/registry round trip.
        ItemStack stack = item.getReadOnlyStack().copy();
        if (page.equals("feeding")) return stack.has(DataComponents.FOOD);
        if (page.equals("magnet")) return true;
        if (page.equals("lighting")) return dev.recursivecraft.runtime.TerminalLightingService.isLight(stack);
        if (page.equals("smelting")) return dev.recursivecraft.content.SmeltingHeat.tier(stack) > 0
                || dev.recursivecraft.runtime.SmeltingFuelService.accepts(stack) || minecraft.level != null
                && minecraft.level.getRecipeManager().getRecipeFor(
                RecipeType.SMELTING, new SingleRecipeInput(stack), minecraft.level).isPresent();
        if (page.equals("stonecutting")) return minecraft.level != null
                && minecraft.level.getRecipeManager().getRecipeFor(
                RecipeType.STONECUTTING, new SingleRecipeInput(stack), minecraft.level).isPresent();
        if (page.equals("smithing")) return minecraft.level != null
                && minecraft.level.getRecipeManager().getAllRecipesFor(RecipeType.SMITHING).stream()
                .flatMap(recipe -> recipe.value().getIngredients().stream()).anyMatch(i -> i.test(stack));
        if (page.equals("anvil")) {
            if (stack.isDamageableItem() || stack.is(net.minecraft.world.item.Items.ENCHANTED_BOOK)
                    || stack.has(DataComponents.ENCHANTMENTS)
                    || stack.has(DataComponents.STORED_ENCHANTMENTS)) return true;
            String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            return path.contains("ingot") || path.contains("gem") || path.contains("diamond")
                    || path.contains("netherite") || path.contains("repair");
        }
        return false;
    }

    @Override public boolean isEmpty() { return false; }
    @Override public Iterable<AEKey> getItems() { return java.util.List.of(); }
}
