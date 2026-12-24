package dev.recursivecraft.runtime;

import dev.recursivecraft.content.MimeticToolData;
import dev.recursivecraft.content.ModContent;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Optional;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.core.Holder;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Chooses a real tool first, then applies the optional best-attribute synthesis. */
@net.neoforged.fml.common.EventBusSubscriber(modid="recursivecraft")
public final class MimeticToolRuntime {
    private MimeticToolRuntime() { }
    private record Context(java.util.UUID id, BlockState state) { }
    private static final java.util.Map<Player, Context> CONTEXT = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    public static boolean selectBlock(Player player, net.minecraft.core.BlockPos position) {
        return select(player, ToolMiningTarget.state(player.level(), position));
    }
    public static boolean select(Player player, BlockState state) {
        ItemStack host = player.getMainHandItem();
        if (!host.is(ModContent.MIMETIC_TOOL.get())) return true;
        MimeticToolData data = MimeticToolData.load(host, player.registryAccess());
        boolean forcedSilk = state != null && data.silkOnly.contains(
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(state.getBlock().asItem()).toString());
        int best = -1;
        for (int i = 0; i < data.tools.size(); i++) {
            ItemStack candidate = data.tools.get(i);
            if (candidate.isEmpty() || !safe(data,candidate,state) || forcedSilk && silkValue(state,candidate) <= 0) continue;
            float speed = state == null ? 0 : candidate.getDestroySpeed(state);
            boolean applicable = state == null ? candidate.is(ItemTags.SWORDS) || candidate.is(ItemTags.AXES) : speed > 1;
            if (!applicable || state != null && state.requiresCorrectToolForDrops()
                    && !canHarvest(data, candidate, state)) continue;
            if (best < 0) { best = i; continue; }
            int comparison = compare(player, state, data, i, best);
            if (comparison > 0 || comparison == 0 && i == data.selected) best = i;
        }
        data.selected = best;
        CONTEXT.put(player, new Context(data.id, state));
        saveAndRefresh(player, host, data);
        return best >= 0 || !forcedSilk && (state == null || !state.requiresCorrectToolForDrops());
    }
    private record Held(net.minecraft.world.item.component.CustomData custom,
                        List<MimeticAttributeSynthesis.Applied> applied) { }
    private static final java.util.Map<Player, Held> HELD = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    @net.neoforged.bus.api.SubscribeEvent
    public static void heldTick(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post event) {
        Player player = event.getEntity();
        ItemStack host = player.getMainHandItem();
        Held previous = HELD.get(player);
        if (!host.is(ModContent.MIMETIC_TOOL.get())) {
            if (previous != null) {
                HELD.remove(player); CONTEXT.remove(player);
                syncAttributes(player, host, previous.applied());
            }
            return;
        }
        var custom = host.getOrDefault(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.EMPTY);
        // Reach must exist before targeting, including a newly equipped host with no active tool.
        // Recheck dynamic mod attributes and external effects once a second without idle NBT parsing every tick.
        if (previous == null || !previous.custom().equals(custom) || player.tickCount % 20 == 0)
            saveAndRefresh(player, host, MimeticToolData.load(host, player.registryAccess()));
    }
    public static void saveAndRefresh(Player player, ItemStack host, MimeticToolData data) {
        List<MimeticAttributeSynthesis.Applied> previous = new ArrayList<>(MimeticAttributeSynthesis.modifiers(host));
        if (player.getMainHandItem() == host) {
            Held held = HELD.get(player);
            if (held != null) previous.addAll(held.applied());
        }
        data.save(host, player.registryAccess());
        Context context = CONTEXT.get(player);
        BlockState state = context != null && context.id().equals(data.id) ? context.state() : null;
        ItemStack active = data.selected();
        if (!active.isEmpty() && state != null && data.active(MimeticToolData.Upgrade.SYNTHESIS)) {
            float speed = active.getDestroySpeed(state);
            boolean correct = active.isCorrectToolForDrops(state);
            for (ItemStack tool : data.tools) {
                if (!safe(data,tool,state)) continue;
                speed = Math.max(speed, tool.getDestroySpeed(state));
                if (tool.isCorrectToolForDrops(state)) correct = true;
                if (active.getDestroySpeed(state) > 1 && tool.getItem() instanceof TieredItem tiered
                        && !state.is(tiered.getTier().getIncorrectBlocksForDrops())) correct = true;
            }
            Tool.Rule rule = new Tool.Rule(HolderSet.direct(List.of(state.getBlock().builtInRegistryHolder())),
                    Optional.of(Math.max(1, speed)), Optional.of(correct));
            host.set(DataComponents.TOOL, new Tool(List.of(rule), 1, 0));
        }
        if (data.active(MimeticToolData.Upgrade.SYNTHESIS)) {
            ItemAttributeModifiers.Builder merged = ItemAttributeModifiers.builder();
            List<Holder<Attribute>> extras = availableAttributes(data).stream()
                    .filter(kind -> data.inheritedAttributes.contains(attributeId(kind)) && supportsOptimal(player, kind)).toList();
            for (var entry : active.getAttributeModifiers().modifiers()) {
                boolean synthesized = entry.slot().test(EquipmentSlot.MAINHAND)
                        && ((!active.isEmpty() && (entry.attribute().equals(Attributes.ATTACK_DAMAGE)
                        || entry.attribute().equals(Attributes.ATTACK_SPEED))) || extras.contains(entry.attribute()));
                if (!synthesized) merged.add(entry.attribute(), entry.modifier(), entry.slot());
            }
            if (!active.isEmpty()) {
                copyBest(player, data, active, Attributes.ATTACK_DAMAGE, null, previous, merged);
                copyBest(player, data, active, Attributes.ATTACK_SPEED, null, previous, merged);
            }
            for (Holder<Attribute> kind : extras) copyBest(player, data, active, kind, state, previous, merged);
            host.set(DataComponents.ATTRIBUTE_MODIFIERS, merged.build());
        }
        syncAttributes(player, host, previous);
        if (player.getMainHandItem() == host)
            HELD.put(player, new Held(host.getOrDefault(DataComponents.CUSTOM_DATA,
                    net.minecraft.world.item.component.CustomData.EMPTY), MimeticAttributeSynthesis.modifiers(host)));
        player.getInventory().setChanged();
    }
    public static boolean supportsOptimal(Player player, Holder<Attribute> kind) {
        return player.getAttribute(kind) != null
                && MimeticAttributeSynthesis.direction(kind) != MimeticAttributeSynthesis.Direction.UNKNOWN;
    }
    private static void copyBest(Player player, MimeticToolData data, ItemStack active, Holder<Attribute> kind,
                                 BlockState state, List<MimeticAttributeSynthesis.Applied> previous,
                                 ItemAttributeModifiers.Builder merged) {
        var direction = MimeticAttributeSynthesis.direction(kind);
        ItemStack donor = ItemStack.EMPTY;
        double best = Double.NaN;
        // Prefer the active tool on equal values, then the stable internal slot order.
        List<ItemStack> candidates = new ArrayList<>();
        if (!active.isEmpty()) candidates.add(active);
        candidates.addAll(data.tools);
        for (ItemStack tool : candidates) {
            if (!safe(data, tool, state)) continue;
            double value = MimeticAttributeSynthesis.value(player, tool, active, kind, previous);
            if (MimeticAttributeSynthesis.better(value, best, direction)) { best = value; donor = tool; }
        }
        // One whole main-hand modifier group, never an additive mixture of multiple tools.
        for (var entry : donor.getAttributeModifiers().modifiers())
            if (entry.attribute().equals(kind) && entry.slot().test(EquipmentSlot.MAINHAND))
                merged.add(entry.attribute(), entry.modifier(), entry.slot());
    }
    private static void syncAttributes(Player player, ItemStack host, List<MimeticAttributeSynthesis.Applied> previous) {
        if (player.getMainHandItem() != host) return;
        for (var entry : previous) {
            var instance = player.getAttribute(entry.kind());
            if (instance != null) instance.removeModifier(entry.modifier().id());
        }
        // Also refresh immediately: the attack hook reads these values in the same tick.
        host.forEachModifier(EquipmentSlot.MAINHAND, (kind, modifier) -> {
            var instance = player.getAttribute(kind);
            if (instance != null) { instance.removeModifier(modifier.id()); instance.addTransientModifier(modifier); }
        });
    }
    private static boolean canHarvest(MimeticToolData data, ItemStack candidate, BlockState state) {
        if (candidate.isCorrectToolForDrops(state)) return true;
        if (!data.active(MimeticToolData.Upgrade.SYNTHESIS)) return false;
        for (ItemStack donor : data.tools) if (safe(data,donor,state)
                && (donor.isCorrectToolForDrops(state) || candidate.getDestroySpeed(state) > 1
                && donor.getItem() instanceof TieredItem tiered
                && !state.is(tiered.getTier().getIncorrectBlocksForDrops()))) return true;
        return false;
    }
    private static int compare(Player player, BlockState state, MimeticToolData data,
                               int candidateIndex, int currentIndex) {
        int[] order = state == null ? data.combatOrder : data.miningOrder;
        for (int priority : order) {
            if (state != null && priority == ToolPriorities.STORAGE_ORDER)
                return Integer.compare(currentIndex,candidateIndex);
            double left = priorityValue(player, state, priority, data.tools.get(candidateIndex),data.marked(candidateIndex));
            double right = priorityValue(player, state, priority, data.tools.get(currentIndex),data.marked(currentIndex));
            int result = Double.compare(left, right);
            if (result != 0) return result;
        }
        return 0;
    }
    private static double priorityValue(Player player, BlockState state, int priority, ItemStack tool,boolean marked) {
        if (state == null) return switch (priority) {
            case 0 -> tool.is(ItemTags.SWORDS) ? 1 : 0;
            case 2 -> marked ? 1 : 0;
            default -> attribute(player, tool, Attributes.ATTACK_DAMAGE);
        };
        return switch (priority) {
            case 1 -> ToolAutoSwitchEnchants.level(tool, net.minecraft.world.item.enchantment.Enchantments.FORTUNE);
            case 2 -> silkValue(state,tool);
            case 3 -> marked ? 1 : 0;
            default -> effectiveMiningSpeed(player, tool, state);
        };
    }
    private static int silkValue(BlockState state,ItemStack tool) {
        if(state!=null && tool.getItem() instanceof ShearsItem &&
                (state.is(Blocks.COBWEB) || state.is(BlockTags.LEAVES)
                        || state.getBlock() instanceof net.neoforged.neoforge.common.IShearable)) return 1000;
        return ToolAutoSwitchEnchants.level(tool,net.minecraft.world.item.enchantment.Enchantments.SILK_TOUCH);
    }
    private static final class ToolAutoSwitchEnchants {
        static int level(ItemStack stack, net.minecraft.resources.ResourceKey<net.minecraft.world.item.enchantment.Enchantment> key) {
            var ench = stack.getOrDefault(DataComponents.ENCHANTMENTS, net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY);
            for (var entry : ench.entrySet()) if (entry.getKey().is(key)) return entry.getIntValue();
            return 0;
        }
    }
    public static double effectiveMiningSpeed(Player player, ItemStack tool, BlockState state) {
        double speed = tool.getDestroySpeed(state);
        return speed > 1 ? speed + attribute(player, tool, Attributes.MINING_EFFICIENCY) : speed;
    }
    private static double attribute(Player player, ItemStack stack, Holder<Attribute> kind) {
        double base = player.getAttribute(kind) == null ? 0 : player.getAttributeBaseValue(kind);
        double[] amounts = {0, 0, 1};
        stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
            if (!attribute.equals(kind)) return;
            switch (modifier.operation()) {
                case ADD_VALUE -> amounts[0] += modifier.amount();
                case ADD_MULTIPLIED_BASE -> amounts[1] += modifier.amount();
                case ADD_MULTIPLIED_TOTAL -> amounts[2] *= 1 + modifier.amount();
            }
        });
        return (base + amounts[0]) * (1 + amounts[1]) * amounts[2];
    }
    private static String attributeId(Holder<Attribute> attribute) {
        return attribute.unwrapKey().map(key -> key.location().toString()).orElse("");
    }
    public static List<Holder<Attribute>> availableAttributes(MimeticToolData data) {
        ArrayList<Holder<Attribute>> result = new ArrayList<>();
        for (ItemStack tool : data.tools) for (var entry : tool.getAttributeModifiers().modifiers()) {
            Holder<Attribute> attribute = entry.attribute();
            if (attribute.equals(Attributes.ATTACK_DAMAGE) || attribute.equals(Attributes.ATTACK_SPEED)
                    || !entry.slot().test(EquipmentSlot.MAINHAND) || attributeId(attribute).isEmpty()
                    || result.contains(attribute)) continue;
            result.add(attribute);
        }
        result.sort(Comparator.comparing(MimeticToolRuntime::attributeId));
        return result;
    }
    private static boolean safe(MimeticToolData data, ItemStack tool, BlockState state) {
        return MimeticToolSafety.safe(data, tool, state == null
                ? MimeticToolSafety.attackCost(tool) : MimeticToolSafety.miningCost(tool));
    }
}
