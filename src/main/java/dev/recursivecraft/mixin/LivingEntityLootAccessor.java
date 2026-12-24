package dev.recursivecraft.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Invoke virtual death loot only; never die(), award world XP or publish a mob. */
@Mixin(LivingEntity.class)
public interface LivingEntityLootAccessor {
    @Accessor("lastHurtByPlayerTime") void recursivecraft$setPlayerHitTime(int ticks);
    @Invoker("dropCustomDeathLoot") void recursivecraft$customLoot(ServerLevel level,DamageSource source,boolean hitByPlayer);
    @Invoker("dropEquipment") void recursivecraft$equipmentLoot();
}
