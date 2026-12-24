package dev.recursivecraft.client;

import dev.recursivecraft.content.DetectorSettings;
import dev.recursivecraft.network.UtilityItemPayloads;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.network.PacketDistributor;

/** Candidate enumeration, ordering and PinyinSearch matching shared with the original detector screen. */
final class DetectorTargetModel {
    final int candidateRows, selectedRows;
    String query = "";
    final InteractionHand hand;
    final ItemStack source;
    final Map<String, Integer> selected;
    final java.util.Set<String> disabled = new java.util.HashSet<>();
    final List<Target> candidates;
    final Map<String, Target> candidateByKey;
    List<Target> filteredCandidates = List.of();
    List<String> filteredSelection = List.of();
    String filteredQuery = "\u0000";
    boolean enabled;
    int range;
    int candidateScroll;
    int selectedScroll;
    DetectorTargetModel(InteractionHand hand, ItemStack stack) { this(hand, stack, 8, 8); }
    DetectorTargetModel(InteractionHand hand, ItemStack stack, int candidateRows, int selectedRows) {
        this.candidateRows=candidateRows; this.selectedRows=selectedRows;
        this.hand = hand;
        source = stack;
        enabled = DetectorSettings.enabled(stack);
        range = DetectorSettings.range(stack);
        selected = new LinkedHashMap<>();
        for (DetectorSettings.TargetSetting setting : DetectorSettings.targetSettings(stack)) {
            selected.put(setting.key(), setting.color());
            if (!setting.enabled()) disabled.add(setting.key());
        }
        List<Target> values = new ArrayList<>();
        BuiltInRegistries.BLOCK.entrySet().forEach(entry -> {
            if (entry.getValue() != Blocks.AIR) {
                ItemStack icon = new ItemStack(entry.getValue().asItem());
                if (icon.isEmpty()) icon = new ItemStack(Items.BARRIER);
                values.add(new Target("B:", entry.getKey().location(),
                        entry.getValue().getName().getString(), icon));
            }
        });
        BuiltInRegistries.ENTITY_TYPE.entrySet().forEach(entry -> {
            var egg = SpawnEggItem.byId(entry.getValue());
            values.add(new Target("E:", entry.getKey().location(),
                    entry.getValue().getDescription().getString(),
                    new ItemStack(egg == null ? Items.NAME_TAG : egg)));
        });
        values.sort(Comparator.comparing(Target::name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(value -> value.id().toString()));
        candidates = List.copyOf(values);
        Map<String, Target> byKey = new LinkedHashMap<>();
        candidates.forEach(value -> byKey.put(value.key(), value));
        candidateByKey = Map.copyOf(byKey);
        rebuildFilters();
    }

    List<Target> filtered() {
        ensureFilters();
        return filteredCandidates;
    }

    List<String> filteredSelected() {
        ensureFilters();
        return filteredSelection;
    }

    void ensureFilters() {
        String query = this.query;
        if (!query.equals(filteredQuery)) rebuildFilters();
    }

    void rebuildFilters() {
        disabled.retainAll(selected.keySet());
        String query = this.query;
        filteredQuery = query;
        filteredCandidates = candidates.stream().filter(value -> query.isBlank()
                        || PinyinSearch.matches(value.name(), value.id().toString(), query))
                .toList();
        filteredSelection = selected.keySet().stream().filter(key -> {
            Target target = find(key);
            return query.isBlank() || target != null
                    && PinyinSearch.matches(target.name(), target.id().toString(), query);
        }).toList();
        candidateScroll = net.minecraft.util.Mth.clamp(candidateScroll,
                0, Math.max(0, filteredCandidates.size() - candidateRows));
        selectedScroll = net.minecraft.util.Mth.clamp(selectedScroll,
                0, Math.max(0, filteredSelection.size() - selectedRows));
    }

    Target find(String key) {
        return candidateByKey.get(key);
    }

    void sync() {
        List<String> serialized = selected.entrySet().stream().map(entry ->
                new DetectorSettings.TargetSetting(entry.getKey(), entry.getValue(), !disabled.contains(entry.getKey())).serialized())
                .toList();
        DetectorSettings.configure(source, enabled, serialized, range);
        PacketDistributor.sendToServer(new UtilityItemPayloads.ConfigureDetector(
                hand == InteractionHand.OFF_HAND ? 1 : 0, enabled, serialized, range));
    }

    record Target(String prefix, ResourceLocation id, String name, ItemStack icon) {
        boolean entity() { return prefix.equals("E:"); }
        String key() { return prefix + id; }
        Target { icon = icon.copy(); }
    }
}
