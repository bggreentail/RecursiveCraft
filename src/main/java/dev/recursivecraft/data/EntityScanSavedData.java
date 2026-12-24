package dev.recursivecraft.data;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.vehicle.AbstractMinecartContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;

/** World-wide scan library shared by every ME mythic spawner. */
public final class EntityScanSavedData extends SavedData {
    private static final String NAME = "recursivecraft_entity_scans";
    private static final int LOOT_SAMPLES = 96;
    private static final int CONTAINER_LOOT_SAMPLES = 64;
    private final Map<String, ScannedEntity> scans = new LinkedHashMap<>();
    private static final int LOOT_VERSION=2;
    private final Map<String,Integer> lootVersions=new LinkedHashMap<>();
    private final Map<String, ScannedLootTable> lootScans = new LinkedHashMap<>();
    private String latestScanKey = "";
    private String latestLootScanKey = "";
    private boolean latestWasLoot;

    public static EntityScanSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(EntityScanSavedData::new, EntityScanSavedData::load), NAME);
    }

    public static EntityScanSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        EntityScanSavedData data = new EntityScanSavedData();
        ListTag list = tag.getList("scans", Tag.TAG_COMPOUND);
        for (int index = 0; index < list.size(); index++) {
            try {
                ScannedEntity scan = ScannedEntity.load(list.getCompound(index), registries);
                data.scans.put(scan.key(), scan);
                data.lootVersions.put(scan.key(),list.getCompound(index).getInt("loot_version"));
            } catch (RuntimeException ignored) {
            }
        }
        data.latestScanKey = tag.getString("latest_scan");
        if (!data.scans.containsKey(data.latestScanKey)) {
            data.latestScanKey = data.scans.isEmpty()
                    ? "" : new ArrayList<>(data.scans.keySet()).get(data.scans.size() - 1);
        }
        ListTag lootList = tag.getList("loot_scans", Tag.TAG_COMPOUND);
        for (int index = 0; index < lootList.size(); index++) {
            try {
                ScannedLootTable scan = ScannedLootTable.load(lootList.getCompound(index), registries);
                data.lootScans.put(scan.key(), scan);
            } catch (RuntimeException ignored) {
            }
        }
        data.latestLootScanKey = tag.getString("latest_loot_scan");
        if (!data.lootScans.containsKey(data.latestLootScanKey)) {
            data.latestLootScanKey = data.lootScans.isEmpty()
                    ? "" : new ArrayList<>(data.lootScans.keySet()).get(data.lootScans.size() - 1);
        }
        data.latestWasLoot = tag.getBoolean("latest_was_loot") && !data.latestLootScanKey.isBlank();
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        scans.values().forEach(scan -> {var saved=scan.save(registries);saved.putInt("loot_version",lootVersions.getOrDefault(scan.key(),0));list.add(saved);});
        tag.put("scans", list);
        tag.putString("latest_scan", latestScanKey);
        ListTag lootList = new ListTag();
        lootScans.values().forEach(scan -> lootList.add(scan.save(registries)));
        tag.put("loot_scans", lootList);
        tag.putString("latest_loot_scan", latestLootScanKey);
        tag.putBoolean("latest_was_loot", latestWasLoot);
        return tag;
    }

    public List<ScannedEntity> scans() {
        return scans.values().stream()
                .sorted(Comparator.comparing(ScannedEntity::displayName)
                        .thenComparing(ScannedEntity::key))
                .toList();
    }

    public ScannedEntity find(String key) { return scans.get(key); }
    public String latestScanKey() { return latestScanKey; }

    public List<ScannedLootTable> lootScans() {
        return lootScans.values().stream()
                .sorted(Comparator.comparing(ScannedLootTable::displayName)
                        .thenComparing(value -> value.lootTable().toString()))
                .toList();
    }

    public ScannedLootTable findLoot(String key) { return lootScans.get(key); }
    public String latestLootScanKey() { return latestLootScanKey; }
    public boolean latestWasLoot() { return latestWasLoot; }

    public ScannedEntity capture(ServerPlayer player, LivingEntity target) {
        ResourceLocation typeId = BuiltInRegistries.ENTITY_TYPE.getKey(target.getType());
        ResourceLocation lootTable = target.getLootTable().location();
        String variant = variantKey(target);
        String key = identityKey(typeId,variant,lootTable);
        ItemStack icon = icon(target.getType());
        ScannedEntity scan = new ScannedEntity(key, typeId, target.getDisplayName().getString(),
                variant, lootTable, icon, sampleLoot(player, target));
        scans.put(key, scan);
        lootVersions.put(key,LOOT_VERSION);
        latestScanKey = key;
        latestWasLoot = false;
        setDirty();
        return scan;
    }

    /** Uses the same variant identity as capture, not just the entity type. */
    public boolean hasCaptured(LivingEntity target) {
        String key=identityKey(BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()),variantKey(target),target.getLootTable().location());
        return scans.containsKey(key)&&lootVersions.getOrDefault(key,0)>=LOOT_VERSION;
    }

    public static String identityKey(ResourceLocation type, String variant, ResourceLocation loot) {
        return UUID.nameUUIDFromBytes((type+"|"+variant+"|"+loot).getBytes(StandardCharsets.UTF_8)).toString();
    }

    /**
     * Captures the unopened loot table without unpacking the container. Lootr's 1.21 block
     * entities implement the same RandomizableContainer contract, so this path is optional-mod safe.
     */
    public ScannedLootTable captureContainer(ServerPlayer player, BlockPos pos) {
        if (!(player.level() instanceof ServerLevel level)) return null;
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (!(blockEntity instanceof RandomizableContainer container)) return null;
        ResourceKey<LootTable> tableKey = container.getLootTable();
        if (tableKey == null) return null;

        BlockState state = level.getBlockState(pos);
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        ResourceLocation tableId = tableKey.location();
        String key = UUID.nameUUIDFromBytes(("container|" + tableId)
                .getBytes(StandardCharsets.UTF_8)).toString();
        ItemStack icon = state.getBlock().asItem().getDefaultInstance();
        if (icon.isEmpty()) icon = Items.CHEST.getDefaultInstance();
        ScannedLootTable scan = new ScannedLootTable(
                key, blockId, state.getBlock().getName().getString(), tableId, icon,
                sampleContainerLoot(player, level, Vec3.atCenterOf(pos), tableKey));
        lootScans.put(key, scan);
        latestLootScanKey = key;
        latestWasLoot = true;
        setDirty();
        return scan;
    }

    /** Captures unopened chest-minecart loot before vanilla unpacks its table. */
    public ScannedLootTable captureMinecart(
            ServerPlayer player, AbstractMinecartContainer minecart) {
        if (!(player.level() instanceof ServerLevel level)) return null;
        ResourceKey<LootTable> tableKey = minecart.getLootTable();
        if (tableKey == null) return null;

        ResourceLocation sourceId = BuiltInRegistries.ENTITY_TYPE.getKey(minecart.getType());
        ResourceLocation tableId = tableKey.location();
        String key = UUID.nameUUIDFromBytes(("container|" + tableId)
                .getBytes(StandardCharsets.UTF_8)).toString();
        ItemStack icon = Items.CHEST_MINECART.getDefaultInstance();
        ScannedLootTable scan = new ScannedLootTable(
                key, sourceId, minecart.getDisplayName().getString(), tableId, icon,
                sampleContainerLoot(player, level, minecart.position(), tableKey));
        lootScans.put(key, scan);
        latestLootScanKey = key;
        latestWasLoot = true;
        setDirty();
        return scan;
    }

    private static String variantKey(LivingEntity target) {
        CompoundTag tag = new CompoundTag();
        target.saveWithoutId(tag);
        String[] keys = {"Variant", "variant", "Type", "CatType", "RabbitType",
                "Color", "CollarColor", "Size", "IsBaby", "VillagerData"};
        StringBuilder value = new StringBuilder("normal");
        for (String key : keys) {
            if (tag.contains(key)) value.append('|').append(key).append('=').append(tag.get(key));
        }
        return value.toString();
    }

    private static ItemStack icon(EntityType<?> type) {
        ItemStack egg = dev.recursivecraft.content.SpawnEggIndex.eggFor(type);
        return egg.isEmpty() ? new ItemStack(Items.EGG) : egg;
    }

    private static List<ScannedEntity.LootEntry> sampleLoot(ServerPlayer player, LivingEntity target) {
        if (!(target.level() instanceof ServerLevel level)) return List.of();
        return sampleLoot(player,target,target.getLootTable().location(),variantKey(target));
    }
    private static List<ScannedEntity.LootEntry> sampleLoot(ServerPlayer player,LivingEntity target,ResourceLocation tableId,String variant) {
        ServerLevel level=(ServerLevel)target.level();
        LootTable table=level.getServer().reloadableRegistries().getLootTable(ResourceKey.create(net.minecraft.core.registries.Registries.LOOT_TABLE,tableId));
        Map<ResourceLocation, Integer> hits = new LinkedHashMap<>();
        Map<ResourceLocation, ItemStack> samples = new LinkedHashMap<>();
        for (int sample = 0; sample < LOOT_SAMPLES; sample++) {
            LivingEntity copy=dev.recursivecraft.integration.spawner.EntityLootSimulation.copyForPreview(target,variant);
            java.util.HashSet<ResourceLocation> present = new java.util.HashSet<>();
            for (ItemStack stack : dev.recursivecraft.integration.spawner.EntityLootSimulation.roll(level,copy,player,tableId,table)) {
                if (stack.isEmpty()) continue;
                ResourceLocation item = BuiltInRegistries.ITEM.getKey(stack.getItem());
                samples.putIfAbsent(item, stack.copyWithCount(1));
                present.add(item);
            }
            present.forEach(item -> hits.merge(item, 1, Integer::sum));
        }
        return hits.entrySet().stream()
                .sorted(Map.Entry.<ResourceLocation, Integer>comparingByValue().reversed())
                .limit(18)
                .map(entry -> new ScannedEntity.LootEntry(samples.get(entry.getKey()),
                        Math.min(1_000_000, entry.getValue() * 1_000_000 / LOOT_SAMPLES)))
                .toList();
    }

    public static List<ScannedEntity.LootEntry> sampleContainerLoot(
            ServerPlayer player, ServerLevel level, Vec3 origin, ResourceKey<LootTable> tableKey) {
        LootTable table = level.getServer().reloadableRegistries().getLootTable(tableKey);
        Map<ResourceLocation, Integer> hits = new LinkedHashMap<>();
        Map<ResourceLocation, ItemStack> samples = new LinkedHashMap<>();
        for (int sample = 0; sample < CONTAINER_LOOT_SAMPLES; sample++) {
            LootParams params = new LootParams.Builder(level)
                    .withParameter(LootContextParams.ORIGIN, origin)
                    .withOptionalParameter(LootContextParams.THIS_ENTITY, player)
                    .withLuck(player.getLuck())
                    .create(LootContextParamSets.CHEST);
            java.util.HashSet<ResourceLocation> present = new java.util.HashSet<>();
            for (ItemStack stack : dev.recursivecraft.integration.spawner.LootRollContext.roll(table,params,tableKey.location(),level.random)) {
                if (stack.isEmpty()) continue;
                ResourceLocation item = BuiltInRegistries.ITEM.getKey(stack.getItem());
                samples.putIfAbsent(item, stack.copyWithCount(1));
                present.add(item);
            }
            present.forEach(item -> hits.merge(item, 1, Integer::sum));
        }
        return hits.entrySet().stream()
                .sorted(Map.Entry.<ResourceLocation, Integer>comparingByValue().reversed())
                .limit(27)
                .map(entry -> new ScannedEntity.LootEntry(samples.get(entry.getKey()),
                        Math.min(1_000_000,
                                entry.getValue() * 1_000_000 / CONTAINER_LOOT_SAMPLES)))
                .toList();
    }

    /** Bounded migration of sampled previews; identities, selection and machine inventory remain intact. */
    public void refreshLoot(ServerPlayer player,List<String> priority,int budget) {
        var keys=new java.util.LinkedHashSet<>(priority);keys.addAll(scans.keySet());
        for(String key:keys) {
            var old=scans.get(key);if(old==null||lootVersions.getOrDefault(key,0)>=LOOT_VERSION)continue;
            if(budget--<=0)break;
            try {
            var type=BuiltInRegistries.ENTITY_TYPE.get(old.entityType());var created=type.create(player.serverLevel());
            if(!(created instanceof LivingEntity entity))continue;
            entity.load(dev.recursivecraft.integration.spawner.EntityLootSimulation.variantData(old.variant()));entity.moveTo(player.position());
            var loot=sampleLoot(player,entity,old.lootTable(),old.variant());
            scans.put(key,new ScannedEntity(old.key(),old.entityType(),old.displayName(),old.variant(),old.lootTable(),old.icon(),loot));
            lootVersions.put(key,LOOT_VERSION);setDirty();
            } catch(RuntimeException error) {
                dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("Cannot refresh entity loot preview: {}",old.entityType(),error);
            }
        }
    }
}
