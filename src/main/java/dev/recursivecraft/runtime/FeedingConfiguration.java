package dev.recursivecraft.runtime;

import dev.recursivecraft.content.*;
import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** Validated rule edits shared by cursor and JEI sample entry points. */
public final class FeedingConfiguration {
    private FeedingConfiguration() { }
    public static boolean add(ServerPlayer p, NetworkLinkerUpgradeData data, ItemStack stack) {
        if (stack.isEmpty()) return false;
        var effects = FoodBuffs.maintainable(stack, p);
        if (effects.isEmpty()) { FeedingService.notice(p, "buff_unsupported"); return false; }
        String wire = CraftResource.item(stack.copyWithCount(1)).wire();
        if (wire.length() > 4096) return false;
        var rules = new ArrayList<>(data.feedBuffRules());
        if (rules.stream().anyMatch(r -> r.food().equals(wire))) return true;
        if (rules.size() >= FeedingBuffRule.LIMIT) { FeedingService.notice(p, "full"); return false; }
        // One explicit target by default; opening the editor lets the player select others.
        rules.add(new FeedingBuffRule(wire, List.of(FoodBuffs.id(effects.getFirst())), true));
        data.setFeedBuffRules(rules); return true;
    }
    public static boolean edit(ServerPlayer p, NetworkLinkerUpgradeData data, String action, String value, int index) {
        if (action.equals("feed_buff")) { data.setFeedBuffEnabled(index != 0); FeedingService.clearBuffRetries(data); return true; }
        if (action.equals("feed_totem")) { data.setFeedTotemEnabled(index != 0); return true; }
        if (action.equals("feed_buff_add")) {
            var resource = CraftResource.parse(value);
            return resource != null && resource.kind() == CraftResource.Kind.ITEM && add(p, data, resource.itemStack(p.registryAccess()));
        }
        var rules = new ArrayList<>(data.feedBuffRules());
        if (action.equals("feed_buff_order")) {
            try {
                var order = Arrays.stream(value.split(",")).map(Integer::parseInt).toList();
                if (order.size() != rules.size() || new HashSet<>(order).size() != rules.size()
                        || order.stream().anyMatch(i -> i < 0 || i >= rules.size())) return false;
                data.setFeedBuffRules(order.stream().map(rules::get).toList()); return true;
            } catch (NumberFormatException ignored) { return false; }
        }
        if (index < 0 || index >= rules.size()) return false;
        var rule = rules.get(index);
        switch (action) {
            case "feed_buff_toggle" -> rules.set(index, rule.enabled(!rule.enabled()));
            case "feed_buff_remove" -> rules.remove(index);
            case "feed_buff_effect" -> {
                var resource = CraftResource.parse(rule.food());
                if (resource == null) return false;
                var choices = FoodBuffs.maintainable(resource.itemStack(p.registryAccess()), p).stream().map(FoodBuffs::id).toList();
                if (!choices.contains(value)) return false;
                var targets = new ArrayList<>(rule.effects());
                if (targets.contains(value)) { if (targets.size() == 1) return false; targets.remove(value); }
                else if (targets.size() < 16) targets.add(value);
                rules.set(index, new FeedingBuffRule(rule.food(), targets, rule.enabled()));
            }
            default -> { return false; }
        }
        data.setFeedBuffRules(rules); FeedingService.clearBuffRetries(data); return true;
    }
}
