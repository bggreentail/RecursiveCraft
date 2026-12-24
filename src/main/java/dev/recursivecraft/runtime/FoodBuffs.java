package dev.recursivecraft.runtime;

import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.item.ThrowablePotionItem;

/** Reads declared food and drinkable potion effects without running use callbacks. */
public final class FoodBuffs {
    private FoodBuffs() { }
    public static boolean isDrinkablePotion(ItemStack stack) {
        return !stack.isEmpty() && !(stack.getItem() instanceof ThrowablePotionItem)
                && stack.getUseAnimation() == UseAnim.DRINK
                && stack.has(DataComponents.POTION_CONTENTS);
    }
    public static boolean isConsumable(ItemStack stack, LivingEntity player) {
        return !stack.isEmpty() && (stack.getFoodProperties(player) != null || isDrinkablePotion(stack));
    }
    /** Ordinary food filters stay food-only; BUFF samples also accept drinkable potions. */
    public static boolean acceptsSample(ItemStack stack, LivingEntity player, boolean buff) {
        return !stack.isEmpty() && (buff ? !maintainable(stack, player).isEmpty() : stack.getFoodProperties(player) != null);
    }
    public static boolean permitsUse(ItemStack stack, LivingEntity player, boolean explicitBuff, boolean avoidHarmful) {
        return (explicitBuff ? isConsumable(stack, player) : !stack.isEmpty() && stack.getFoodProperties(player) != null)
                && (!avoidHarmful || all(stack, player).stream().noneMatch(e ->
                    e.getEffect().value().getCategory() == MobEffectCategory.HARMFUL));
    }
    public static List<MobEffectInstance> all(ItemStack stack, LivingEntity player) {
        if (!isConsumable(stack, player)) return List.of();
        var effects = new ArrayList<MobEffectInstance>();
        var food = stack.getFoodProperties(player);
        if (food != null) food.effects().stream().filter(e -> e.probability() > 0).forEach(e -> effects.add(e.effect()));
        if (isDrinkablePotion(stack)) stack.get(DataComponents.POTION_CONTENTS).getAllEffects()
                .forEach(e -> effects.add(new MobEffectInstance(e)));
        var stew = stack.get(DataComponents.SUSPICIOUS_STEW_EFFECTS);
        if (stew != null) stew.effects().forEach(e -> effects.add(new MobEffectInstance(e.effect(), e.duration())));
        if (food != null) Sushi.read(stack, effects);
        return List.copyOf(effects);
    }
    public static List<MobEffectInstance> maintainable(ItemStack stack, LivingEntity player) {
        var byId = new LinkedHashMap<String, MobEffectInstance>();
        for (var effect : all(stack, player)) {
            if (effect.getEffect().value().getCategory() != MobEffectCategory.BENEFICIAL
                    || effect.getEffect().value().isInstantenous() || effect.getDuration() == 0) continue;
            byId.merge(id(effect), effect, (a, b) -> a.getAmplifier() >= b.getAmplifier() ? a : b);
        }
        return List.copyOf(byId.values());
    }
    public static String id(MobEffectInstance effect) {
        return BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect().value()).toString();
    }
    public static boolean missing(LivingEntity player, List<String> targets) {
        return targets.stream().anyMatch(id -> {
            var key = net.minecraft.resources.ResourceLocation.tryParse(id);
            if (key == null) return true;
            var effect = BuiltInRegistries.MOB_EFFECT.getHolder(key).orElse(null);
            return effect == null || !player.hasEffect(effect);
        });
    }
    /** Optional integration: no client classes or hard dependency on SushiGoCrafting. */
    private static final class Sushi {
        private static Class<?> foodType;
        private static java.lang.reflect.Constructor<?> constructor;
        private static java.lang.reflect.Method getter;
        static {
            if (net.neoforged.fml.ModList.get() != null && net.neoforged.fml.ModList.get().isLoaded("sushigocrafting")) try {
                foodType = Class.forName("com.buuz135.sushigocrafting.item.FoodItem");
                var info = Class.forName("com.buuz135.sushigocrafting.item.FoodItem$Info");
                constructor = info.getConstructor(ItemStack.class, boolean.class);
                getter = info.getMethod("getEffectInstances");
            } catch (ReflectiveOperationException failure) {
                dev.recursivecraft.RecursiveCraftMod.LOGGER.error("Sushi food effect adapter unavailable", failure);
                foodType = null;
            }
        }
        static void read(ItemStack stack, List<MobEffectInstance> effects) {
            if (foodType == null || !foodType.isInstance(stack.getItem())) return;
            try {
                for (Object value : (List<?>)getter.invoke(constructor.newInstance(stack, true)))
                    if (value instanceof MobEffectInstance effect) effects.add(new MobEffectInstance(effect));
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Cannot read sushi effects", failure);
            }
        }
    }
}
