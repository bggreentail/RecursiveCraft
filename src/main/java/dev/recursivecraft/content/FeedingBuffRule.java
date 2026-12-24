package dev.recursivecraft.content;

import java.util.List;

/** An exact food or drinkable potion sample and its selected persistent effects. */
public record FeedingBuffRule(String food, List<String> effects, boolean enabled) {
    public static final int LIMIT = 16;
    public FeedingBuffRule {
        effects = effects.stream().filter(s -> s != null && !s.isBlank() && s.length() <= 256).distinct().limit(16).toList();
    }
    public FeedingBuffRule enabled(boolean value) { return new FeedingBuffRule(food, effects, value); }
}
