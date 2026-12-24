package dev.recursivecraft.recipe;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.content.*;
import dev.recursivecraft.runtime.*;
import dev.recursivecraft.network.RecipeEditorPayloads;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.*;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.util.thread.EffectiveSide;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** World-local override layer. Existing recipe IDs only; never writes into another mod's namespace. */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID)
public final class WorldRecipeService {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public static final int MAX_JSON = 65536, MAX_CATALOG = 1_000_000;
    private static MinecraftServer current;
    private static RecipeManager manager;
    private static Object appliedSource;
    private static final Map<ResourceLocation, RecipeHolder<?>> base = new LinkedHashMap<>();
    private static Map<String, String> inactive = Map.of();
    private static Map<String, JsonObject> overrides = new LinkedHashMap<>();
    private static volatile Map<String, EditableUpgradeRecipe> serverUpgrades = Map.of(), clientUpgrades = Map.of();
    private static volatile Set<String> serverDisabled = Set.of(), clientDisabled = Set.of();
    private static long revision;
    private static boolean writeBlocked;
    private static Map<String, JsonObject> historicalDefaults = new LinkedHashMap<>();
    private WorldRecipeService() { }

    public static boolean owns(String id) {
        var key = ResourceLocation.tryParse(id);
        return key != null && key.getNamespace().equals("recursivecraft");
    }
    public static boolean virtual(String id) { return id.startsWith("recursivecraft:virtual_upgrade/") || id.startsWith("recursivecraft:virtual_mimetic_upgrade/"); }
    /** Effective materials: world edits take precedence over the packaged default definition. */
    public static EditableUpgradeRecipe upgrade(String id) {
        var custom = (EffectiveSide.get().isServer() ? serverUpgrades : clientUpgrades).get(id);
        return custom == null ? BuiltinUpgradeRecipes.get(id) : custom;
    }
    public static boolean disabled(String id) { return (EffectiveSide.get().isServer() ? serverDisabled : clientDisabled).contains(id); }
    public static void receiveClient(JsonObject state) {
        var values = new LinkedHashMap<String, EditableUpgradeRecipe>(); var disabled = new HashSet<String>();
        state.getAsJsonArray("entries").forEach(value -> {
            var entry = value.getAsJsonObject(); var id = entry.get("id").getAsString();
            if (!virtual(id)) return;
            if (entry.get("disabled").getAsBoolean()) disabled.add(id);
            else if (entry.get("custom").getAsBoolean() && (!entry.has("inactive") || entry.get("inactive").getAsString().isEmpty())) values.put(id, EditableUpgradeRecipe.parse(entry.getAsJsonObject("json"), false));
        });
        clientUpgrades = Map.copyOf(values); clientDisabled = Set.copyOf(disabled);
    }
    public static void clearClient() { clientUpgrades = Map.of(); clientDisabled = Set.of(); }
    private static Path file(MinecraftServer server) { return server.getWorldPath(LevelResource.ROOT).resolve("serverconfig/recursivecraft-recipes.json"); }
    @SubscribeEvent public static void started(ServerStartedEvent event) { ensure(event.getServer()); }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) {
        current = null; manager = null; appliedSource = null; base.clear(); overrides = new LinkedHashMap<>();
        serverUpgrades = Map.of(); serverDisabled = Set.of(); revision = 0;
    }
    @SubscribeEvent public static void sync(OnDatapackSyncEvent event) {
        var server = event.getPlayerList().getServer(); ensure(server);
        event.getRelevantPlayers().forEach(player -> send(player, false, ""));
    }
    private static void ensure(MinecraftServer server) {
        if (current != server) {
            current = server; overrides = new LinkedHashMap<>(); revision = 0;
            writeBlocked = false; historicalDefaults = new LinkedHashMap<>();
            if (Files.exists(file(server))) try {
                var saved = WorldRecipeStore.read(file(server));
                try {
                    saved = LegacyToolBagRecipeMigration.migrate(file(server), saved);
                    saved = LegacyUpgradeComponentMigration.migrate(file(server), saved);
                } catch (Exception migrationError) {
                    writeBlocked = true;
                    RecursiveCraftMod.LOGGER.error("Cannot migrate legacy upgrade recipe; keeping loaded overrides and blocking edits", migrationError);
                }
                revision = saved.revision(); overrides = new LinkedHashMap<>(saved.overrides());
                historicalDefaults = new LinkedHashMap<>(saved.defaults());
            } catch (Exception error) {
                writeBlocked = true;
                RecursiveCraftMod.LOGGER.error("Cannot read world recipe overrides; edits blocked to preserve file", error);
            }
            manager = null;
        }
        if (manager != server.getRecipeManager() || appliedSource != server.getRecipeManager().getOrderedRecipes()) {
            manager = server.getRecipeManager(); base.clear();
            manager.getRecipes().forEach(holder -> base.put(holder.id(), holder));
            // Reapply after /reload. Invalid optional-mod recipes stay in the file and are reported.
            install(server, prepare(server, overrides, Set.of()));
        }
    }
    private static Map<String, JsonObject> virtualDefaults() {
        var result = new LinkedHashMap<String, JsonObject>();
        for (var upgrade : NetworkLinkerUpgradeData.Upgrade.values()) if (upgrade.available()) {
            String id = UpgradePlanning.recipeId(upgrade).toString();
            var packaged = BuiltinUpgradeRecipes.json(id);
            if (packaged != null) { result.put(id, packaged); continue; }
            var slots = UpgradePlanning.defaultIngredients(upgrade);
            if (!slots.isEmpty()) result.put(UpgradePlanning.recipeId(upgrade).toString(), EditableUpgradeRecipe.fromSlots(slots));
        }
        for (var upgrade : MimeticToolData.Upgrade.values()) {
            String id = MimeticUpgradePlanning.recipeId(upgrade).toString();
            var packaged = BuiltinUpgradeRecipes.json(id);
            result.put(id, packaged != null ? packaged : EditableUpgradeRecipe.fromSlots(MimeticUpgradePlanning.defaultIngredients(upgrade)));
        }
        return result;
    }
    private record Prepared(List<RecipeHolder<?>> recipes, Map<String, EditableUpgradeRecipe> upgrades, Set<String> disabled, Map<String, String> inactive) { }
    private static Prepared prepare(MinecraftServer server, Map<String, JsonObject> changes, Set<String> strictIds) {
        var recipes = new LinkedHashMap<>(base); var upgrades = new LinkedHashMap<String, EditableUpgradeRecipe>();
        var disabled = new HashSet<String>(); var defaults = virtualDefaults(); var rejected = new LinkedHashMap<String, String>();
        for (var entry : changes.entrySet()) try {
            String id = entry.getKey(); var json = entry.getValue();
            if (!owns(id)) throw new IllegalArgumentException("只能修改 应用能源：共生网络 配方");
            boolean off = json.has("disabled") && json.get("disabled").getAsBoolean();
            if (virtual(id)) {
                if (!defaults.containsKey(id)) throw new IllegalArgumentException("升级不存在或当前整合包不支持");
                if (off) disabled.add(id); else upgrades.put(id, EditableUpgradeRecipe.parse(json));
            } else {
                var key = ResourceLocation.parse(id); var original = base.get(key);
                if (original == null) throw new IllegalArgumentException("配方不存在，不能覆盖其他模组配方");
                if (off) { recipes.remove(key); disabled.add(id); continue; }
                var recipe = Recipe.CODEC.parse(server.registryAccess().createSerializationContext(JsonOps.INSTANCE), json).getOrThrow();
                if (recipe.getType() != original.value().getType() || recipe.getSerializer() != original.value().getSerializer())
                    throw new IllegalArgumentException("请保留原配方类型和序列化器");
                var output = recipe.getResultItem(server.registryAccess());
                if (!output.isEmpty() && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(output.getItem()).getPath().startsWith("virtual_"))
                    throw new IllegalArgumentException("虚拟升级标记不能作为真实产物");
                recipes.put(key, new RecipeHolder<>(key, recipe));
            }
        } catch (RuntimeException error) {
            if (strictIds.contains(entry.getKey())) throw new IllegalArgumentException(entry.getKey() + "：" + error.getMessage(), error);
            rejected.put(entry.getKey(), error.getMessage());
            RecursiveCraftMod.LOGGER.warn("World recipe override {} skipped: {}", entry.getKey(), error.toString());
        }
        return new Prepared(List.copyOf(recipes.values()), Map.copyOf(upgrades), Set.copyOf(disabled), Map.copyOf(rejected));
    }
    private static void install(MinecraftServer server, Prepared prepared) {
        server.getRecipeManager().replaceRecipes(prepared.recipes);
        appliedSource = server.getRecipeManager().getOrderedRecipes();
        serverUpgrades = prepared.upgrades; serverDisabled = prepared.disabled; inactive = prepared.inactive;
        dev.recursivecraft.minecraft.UnifiedRecipeIndex.invalidate(server.getRecipeManager());
        RecipeIndexWarmupService.invalidateWorldRecipes(server);
    }
    private static void persist(MinecraftServer server, Map<String, JsonObject> changes, long nextRevision) throws java.io.IOException {
        var defaults = virtualDefaults();
        var history = new LinkedHashMap<>(historicalDefaults);
        for (String id : changes.keySet()) if (!history.containsKey(id)) {
            if (defaults.containsKey(id)) history.put(id, defaults.get(id));
            else { var holder = base.get(ResourceLocation.parse(id));
                if (holder != null) history.put(id, Recipe.CODEC.encodeStart(server.registryAccess().createSerializationContext(JsonOps.INSTANCE), holder.value()).getOrThrow().getAsJsonObject()); }
        }
        history.keySet().retainAll(changes.keySet());
        WorldRecipeStore.write(file(server), new WorldRecipeStore.Document(nextRevision, changes, history));
        historicalDefaults = history;
    }
    public static int export(ServerPlayer player) {
        ensure(player.server);
        try {
            var root = catalog(player); root.addProperty("format", 1); root.addProperty("purpose", "hardcoded_recipe_migration");
            root.add("savedOverrides", WorldRecipeStore.encode(new WorldRecipeStore.Document(revision, overrides, historicalDefaults)));
            Path target = file(player.server).resolveSibling("recursivecraft-recipes-export.json");
            Files.writeString(target, GSON.toJson(root), StandardCharsets.UTF_8);
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("已导出当前配方与默认快照：" + target));
            return 1;
        } catch (Exception error) { player.sendSystemMessage(net.minecraft.network.chat.Component.literal("导出失败：" + error.getMessage())); return 0; }
    }
    public static void action(ServerPlayer player, RecipeEditorPayloads.Action action) {
        ensure(player.server);
        if (!player.hasPermissions(2)) { send(player, false, "修改世界配方需要管理员权限（等级 2）"); return; }
        if (action.operation().equals("open")) { send(player, true, ""); return; }
        try {
            var json = action.operation().equals("save") ? JsonParser.parseString(action.json()).getAsJsonObject() : null;
            commit(player, action.revision(), List.of(new RecipeEditorBatch.Change(action.id(), action.operation(), json)));
        } catch (Exception error) { send(player, true, "未保存：" + error.getMessage()); }
    }
    public static void batch(ServerPlayer player, RecipeEditorPayloads.Batch batch) {
        ensure(player.server);
        if (!player.hasPermissions(2)) { send(player, false, "修改世界配方需要管理员权限（等级 2）"); return; }
        try { commit(player, batch.revision(), RecipeEditorBatch.decode(batch.json())); }
        catch (Exception error) { send(player, true, "未保存：" + error.getMessage()); }
    }
    private static void commit(ServerPlayer player, long expectedRevision, List<RecipeEditorBatch.Change> changes) throws java.io.IOException {
        if (writeBlocked) throw new IllegalArgumentException("世界配方文件无法读取，请修复原文件或备份后再编辑；未覆盖原数据");
        if (expectedRevision != revision) throw new IllegalArgumentException("配方已被其他管理员修改，目录已刷新；草稿保留，请核对后重新保存");
        var defaults = virtualDefaults();
        var activeIds = dev.recursivecraft.data.CraftlineSavedData.get(player.server).ordersToTick().stream()
                .flatMap(order -> order.steps().stream()).map(step -> step.recipeId().toString()).collect(java.util.stream.Collectors.toSet());
        var next = RecipeEditorBatch.stage(overrides, changes,
                id -> base.containsKey(ResourceLocation.parse(id)) || defaults.containsKey(id), activeIds::contains);
        var ids = changes.stream().map(RecipeEditorBatch.Change::id).collect(java.util.stream.Collectors.toSet());
        var prepared = prepare(player.server, next, ids);
        String preview = GSON.toJson(catalog(player, next, prepared.inactive));
        if (preview.length() > MAX_CATALOG || preview.getBytes(StandardCharsets.UTF_8).length > 900_000)
            throw new IllegalArgumentException("配方目录超过同步大小限制，请减少单条 JSON 的体积");
        // Entire batch validates first; one durable write, one revision and one live recipe swap.
        persist(player.server, next, revision + 1); overrides = next; revision++; install(player.server, prepared);
        var packet = new ClientboundUpdateRecipesPacket(player.server.getRecipeManager().getRecipes());
        for (var viewer : player.server.getPlayerList().getPlayers()) {
            viewer.connection.send(packet);
            if (viewer.containerMenu instanceof net.minecraft.world.inventory.CraftingMenu || viewer.containerMenu instanceof net.minecraft.world.inventory.InventoryMenu) {
                viewer.containerMenu.slotsChanged(viewer.getInventory()); viewer.containerMenu.broadcastChanges();
            }
            send(viewer, viewer == player, viewer == player ? "已保存 " + changes.size() + " 个配方" : "");
        }
        RecursiveCraftMod.LOGGER.info("World recipe batch by {}: {} changes revision={}", player.getGameProfile().getName(), changes.size(), revision);
    }
    private static JsonObject catalog(ServerPlayer player) { return catalog(player, overrides, inactive); }
    private static JsonObject catalog(ServerPlayer player, Map<String, JsonObject> values, Map<String, String> rejected) {
        var root = new JsonObject(); root.addProperty("revision", revision); root.addProperty("editable", player.hasPermissions(2) && !writeBlocked);
        var entries = new JsonArray();
        base.values().stream().filter(holder -> owns(holder.id().toString())).sorted(Comparator.comparing(holder -> holder.id().toString())).forEach(holder -> {
            try {
                var json = Recipe.CODEC.encodeStart(player.registryAccess().createSerializationContext(JsonOps.INSTANCE), holder.value()).getOrThrow().getAsJsonObject();
                var output = holder.value().getResultItem(player.registryAccess());
                addEntry(entries, holder.id().toString(), output.getHoverName().getString(), json, values.get(holder.id().toString()), rejected.getOrDefault(holder.id().toString(), ""));
            } catch (RuntimeException ignored) { }
        });
        virtualDefaults().forEach((id, json) -> addEntry(entries, id, id.substring(id.lastIndexOf('/') + 1), json, values.get(id), rejected.getOrDefault(id, "")));
        root.add("entries", entries);
        return root;
    }
    public static void send(ServerPlayer player, boolean open, String message) {
        String encoded = GSON.toJson(catalog(player));
        if (encoded.length() > MAX_CATALOG || encoded.getBytes(StandardCharsets.UTF_8).length > 900_000) { RecursiveCraftMod.LOGGER.error("Recipe editor catalog exceeds {} characters", MAX_CATALOG); return; }
        PacketDistributor.sendToPlayer(player, new RecipeEditorPayloads.State(encoded, open, open && writeBlocked && message.isEmpty() ? "配方存档无法读取，编辑已锁定；原文件与备份已保留" : message));
    }
    private static void addEntry(JsonArray entries, String id, String name, JsonObject original, JsonObject custom, String rejected) {
        var entry = new JsonObject(); entry.addProperty("id", id); entry.addProperty("name", name);
        boolean off = custom != null && custom.has("disabled") && custom.get("disabled").getAsBoolean();
        entry.addProperty("inactive", rejected);
        entry.addProperty("custom", custom != null); entry.addProperty("disabled", off);
        entry.add("json", custom == null || off || !rejected.isEmpty() ? original : custom); entry.add("original", original); entries.add(entry);
    }
}
