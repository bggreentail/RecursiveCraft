package dev.recursivecraft.runtime;

import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import dev.recursivecraft.content.*;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** A short attack/retaliation window prevents missed swings from mining blocks. */
@EventBusSubscriber(modid="recursivecraft")
public final class ToolCombatGuard {
    private static final Map<Player,Long> UNTIL=java.util.Collections.synchronizedMap(new WeakHashMap<>());
    public static final int PROTECTION_TICKS = 40;
    public static void engage(Player player){UNTIL.put(player,player.level().getGameTime()+PROTECTION_TICKS);}
    public static boolean active(Player player){
        if(UNTIL.getOrDefault(player,0L)<=player.level().getGameTime())return false;
        var held = player.getMainHandItem();
        if (held.is(ModContent.MIMETIC_TOOL.get()))
            return MimeticToolData.load(held, player.registryAccess()).combatLock;
        for(var stack:player.getInventory().items)if(stack.is(ModContent.NETWORK_LINKER.get())
                &&NetworkLinkerUpgradeData.load(stack).has(NetworkLinkerUpgradeData.Upgrade.TOOLS)) {
            if(ToolManagementData.load(stack,player.registryAccess()).combatLock)return true;
        }
        return false;
    }
    @SubscribeEvent public static void hurt(LivingIncomingDamageEvent event){
        if(event.getEntity() instanceof Player player&&event.getSource().getEntity() instanceof net.minecraft.world.entity.LivingEntity)engage(player);
    }
}
