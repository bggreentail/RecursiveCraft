package dev.recursivecraft.content;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import dev.recursivecraft.integration.FurnaceHeatCompat;

/** Shared by the terminal filter, server validation, processing and JEI. */
public final class SmeltingHeat {
    private SmeltingHeat() {}

    public static int tier(ResourceLocation id) {
        if (id == null) return 0;
        String path = id.getPath();
        if (path.contains("furnace") || path.contains("smelter") || path.contains("smelting_factory") || path.equals("smoker")) return 6;
        if (id.equals(ResourceLocation.withDefaultNamespace("dragon_breath"))) return 5;
        if (id.equals(ResourceLocation.withDefaultNamespace("magma_block"))) return 4;
        if (path.contains("lava")) return 3;
        if (path.contains("campfire")) return 2;
        if (path.contains("torch")) return 1;
        return 0;
    }

    public static int bonus(ResourceLocation id) {
        int tier = tier(id);
        return tier == 0 || tier == 6 ? 0 : 6 * (1 << (tier - 1));
    }

    public static int tier(ItemStack stack) {
        if(FurnaceHeatCompat.isFurnace(stack))return 6;
        int value=tier(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
        return value==6?0:value;
    }

    public static double bonus(ItemStack stack) {
        return bonus(stack, null);
    }
    public static double bonus(ItemStack stack, net.minecraft.world.level.Level level) {
        if(tier(stack)==6)return FurnaceHeatCompat.profile(stack,level).speed();
        return bonus(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }
}
