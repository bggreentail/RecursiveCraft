package dev.recursivecraft.runtime;

import java.util.LinkedHashMap;
import java.util.Map;

/** Optional item-ID grouping that preserves recipe-defining components and explicit stages. */
final class ItemComponentMode {
    private static final String[] SEMANTIC_COMPONENTS = {
            "minecraft:potion_contents", "minecraft:suspicious_stew_effects",
            "minecraft:dyed_color", "minecraft:fireworks", "minecraft:firework_explosion"
    };

    private ItemComponentMode() { }

    static CraftResource key(CraftResource resource) {
        return canIgnore(resource)
                ? new CraftResource(CraftResource.Kind.ITEM, resource.id()) : resource;
    }

    /** Dynamic recipe results must not collapse into another effect, dye or firework variant. */
    static boolean canIgnore(CraftResource resource) {
        if (resource == null || resource.kind() != CraftResource.Kind.ITEM) return false;
        if (BeeResources.predicate(resource) || BeeResources.cage(resource)) return false;
        if (dev.recursivecraft.minecraft.DynamicCraftingRecipeSupport.inheritsComponents(resource.id())) return false;
        String id = resource.id().toString();
        if (id.equals("minecraft:potion") || id.equals("minecraft:splash_potion")
                || id.equals("minecraft:lingering_potion") || id.equals("minecraft:tipped_arrow")) return false;
        String variant = resource.variant();
        // Legacy resources encode a pure potion's registry ID directly.
        if (!variant.isEmpty() && net.minecraft.resources.ResourceLocation.tryParse(variant) != null) return false;
        return !variant.startsWith("components@") || !hasSemanticComponent(variant);
    }

    /** Inspect top-level patch keys, not names or nested cosmetic/custom data values. */
    private static boolean hasSemanticComponent(String variant) {
        int depth = 0;
        for (int i = "components@".length(); i < variant.length(); i++) {
            char c = variant.charAt(i);
            if (c == '{' || c == '[') depth++;
            else if (c == '}' || c == ']') depth--;
            else if (c == '"' || c == '\'') {
                int start = ++i;
                while (i < variant.length() && variant.charAt(i) != c) {
                    if (variant.charAt(i) == '\\') i++;
                    i++;
                }
                int end = i;
                int next = i + 1;
                while (next < variant.length() && Character.isWhitespace(variant.charAt(next))) next++;
                if (depth != 1 || next >= variant.length() || variant.charAt(next) != ':') continue;
                // A removal patch also carries meaning; it must not become a default stack.
                if (start < end && variant.charAt(start) == '!') start++;
                for (String component : SEMANTIC_COMPONENTS)
                    if (end - start == component.length()
                            && variant.regionMatches(start, component, 0, component.length())) return true;
            }
        }
        return false;
    }

    static boolean matches(CraftResource planned, CraftResource actual, boolean ignore) {
        return planned != null && actual != null && (planned.equals(actual)
                || BeeResources.matches(planned, actual)
                || ignore && planned.variant().isEmpty() && canIgnore(planned)
                && key(planned).equals(key(actual)));
    }

    static Map<CraftResource, Long> stock(Map<CraftResource, Long> source) {
        Map<CraftResource, Long> result = new LinkedHashMap<>();
        source.forEach((resource, amount) -> result.merge(key(resource), amount,
                (left, right) -> left > Long.MAX_VALUE - right ? Long.MAX_VALUE : left + right));
        return result;
    }

}
