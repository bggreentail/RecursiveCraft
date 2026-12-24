package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.content.ToolBagData;
import dev.recursivecraft.content.ToolManagementData;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Server-owned virtual recipes. Their output is a planning token, never a physical item. */
public final class UpgradePlanning {
    public static final String FAMILY = "recursivecraft:upgrade";
    private UpgradePlanning() { }

    public static NetworkLinkerUpgradeData.Upgrade upgrade(CraftResource target) {
        if (target == null || target.kind() != CraftResource.Kind.ITEM) return null;
        for (var entry : ModContent.VIRTUAL_UPGRADES.entrySet())
            if (target.id().equals(BuiltInRegistries.ITEM.getKey(entry.getValue().get()))) return entry.getKey();
        return null;
    }

    public static CraftResource output(NetworkLinkerUpgradeData.Upgrade upgrade) {
        return CraftResource.item(ModContent.VIRTUAL_UPGRADES.get(upgrade).get().getDefaultInstance());
    }

    public static ResourceLocation recipeId(NetworkLinkerUpgradeData.Upgrade upgrade) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", "virtual_upgrade/" + upgrade.id());
    }

    /** Resolve the entire catalog recipe; a missing required slot disables it, never reduces its cost. */
    public static List<List<Item>> ingredients(NetworkLinkerUpgradeData.Upgrade upgrade) {
        var custom = dev.recursivecraft.recipe.WorldRecipeService.upgrade(recipeId(upgrade).toString());
        if (dev.recursivecraft.recipe.WorldRecipeService.disabled(recipeId(upgrade).toString())) return List.of();
        return custom == null ? defaultIngredients(upgrade) : custom.materials().stream().map(dev.recursivecraft.recipe.EditableUpgradeRecipe.Material::items).toList();
    }

    public static List<List<Item>> defaultIngredients(NetworkLinkerUpgradeData.Upgrade upgrade) {
        var packaged = dev.recursivecraft.recipe.BuiltinUpgradeRecipes.get(recipeId(upgrade).toString());
        if (packaged != null) return packaged.materials().stream().map(dev.recursivecraft.recipe.EditableUpgradeRecipe.Material::items).toList();
        return TerminalUpgradeRecipes.resolve(upgrade, id -> {
            ResourceLocation key = ResourceLocation.parse(id);
            return BuiltInRegistries.ITEM.containsKey(key) ? BuiltInRegistries.ITEM.get(key) : null;
        });
    }

    public static ExternalRecipeSnapshot snapshot(NetworkLinkerUpgradeData.Upgrade upgrade) {
        if (upgrade == null || !upgrade.available()) return null;
        var slots = ingredients(upgrade);
        if (slots.isEmpty() || slots.stream().anyMatch(List::isEmpty)) return null;
        var inputs = new ArrayList<ExternalRecipeSnapshot.Ingredient>();
        var custom = dev.recursivecraft.recipe.WorldRecipeService.upgrade(recipeId(upgrade).toString());
        for (int i = 0; i < slots.size(); i++) inputs.add(new ExternalRecipeSnapshot.Ingredient(
                slots.get(i).stream().map(item -> CraftResource.item(item.getDefaultInstance())).toList(), custom == null ? 1 : custom.materials().get(i).count()));
        return new ExternalRecipeSnapshot(recipeId(upgrade), FAMILY, output(upgrade), 1, inputs);
    }

    public static ExternalRecipeSnapshot snapshot(ResourceLocation id, CraftResource target) {
        var upgrade = upgrade(target);
        if (upgrade != null && recipeId(upgrade).equals(id)) return snapshot(upgrade);
        return MimeticUpgradePlanning.snapshot(id, target);
    }

    public static boolean eligible(ServerPlayer player, GlobalPos anchor, NetworkLinkerUpgradeData.Upgrade upgrade) {
        return NetworkLinkerAccess.all(player).stream().anyMatch(handle ->
                AeNetworkLink.read(handle.stack()).filter(value -> AeNetworkLink.same(value, anchor)).isPresent()
                && !NetworkLinkerUpgradeRuntime.get(player, handle.stack()).has(upgrade));
    }

    public static String execute(ServerPlayer player, IGrid grid, GlobalPos anchor,
            NetworkLinkerUpgradeData.Upgrade upgrade, List<CraftResource> preferred) {
        ExternalRecipeSnapshot recipe = snapshot(upgrade);
        if (recipe == null) return "order.recursivecraft.recipe_unavailable";
        var handle = NetworkLinkerAccess.all(player).stream().filter(value ->
                AeNetworkLink.read(value.stack()).filter(pos -> AeNetworkLink.same(pos, anchor)).isPresent()
                && !NetworkLinkerUpgradeRuntime.get(player, value.stack()).has(upgrade)).findFirst().orElse(null);
        if (handle == null) return "order.recursivecraft.upgrade_linker_required";
        Map<AEItemKey, Long> stock = new LinkedHashMap<>(AeStorageAccess.snapshotItemKeys(grid));
        Map<AEItemKey, Long> take = new LinkedHashMap<>();
        for (int i = 0; i < recipe.ingredients().size(); i++) {
            var ingredient = recipe.ingredients().get(i);
            CraftResource chosen = i < preferred.size() ? preferred.get(i) : null;
            AEItemKey key = stock.entrySet().stream().filter(entry -> entry.getValue() >= ingredient.amount())
                    .map(Map.Entry::getKey)
                    .filter(candidate -> ingredient.alternatives().stream().anyMatch(value ->
                            value.kind() == CraftResource.Kind.ITEM && value.id().equals(
                                    BuiltInRegistries.ITEM.getKey(candidate.getItem()))))
                    .filter(candidate -> chosen == null || chosen.id().equals(
                            BuiltInRegistries.ITEM.getKey(candidate.getItem())))
                    .findFirst().orElse(null);
            if (key == null) return "order.recursivecraft.waiting_inputs";
            stock.put(key, stock.get(key) - ingredient.amount());
            take.merge(key, ingredient.amount(), Long::sum);
        }
        for (var entry : take.entrySet())
            if (AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), true, player) < entry.getValue())
                return "order.recursivecraft.waiting_inputs";
        Map<AEItemKey, Long> withdrawn = new LinkedHashMap<>();
        for (var entry : take.entrySet()) {
            long amount = AeStorageAccess.extract(grid, entry.getKey(), entry.getValue(), false, player);
            if (amount > 0) withdrawn.put(entry.getKey(), amount);
            if (amount != entry.getValue()) {
                withdrawn.forEach((key, count) -> MachineRefunds.giveBack(player, grid, anchor, key, count));
                return "order.recursivecraft.waiting_inputs";
            }
        }
        var data = NetworkLinkerUpgradeRuntime.get(player, handle.stack());
        if (upgrade == NetworkLinkerUpgradeData.Upgrade.TOOLS)
            withdrawn.keySet().stream().filter(key -> key.getItem() == ModContent.TOOL_BAG.get())
                    .findFirst().ifPresent(key -> ToolManagementData.migrate(
                            ToolBagData.load(key.toStack(), player.registryAccess()))
                            .save(handle.stack(), player.registryAccess()));
        data.install(upgrade);
        NetworkLinkerUpgradeRuntime.save(player, handle, data);
        return "";
    }
}
