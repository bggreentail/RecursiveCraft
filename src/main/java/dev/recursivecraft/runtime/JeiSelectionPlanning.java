package dev.recursivecraft.runtime;

import dev.recursivecraft.content.ModContent;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** One planning-only mother node for the items selected in JEI. */
public final class JeiSelectionPlanning {
    public static final String FAMILY = "recursivecraft:jei_selection";
    public static final long MAX_GOAL_AMOUNT = 1_000_000_000_000L;
    private static final ResourceLocation TARGET_ID = ResourceLocation.fromNamespaceAndPath(
            "recursivecraft", "jei_selection");
    private static final ResourceLocation RECIPE = ResourceLocation.fromNamespaceAndPath(
            "recursivecraft", "jei_selection");
    private static final Map<net.minecraft.server.MinecraftServer, Map<UUID, List<Goal>>> GOALS =
            new java.util.WeakHashMap<>();

    private JeiSelectionPlanning() { }

    public record Goal(CraftResource resource, long amount) { }

    public static CraftResource target() { return CraftResource.item(ModContent.JEI_SELECTION.get()); }

    public static boolean isTarget(CraftResource resource) {
        return resource != null && resource.kind() == CraftResource.Kind.ITEM
                && TARGET_ID.equals(resource.id()) && resource.variant().isEmpty();
    }

    public static boolean set(ServerPlayer player, List<Goal> requested) {
        if (requested == null || requested.isEmpty() || requested.size() > 128) return false;
        Map<CraftResource, Long> merged = new LinkedHashMap<>();
        for (Goal goal : requested) {
            if (goal == null || goal.resource() == null
                    || goal.amount() < 1 || goal.amount() > MAX_GOAL_AMOUNT
                    || goal.resource().kind() == CraftResource.Kind.ITEM
                            && goal.resource().itemStack(player.registryAccess()).isEmpty()
                    || isTarget(goal.resource())) return false;
            try { merged.merge(goal.resource(), goal.amount(), Math::addExact); }
            catch (ArithmeticException overflow) { return false; }
        }
        if (merged.values().stream().anyMatch(amount -> amount > MAX_GOAL_AMOUNT)) return false;
        int highest=merged.keySet().stream().map(MimeticUpgradePlanning::upgrade).filter(java.util.Objects::nonNull)
                .mapToInt(value->value.chainStage).max().orElse(0);
        for(var entry:merged.entrySet()) if((UpgradePlanning.upgrade(entry.getKey())!=null
                || MimeticUpgradePlanning.upgrade(entry.getKey())!=null) && entry.getValue()!=1) return false;
        merged.keySet().removeIf(value->{var upgrade=MimeticUpgradePlanning.upgrade(value);
            return upgrade!=null && upgrade.chainStage>0 && upgrade.chainStage<highest;});
        GOALS.computeIfAbsent(player.server, ignored -> new java.util.HashMap<>())
                .put(player.getUUID(), merged.entrySet().stream()
                .map(entry -> new Goal(entry.getKey(), entry.getValue())).toList());
        return true;
    }

    static ExternalRecipeSnapshot snapshot(ServerPlayer player, CraftResource output) {
        if (!isTarget(output)) return null;
        List<Goal> goals = GOALS.getOrDefault(player.server, Map.of()).get(player.getUUID());
        if (goals == null || goals.isEmpty()) return null;
        return new ExternalRecipeSnapshot(RECIPE, FAMILY, output, 1,
                goals.stream().map(goal -> new ExternalRecipeSnapshot.Ingredient(
                        List.of(goal.resource()), goal.amount())).toList());
    }
}
