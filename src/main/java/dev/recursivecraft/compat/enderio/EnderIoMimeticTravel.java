package dev.recursivecraft.compat.enderio;

import com.enderio.enderio.config.base.BaseConfig;
import com.enderio.enderio.content.travel.TravelHandler;
import com.enderio.enderio.content.travel.TravelStaffItem;
import com.enderio.enderio.init.EIODataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Loaded only behind MimeticTravel.nativeAvailable; shared signatures have no optional types. */
public final class EnderIoMimeticTravel {
    private EnderIoMimeticTravel() { }
    public static void marker(ItemStack host, boolean active) {
        if (active) host.set(EIODataComponents.TRAVEL_ITEM, true);
        else host.remove(EIODataComponents.TRAVEL_ITEM);
    }
    public static InteractionResult use(ItemStack host, Level level, Player player) {
        boolean target = player.isShiftKeyDown() || TravelHandler.getTeleportAnchorTarget(player).isPresent()
                || TravelHandler.getInteractionTarget(player).isPresent();
        if (!target) return InteractionResult.PASS;
        if (player.getCooldowns().isOnCooldown(host.getItem())) return InteractionResult.FAIL;
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse("enderio:staff_of_travelling"));
        if (!(item instanceof TravelStaffItem staff) || !staff.performAction(host.getItem(), level, player))
            return InteractionResult.FAIL;
        // Remote interaction uses the native staff's own cooldown item; cover the host too.
        player.getCooldowns().addCooldown(host.getItem(), BaseConfig.COMMON.ITEMS.TRAVELLING_BLINK_DISABLED_TIME.get());
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
