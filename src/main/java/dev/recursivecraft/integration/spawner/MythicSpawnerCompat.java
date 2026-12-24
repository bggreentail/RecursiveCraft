package dev.recursivecraft.integration.spawner;

import dev.recursivecraft.RecursiveCraftMod;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

/**
 * Reflection-only bridge for Apothic Spawners and the legacy Apotheosis
 * spawner module. Keeping foreign classes out of signatures allows this mod
 * to run normally when neither implementation is installed.
 */
public final class MythicSpawnerCompat {
    public static final String MOD_ID = "apothic_spawners";
    public static final String LEGACY_MOD_ID = "apotheosis";

    private MythicSpawnerCompat() {
    }

    public static boolean isLoaded() {
        return ModList.get().isLoaded(MOD_ID) || ModList.get().isLoaded(LEGACY_MOD_ID);
    }

    public static List<ModifierRule> readRules(Level level) {
        if (level == null || !isLoaded()) return List.of();
        List<ModifierRule> result = new ArrayList<>();
        for (RecipeHolder<?> holder : level.getRecipeManager().getOrderedRecipes()) {
            Object recipe = holder.value();
            String className = recipe.getClass().getName().toLowerCase(Locale.ROOT);
            if (!className.contains("spawner") || !className.contains("modifier")) continue;
            try {
                Ingredient main = cast(invokeAny(recipe,
                        "mainHand", "mainhand", "getMainHand", "getMainhand",
                        "getMainhandInput", "getMainHandInput"), Ingredient.class);
                if (main == null || main.isEmpty()) continue;
                Optional<Ingredient> offhand = optionalIngredient(invokeAny(recipe,
                        "offHand", "offhand", "getOffHand", "getOffhand",
                        "getOffhandInput", "getOffHandInput"));
                boolean consumesOffhand = Boolean.TRUE.equals(invokeAny(recipe,
                        "consumesOffhand", "doesConsumeOffhand", "consumeOffhand"));
                Object changesObject = invokeAny(recipe,
                        "statModifiers", "modifiers", "statChanges", "getStatModifiers");
                if (!(changesObject instanceof Iterable<?> changes)) continue;
                List<StatChange> parsed = new ArrayList<>();
                for (Object change : changes) {
                    StatChange value = readChange(change);
                    if (value != null) parsed.add(value);
                }
                if (!parsed.isEmpty()) {
                    result.add(new ModifierRule(
                            holder.id(), main, offhand, consumesOffhand, List.copyOf(parsed)));
                }
            } catch (ReflectiveOperationException | RuntimeException exception) {
                RecursiveCraftMod.LOGGER.debug(
                        "Unable to inspect spawner modifier {} ({})",
                        holder.id(), recipe.getClass().getName(), exception);
            }
        }
        return List.copyOf(result);
    }

    private static StatChange readChange(Object change) throws ReflectiveOperationException {
        Object stat = invokeAny(change, "stat", "getStat");
        if (stat == null) return null;
        Object idObject = invokeAny(stat, "getId", "id");
        ResourceLocation id = idObject instanceof ResourceLocation location
                ? location : ResourceLocation.tryParse(String.valueOf(idObject));
        if (id == null) return null;
        StatKey key = StatKey.byPath(id.getPath());
        if (key == null) return null;
        Object rawValue = invokeAny(change, "value", "getValue");
        int value = key.toStorage(rawValue);
        Integer minimum = optionalNumber(invokeAny(change, "min", "minimum", "getMin"), key);
        Integer maximum = optionalNumber(invokeAny(change, "max", "maximum", "getMax"), key);
        Object rawMode = invokeAny(change, "mode", "getMode");
        boolean set = rawMode != null && rawMode.toString().toLowerCase(Locale.ROOT).contains("set");
        return new StatChange(key, value, minimum, maximum, set);
    }

