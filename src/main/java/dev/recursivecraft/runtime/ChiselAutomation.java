package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.fml.ModList;

/** Full-block, one-for-one conversions from both installed chiseling mods. */
public final class ChiselAutomation {
    public static final String FAMILY = "recursivecraft:chisel";
    private static final Map<Object, Index> CACHE = new WeakHashMap<>();
    private record Index(Map<ResourceLocation, ExternalRecipeSnapshot> byId,
            Map<CraftResource, List<ExternalRecipeSnapshot>> byOutput) { }
    private ChiselAutomation() { }

    public static boolean unlocked(ServerPlayer player, GlobalPos anchor) {
        return NetworkLinkerAccess.all(player).stream().anyMatch(handle ->
                AeNetworkLink.read(handle.stack()).filter(pos -> AeNetworkLink.same(pos, anchor)).isPresent()
                && NetworkLinkerUpgradeRuntime.get(player, handle.stack()).has(NetworkLinkerUpgradeData.Upgrade.CHISEL));
    }

    public static List<ExternalRecipeSnapshot> recipes(MinecraftServer server) {
        return List.copyOf(index(server).byId().values());
    }

    public static List<ExternalRecipeSnapshot> recipesForOutputs(MinecraftServer server,
            java.util.Set<CraftResource> outputs) {
        var byOutput = index(server).byOutput();
        var result = new ArrayList<ExternalRecipeSnapshot>();
        for (var output : outputs) result.addAll(byOutput.getOrDefault(output, List.of()));
        return List.copyOf(result);
    }

    public static ExternalRecipeSnapshot recipe(MinecraftServer server, ResourceLocation id, CraftResource output) {
        var found = index(server).byId().get(id);
        return found != null && found.output().equals(output) ? found : null;
    }

    private static synchronized Index index(MinecraftServer server) {
        return CACHE.computeIfAbsent(server.getRecipeManager(), ignored -> build(server));
    }

    private static Index build(MinecraftServer server) {
        Map<ResourceLocation, ExternalRecipeSnapshot> result = new LinkedHashMap<>();
        if (ModList.get().isLoaded("chisel")) ChiselGroups.load(result);
        if (ModList.get().isLoaded("rechiseled")) RechiseledGroups.load(server, result);
        Map<CraftResource, List<ExternalRecipeSnapshot>> byOutput = new HashMap<>();
        result.values().forEach(recipe -> byOutput.computeIfAbsent(recipe.output(), ignored ->
                new ArrayList<>()).add(recipe));
        byOutput.replaceAll((ignored, recipes) -> List.copyOf(recipes));
        return new Index(Map.copyOf(result), Map.copyOf(byOutput));
    }

    private static void addGroup(Map<ResourceLocation, ExternalRecipeSnapshot> result,
            String mod, String group, List<Item> candidates) {
        var items = new ArrayList<>(new LinkedHashSet<>(candidates));
        items.removeIf(item -> !(item instanceof BlockItem));
        if (items.size() < 2) return;
        String groupKey = Integer.toUnsignedString(group.hashCode(), 16);
        for (Item output : items) {
            var alternatives = items.stream().filter(input -> input != output)
                    .map(item -> CraftResource.item(item.getDefaultInstance())).toList();
            if (alternatives.isEmpty()) continue;
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(output);
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("recursivecraft",
                    "chisel/" + mod + "/" + groupKey + "/" + itemId.getNamespace() + "/" + itemId.getPath());
            result.put(id, new ExternalRecipeSnapshot(id, FAMILY,
                    CraftResource.item(output.getDefaultInstance()), 1,
                    List.of(new ExternalRecipeSnapshot.Ingredient(alternatives, 1))));
        }
    }

    private static final class ChiselGroups {
        static void load(Map<ResourceLocation, ExternalRecipeSnapshot> into) {
            var groups = com.periut.chisel.block.ChiselGroupLookup.getGroupNameIterator();
            while (groups.hasNext()) {
                String name = groups.next();
                addGroup(into, "chisel", name,
                        com.periut.chisel.block.ChiselGroupLookup.getBlocksInGroup(name));
            }
        }
    }

    private static final class RechiseledGroups {
        static void load(MinecraftServer server, Map<ResourceLocation, ExternalRecipeSnapshot> into) {
            var manager = com.supermartijn642.rechiseled.api.chiseling.ChiselingRecipeManager
                    .get(server.overworld());
            if (manager == null) return;
            for (var recipe : manager.getAllRecipes()) {
                var items = new ArrayList<Item>();
                for (var entry : recipe.entries()) {
                    var shape = com.supermartijn642.rechiseled.api.chiseling.ChiselingBlockShape.BLOCK;
                    var regular = entry.hasRegularItem(shape) ? entry.getRegularItem(shape) : null;
                    var connecting = entry.hasConnectingItem(shape) ? entry.getConnectingItem(shape) : null;
                    if (regular != null && regular.worth() == 1F) items.add(regular.item());
                    if (connecting != null && connecting.worth() == 1F) items.add(connecting.item());
                }
                String group = recipe.entries().isEmpty() ? "" : recipe.entries().getFirst().recipe().toString();
                addGroup(into, "rechiseled", group, items);
            }
        }
    }

    public static String execute(ServerPlayer player, IGrid grid, GlobalPos anchor,
            ResourceLocation id, CraftResource output, List<CraftResource> preferred) {
        if (!unlocked(player, anchor)) return "order.recursivecraft.upgrade_linker_required";
        var recipe = recipe(player.server, id, output);
        if (recipe == null || output.kind() != CraftResource.Kind.ITEM)
            return "order.recursivecraft.recipe_unavailable";
        var outputKey = AEItemKey.of(output.itemStack(player.registryAccess()));
        if (outputKey == null || AeStorageAccess.insert(grid, outputKey, 1, true, player) < 1)
            return "order.recursivecraft.network_full";
        Map<AEItemKey, Long> stock = AeStorageAccess.snapshotItemKeys(grid);
        CraftResource wanted = preferred.isEmpty() ? null : preferred.getFirst();
        AEItemKey input = stock.entrySet().stream().filter(entry -> entry.getValue() > 0)
                .map(Map.Entry::getKey)
                .filter(key -> recipe.ingredients().getFirst().alternatives().stream().anyMatch(value ->
                        value.id().equals(BuiltInRegistries.ITEM.getKey(key.getItem()))))
                .filter(key -> wanted == null || wanted.id().equals(BuiltInRegistries.ITEM.getKey(key.getItem())))
                .findFirst().orElse(null);
        if (input == null || AeStorageAccess.extract(grid, input, 1, false, player) != 1)
            return "order.recursivecraft.waiting_inputs";
        if (AeStorageAccess.insert(grid, outputKey, 1, false, player) != 1) {
            MachineRefunds.giveBack(player, grid, anchor, input, 1);
            return "order.recursivecraft.network_full";
        }
        return "";
    }
}
