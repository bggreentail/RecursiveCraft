package dev.recursivecraft.integration.ae2;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEFluidKey;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.material.Fluid;

/**
 * Normalizes the common Forge/NeoForge experience fluids to vanilla experience
 * points. Ender IO, Industrial Foregoing, Mob Grinding Utils, CoFH and
 * PneumaticCraft all publish their fluid in {@code c:experience}; their common
 * conversion is 20 mB per vanilla experience point.
 */
public final class ExperienceFluidCompat {
    public static final long MILLIBUCKETS_PER_POINT = 20L;
    private static final TagKey<Fluid> EXPERIENCE = TagKey.create(
            Registries.FLUID, ResourceLocation.fromNamespaceAndPath("c", "experience"));
    private static final List<ResourceLocation> PREFERRED = List.of(
            id("enderio", "fluid_xp_juice_still"),
            id("industrialforegoing", "essence"),
            id("mob_grinding_utils", "fluid_xp"),
            id("pneumaticcraft", "memory_essence"),
            id("cofh_core", "experience"));

    private ExperienceFluidCompat() { }

    public static long storedPoints(IGrid grid) {
        long points = 0;
        for (var entry : grid.getStorageService().getInventory().getAvailableStacks()) {
            if (entry.getKey() instanceof AEFluidKey key
                    && isExperience(key.getFluid()) && entry.getLongValue() > 0) {
                points = saturatedAdd(points,
                        entry.getLongValue() / MILLIBUCKETS_PER_POINT);
            }
        }
        return points;
    }

    public static boolean canConsume(IGrid grid, long points, ServerPlayer player) {
        if (points <= 0) return true;
        long fromNetwork = Math.min(points, storedPoints(grid));
        return fromNetwork >= points
                || fromNetwork + currentPlayerPoints(player) >= points;
    }

    /** Consumes exactly {@code points}, using ME fluid before player XP. */
    public static boolean consume(IGrid grid, long points, ServerPlayer player) {
        if (points <= 0) return true;
        if (!canConsume(grid, points, player)) return false;
        long remaining = points;
        for (StoredFluid stored : storedFluids(grid)) {
            if (remaining <= 0) break;
            long requested = remaining > Long.MAX_VALUE / MILLIBUCKETS_PER_POINT
                    ? Long.MAX_VALUE : remaining * MILLIBUCKETS_PER_POINT;
            long wanted = Math.min(stored.amount(), requested);
            // Preserve fractional fluid that cannot represent a complete XP point.
            wanted -= wanted % MILLIBUCKETS_PER_POINT;
            if (wanted <= 0) continue;
            long extracted = AeStorageAccess.extractUnpowered(
                    grid, stored.key(), wanted, false, IActionSource.ofPlayer(player));
            remaining -= extracted / MILLIBUCKETS_PER_POINT;
        }
        if (remaining > 0) player.giveExperiencePoints(-(int) remaining);
        return true;
    }

    /** Extracts complete vanilla XP points from compatible ME fluids. */
    public static long extractPoints(IGrid grid, long points, IActionSource source) {
        if (points <= 0) return 0;
        long remaining = points;
        long extractedPoints = 0;
        for (StoredFluid stored : storedFluids(grid)) {
            if (remaining <= 0) break;
            long requestMb = remaining > Long.MAX_VALUE / MILLIBUCKETS_PER_POINT
                    ? Long.MAX_VALUE : remaining * MILLIBUCKETS_PER_POINT;
            long wanted = Math.min(stored.amount(), requestMb);
            wanted -= wanted % MILLIBUCKETS_PER_POINT;
            if (wanted <= 0) continue;
            long extracted = AeStorageAccess.extractUnpowered(
                    grid, stored.key(), wanted, false, source);
            long pointsTaken = extracted / MILLIBUCKETS_PER_POINT;
            extractedPoints += pointsTaken;
            remaining -= pointsTaken;
        }
        return extractedPoints;
    }

    /** Current spendable XP, unlike totalExperience which can represent lifetime gain. */
    public static long currentPlayerPoints(ServerPlayer player) {
        int level = Math.max(0, player.experienceLevel);
        long base = dev.recursivecraft.runtime.ExperienceMath.pointsForLevel(level);
        long withinLevel = Math.round(Math.max(0.0F, player.experienceProgress)
                * player.getXpNeededForNextLevel());
        return Math.max(0L, base + withinLevel);
    }

    /** Vanilla adds/subtracts floats across levels: 30 can become 29 + 0.999999.
     * Normalize the integer XP actually present, never grant the requested target. */
    public static void normalizePlayerPoints(ServerPlayer player) {
        long points=currentPlayerPoints(player);
        if(points>dev.recursivecraft.runtime.ExperienceMath.pointsForLevel(dev.recursivecraft.runtime.ExperienceMath.MAX_LEVEL))return;
        int level=dev.recursivecraft.runtime.ExperienceMath.levelForPoints(points);
        player.experienceLevel=level;
        player.experienceProgress=(float)(points-dev.recursivecraft.runtime.ExperienceMath.pointsForLevel(level))/player.getXpNeededForNextLevel();
    }

    /** Inserts XP as the first installed {@code c:experience} fluid. */
    public static long insertPoints(
            IGrid grid, long points, boolean simulate, IActionSource source) {
        if (points <= 0) return 0;
        Fluid fluid = preferredFluid();
        if (fluid == null) return 0;
        long requested = points > Long.MAX_VALUE / MILLIBUCKETS_PER_POINT
                ? Long.MAX_VALUE : points * MILLIBUCKETS_PER_POINT;
        AEFluidKey key = AEFluidKey.of(fluid);
        long accepted = AeStorageAccess.insertUnpowered(grid, key, requested, true, source);
        accepted -= accepted % MILLIBUCKETS_PER_POINT;
        if (simulate || accepted <= 0) return accepted / MILLIBUCKETS_PER_POINT;
        long inserted = AeStorageAccess.insertUnpowered(grid, key, accepted, false, source);
        return inserted / MILLIBUCKETS_PER_POINT;
    }

    public static boolean hasCompatibleFluid() {
        return preferredFluid() != null;
    }

    private static List<StoredFluid> storedFluids(IGrid grid) {
        List<StoredFluid> result = new ArrayList<>();
        for (var entry : grid.getStorageService().getInventory().getAvailableStacks()) {
            if (entry.getKey() instanceof AEFluidKey key
                    && isExperience(key.getFluid()) && entry.getLongValue() > 0) {
                result.add(new StoredFluid(key, entry.getLongValue()));
            }
        }
        result.sort(Comparator.comparingInt(value -> preference(value.key().getFluid())));
        return result;
    }

    private static Fluid preferredFluid() {
        for (ResourceLocation id : PREFERRED) {
            Fluid fluid = BuiltInRegistries.FLUID.getOptional(id).orElse(null);
            if (fluid != null && isExperience(fluid)) return fluid;
        }
        for (Fluid fluid : BuiltInRegistries.FLUID) {
            if (isExperience(fluid)) return fluid;
        }
        return null;
    }

    public static boolean isExperience(Fluid fluid) {
        return fluid != null && BuiltInRegistries.FLUID.wrapAsHolder(fluid).is(EXPERIENCE);
    }

    private static int preference(Fluid fluid) {
        ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid);
        int index = PREFERRED.indexOf(id);
        return index < 0 ? PREFERRED.size() : index;
    }

    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    private static long saturatedAdd(long left, long right) {
        return left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right;
    }

    private record StoredFluid(AEFluidKey key, long amount) { }
}
