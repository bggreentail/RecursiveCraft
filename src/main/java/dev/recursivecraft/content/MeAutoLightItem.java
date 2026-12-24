package dev.recursivecraft.content;

import appeng.api.implementations.blockentities.IWirelessAccessPoint;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.runtime.AutoLightService;
import java.util.List;
import java.util.function.BiConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** Inventory/curio utility that automatically places a configured light source. */
public final class MeAutoLightItem extends Item {
    /** Filled by the client bootstrap; keeps client screen classes off dedicated servers. */
    public static BiConsumer<InteractionHand, ItemStack> CLIENT_OPEN_SCREEN = (hand, stack) -> {};
    private static final String ENABLED = "auto_light_enabled";
    private static final String USE_AE = "auto_light_use_ae";
    private static final String LIGHT = "auto_light_item";

    public MeAutoLightItem(Properties properties) { super(properties.stacksTo(1)); }

    public static boolean enabled(ItemStack stack) { return false; }
    public static boolean useAe(ItemStack stack) { return flag(stack, USE_AE, true); }
    public static ResourceLocation light(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        ResourceLocation value = data == null ? null
                : ResourceLocation.tryParse(data.copyTag().getString(LIGHT));
        return value == null ? ResourceLocation.withDefaultNamespace("torch") : value;
    }

    public static void configure(ItemStack stack, boolean enabled, boolean useAe, ResourceLocation light) {
        CompoundTag tag = PoweredUtilityData.customTag(stack);
        tag.putBoolean(ENABLED, enabled);
        tag.putBoolean(USE_AE, useAe);
        tag.putString(LIGHT, light.toString());
        PoweredUtilityData.customTag(stack, tag);
    }

    private static boolean flag(ItemStack stack, String key, boolean fallback) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return fallback;
        CompoundTag tag = data.copyTag();
        return tag.contains(key) ? tag.getBoolean(key) : fallback;
    }

    @Override public void inventoryTick(
            ItemStack stack, Level level, Entity entity, int slotId, boolean selected) {
        if (!level.isClientSide() && entity instanceof ServerPlayer player) {
            // Retained as a legacy item ID only; lighting now belongs to the terminal.
        }
    }

    @Override public InteractionResultHolder<ItemStack> use(
            Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        player.displayClientMessage(Component.literal("自动光源已并入终端：使用灯笼合成照明升级"), true);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (context.getPlayer() != null) context.getPlayer().displayClientMessage(
                Component.literal("自动光源已并入终端：使用灯笼合成照明升级"), true);
        return InteractionResult.SUCCESS;
    }

    @Override public boolean isFoil(ItemStack stack) { return enabled(stack); }

    @Override public void appendHoverText(
            ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("已停用：请使用终端 + 灯笼合成照明升级").withStyle(ChatFormatting.GRAY));
    }
}
