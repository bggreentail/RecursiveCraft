package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.MimeticToolData;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Permanent, item-owned unlocks using the terminal's virtual upgrade order pipeline. */
public final class MimeticUpgradePlanning {
    private MimeticUpgradePlanning() { }
    public static MimeticToolData.Upgrade upgrade(CraftResource target) {
        if (target == null || target.kind() != CraftResource.Kind.ITEM) return null;
        for (var entry : ModContent.VIRTUAL_MIMETIC_UPGRADES.entrySet())
            if (target.id().equals(BuiltInRegistries.ITEM.getKey(entry.getValue().get()))) return entry.getKey();
        return null;
    }
    public static CraftResource output(MimeticToolData.Upgrade upgrade) {
        return CraftResource.item(ModContent.VIRTUAL_MIMETIC_UPGRADES.get(upgrade).get().getDefaultInstance());
    }
    public static ResourceLocation recipeId(MimeticToolData.Upgrade upgrade) {
        return ResourceLocation.fromNamespaceAndPath("recursivecraft", "virtual_mimetic_upgrade/" + upgrade.id());
    }
    public static List<List<Item>> ingredients(MimeticToolData.Upgrade upgrade) {
        var custom = dev.recursivecraft.recipe.WorldRecipeService.upgrade(recipeId(upgrade).toString());
        if (dev.recursivecraft.recipe.WorldRecipeService.disabled(recipeId(upgrade).toString())) return List.of();
        return custom == null ? defaultIngredients(upgrade) : custom.materials().stream().map(dev.recursivecraft.recipe.EditableUpgradeRecipe.Material::items).toList();
    }
    public static List<List<Item>> defaultIngredients(MimeticToolData.Upgrade upgrade) {
        var packaged = dev.recursivecraft.recipe.BuiltinUpgradeRecipes.get(recipeId(upgrade).toString());
        if (packaged != null) return packaged.materials().stream().map(dev.recursivecraft.recipe.EditableUpgradeRecipe.Material::items).toList();
        return switch (upgrade) {
            case GROWTH -> List.of(List.of(ModContent.MOSS_CRYSTAL.get()), List.of(Items.CHEST), List.of(Items.COPPER_BLOCK));
            case CARE -> List.of(List.of(ModContent.MOSS_CRYSTAL.get()), List.of(Items.ANVIL), List.of(Items.NETHER_STAR));
            case SYNTHESIS -> List.of(List.of(ModContent.MOSS_CRYSTAL.get()), List.of(Items.NETHERITE_PICKAXE), List.of(Items.DIAMOND_AXE));
            case PRESERVATION -> List.of(List.of(ModContent.MOSS_CRYSTAL.get()), List.of(Items.NETHERITE_BLOCK), List.of(Items.END_CRYSTAL), List.of(Items.NETHER_STAR));
            case CHAIN_ONE -> List.of(List.of(ModContent.MOSS_CRYSTAL.get()), List.of(Items.DIAMOND_SWORD), List.of(Items.AMETHYST_SHARD));
            case CHAIN_TWO -> List.of(List.of(ModContent.MOSS_CRYSTAL.get()), List.of(Items.NETHERITE_SWORD), List.of(Items.ECHO_SHARD));
            case CHAIN_THREE -> List.of(List.of(ModContent.MOSS_CRYSTAL.get()), List.of(Items.NETHER_STAR), List.of(Items.END_CRYSTAL));
            case CHAIN_FOUR -> List.of(List.of(ModContent.MOSS_CRYSTAL.get()), List.of(Items.NETHERITE_BLOCK), List.of(Items.DRAGON_BREATH), List.of(Items.NETHER_STAR));
            case TRAVEL -> TravelUpgradeRecipePolicy.materials(MimeticTravel.nativeAvailable()).stream()
                    .map(id -> List.of(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)))).toList();
        };
    }
    public static ExternalRecipeSnapshot snapshot(MimeticToolData.Upgrade upgrade) {
        if (upgrade == null) return null;
        var slots = ingredients(upgrade);
        if (slots.isEmpty() || slots.stream().anyMatch(List::isEmpty)) return null;
        var inputs = new ArrayList<ExternalRecipeSnapshot.Ingredient>();
        var custom = dev.recursivecraft.recipe.WorldRecipeService.upgrade(recipeId(upgrade).toString());
        for (int i = 0; i < slots.size(); i++) inputs.add(new ExternalRecipeSnapshot.Ingredient(
                slots.get(i).stream().map(item -> CraftResource.item(item.getDefaultInstance())).toList(), custom == null ? 1 : custom.materials().get(i).count()));
        return new ExternalRecipeSnapshot(recipeId(upgrade), UpgradePlanning.FAMILY, output(upgrade), 1, inputs);
    }
    public static ExternalRecipeSnapshot snapshot(ResourceLocation id, CraftResource target) {
        var upgrade = upgrade(target);
        return upgrade != null && recipeId(upgrade).equals(id) ? snapshot(upgrade) : null;
    }
    /** Planning may select a later stage; execution still requires its predecessor. */
    public static boolean plannable(ServerPlayer player, GlobalPos anchor, MimeticToolData.Upgrade upgrade) {
        return planningHosts(player, upgrade).size() == 1 && NetworkLinkerAccess.all(player).stream().anyMatch(handle ->
                AeNetworkLink.read(handle.stack()).filter(pos -> AeNetworkLink.same(pos, anchor)).isPresent());
    }
    private static List<ItemStack> planningHosts(ServerPlayer player, MimeticToolData.Upgrade upgrade) {
        List<ItemStack> hosts = new ArrayList<>();
        for (int i=0;i<player.getInventory().getContainerSize();i++) {
            ItemStack stack=player.getInventory().getItem(i);
            if (stack.is(ModContent.MIMETIC_TOOL.get()) && !MimeticToolData.load(stack, player.registryAccess()).has(upgrade)) hosts.add(stack);
        }
        return hosts;
    }
    public static ExternalRecipeSnapshot planningSnapshot(ServerPlayer player, MimeticToolData.Upgrade upgrade) {
        var recipe=snapshot(upgrade);
        if (recipe == null) return null;
        if (upgrade.chainStage <= 1) return recipe;
        var hosts=planningHosts(player,upgrade);
        if (hosts.size()!=1) return null;
        var previous=java.util.Arrays.stream(MimeticToolData.Upgrade.values())
                .filter(value->value.chainStage==upgrade.chainStage-1).findFirst().orElseThrow();
        if (MimeticToolData.load(hosts.getFirst(),player.registryAccess()).has(previous)) return recipe;
        var inputs=new ArrayList<>(recipe.ingredients());
        inputs.add(new ExternalRecipeSnapshot.Ingredient(List.of(output(previous)),1));
        return new ExternalRecipeSnapshot(recipe.id(),recipe.family(),recipe.output(),recipe.outputCount(),inputs);
    }
    private static List<ItemStack> candidates(ServerPlayer player, MimeticToolData.Upgrade upgrade) {
        List<ItemStack> found = new ArrayList<>();
        for (ItemStack stack : player.getInventory().items)
            if (stack.is(ModContent.MIMETIC_TOOL.get()) && MimeticToolData.load(stack, player.registryAccess()).canUnlock(upgrade)) found.add(stack);
        for (ItemStack stack : player.getInventory().offhand)
            if (stack.is(ModContent.MIMETIC_TOOL.get()) && MimeticToolData.load(stack, player.registryAccess()).canUnlock(upgrade)) found.add(stack);
        return found;
    }
    public static boolean eligible(ServerPlayer player, GlobalPos anchor, MimeticToolData.Upgrade upgrade) {
        return candidates(player, upgrade).size() == 1 && NetworkLinkerAccess.all(player).stream().anyMatch(handle ->
                AeNetworkLink.read(handle.stack()).filter(pos -> AeNetworkLink.same(pos, anchor)).isPresent());
    }
    public static String execute(ServerPlayer player, IGrid grid, GlobalPos anchor,
            MimeticToolData.Upgrade upgrade, List<CraftResource> preferred) {
        if (upgrade == null || !eligible(player, anchor, upgrade)) return "order.recursivecraft.mimetic_tool_required";
        ItemStack host = candidates(player, upgrade).getFirst();
        var recipe = snapshot(upgrade);
        if (recipe == null) return "order.recursivecraft.recipe_unavailable";
        Map<AEItemKey, Long> stock = new LinkedHashMap<>(AeStorageAccess.snapshotItemKeys(grid));
        Map<AEItemKey, Long> take = new LinkedHashMap<>();
        for (int i = 0; i < recipe.ingredients().size(); i++) {
            var ingredient = recipe.ingredients().get(i);
            CraftResource chosen = i < preferred.size() ? preferred.get(i) : null;
            AEItemKey key = stock.entrySet().stream().filter(entry -> entry.getValue() >= ingredient.amount())
                    .map(Map.Entry::getKey)
                    .filter(candidate -> ingredient.alternatives().stream().anyMatch(value ->
                            value.kind() == CraftResource.Kind.ITEM && value.id().equals(BuiltInRegistries.ITEM.getKey(candidate.getItem()))))
                    .filter(candidate -> chosen == null || chosen.id().equals(BuiltInRegistries.ITEM.getKey(candidate.getItem())))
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
        MimeticToolData data = MimeticToolData.load(host, player.registryAccess());
        data.upgrades |= upgrade.bit();
        data.enabledUpgrades |= upgrade.bit();
        MimeticToolRuntime.saveAndRefresh(player, host, data);
        player.getInventory().setChanged(); player.containerMenu.broadcastChanges();
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new dev.recursivecraft.network.MimeticToolPayloads.State(host.copy()));
        return "";
    }
}