    private static Integer optionalNumber(Object value, StatKey key) {
        if (value instanceof Optional<?> optional) {
            return optional.map(key::toStorage).orElse(null);
        }
        return value == null ? null : key.toStorage(value);
    }

    private static Optional<Ingredient> optionalIngredient(Object value) {
        if (value instanceof Optional<?> optional) {
            Object nested = optional.orElse(null);
            return nested instanceof Ingredient ingredient && !ingredient.isEmpty()
                    ? Optional.of(ingredient) : Optional.empty();
        }
        return value instanceof Ingredient ingredient && !ingredient.isEmpty()
                ? Optional.of(ingredient) : Optional.empty();
    }

    private static Object invokeAny(Object target, String... names) throws ReflectiveOperationException {
        if (target == null) return null;
        for (String name : names) {
            try {
                Method method = target.getClass().getMethod(name);
                return method.invoke(target);
            } catch (NoSuchMethodException ignored) {
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + " " + Arrays.toString(names));
    }

    private static <T> T cast(Object value, Class<T> type) {
        return type.isInstance(value) ? type.cast(value) : null;
    }

    public record ModifierRule(
            ResourceLocation id,
            Ingredient mainHand,
            Optional<Ingredient> offHand,
            boolean consumesOffhand,
            List<StatChange> changes) {
    }

    public record StatChange(
            StatKey key, int value, Integer minimum, Integer maximum, boolean set) {
        public int apply(int current) {
            int next = set ? value : current + value;
            if (minimum != null) next = Math.max(minimum, next);
            if (maximum != null) next = Math.min(maximum, next);
            return key.clamp(next);
        }
    }

    /** Float percentages use thousandths internally; all other values are exact. */
    public enum StatKey {
        MIN_DELAY("min_delay", 200, 1, 72_000),
        MAX_DELAY("max_delay", 800, 1, 72_000),
        SPAWN_COUNT("spawn_count", 4, 1, 128),
        MAX_NEARBY("max_nearby_entities", 6, 1, 1_024),
        PLAYER_RANGE("req_player_range", 16, 0, 256),
        SPAWN_RANGE("spawn_range", 4, 1, 64),
        INITIAL_HEALTH("initial_health", 1_000, 1, 1_000),
        IGNORE_PLAYERS("ignore_players", 0, 0, 1),
        IGNORE_CONDITIONS("ignore_conditions", 0, 0, 1),
        REDSTONE_CONTROL("redstone_control", 0, 0, 1),
        IGNORE_LIGHT("ignore_light", 0, 0, 1),
        NO_AI("no_ai", 0, 0, 1),
        SILENT("silent", 0, 0, 1),
        YOUTHFUL("youthful", 0, 0, 1),
        BURNING("burning", 0, 0, 1),
        ECHOING("echoing", 0, 0, 16);

        private final String path;
        private final int defaultValue;
        private final int minimum;
        private final int maximum;

        StatKey(String path, int defaultValue, int minimum, int maximum) {
            this.path = path;
            this.defaultValue = defaultValue;
            this.minimum = minimum;
            this.maximum = maximum;
        }

        public String path() { return path; }
        public int defaultValue() { return defaultValue; }
        public int minimum() { return minimum; }
        public int maximum() { return maximum; }
        public boolean booleanValue() { return maximum == 1 && minimum == 0; }
        public int clamp(int value) { return Math.max(minimum, Math.min(maximum, value)); }

        int toStorage(Object value) {
            if (value instanceof Boolean bool) return bool ? 1 : 0;
            if (value instanceof Float || value instanceof Double) {
                return Math.round(((Number) value).floatValue() * 1_000F);
            }
            if (value instanceof Number number) return number.intValue();
            return Boolean.parseBoolean(String.valueOf(value)) ? 1 : 0;
        }

        public static StatKey byPath(String path) {
            for (StatKey key : values()) if (key.path.equals(path)) return key;
            return null;
        }
    }
}
