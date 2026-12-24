package dev.recursivecraft.integration.spawner;

import dev.recursivecraft.mixin.LivingEntityLootAccessor;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.loot.*;
import net.minecraft.world.level.storage.loot.parameters.*;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.CommonHooks;

/** Shared scanner/simulator loot lifecycle on an entity which was never added to the world. */
public final class EntityLootSimulation {
    private static final Set<String> VARIANT_KEYS=Set.of("Variant","variant","Type","CatType","RabbitType",
            "Color","CollarColor","Size","IsBaby","VillagerData");
    private EntityLootSimulation() { }
    public static CompoundTag variantData(String variant) {
        var tag=new CompoundTag();
        for(String part:variant.split("\\|")) {
            int equal=part.indexOf('=');if(equal<1)continue;
            String key=part.substring(0,equal);if(!VARIANT_KEYS.contains(key))continue;
            try {var parsed=TagParser.parseTag("{"+key+":"+part.substring(equal+1)+"}");tag.put(key,parsed.get(key));}
            catch(com.mojang.brigadier.exceptions.CommandSyntaxException ignored) { }
        }
        return tag;
    }
    public static LivingEntity copyForPreview(LivingEntity original,String variant) {
        var created=original.getType().create(original.level());
        if(!(created instanceof LivingEntity copy))throw new IllegalArgumentException("Cannot create loot preview entity");
        copy.load(variantData(variant));copy.moveTo(original.position());
        copy.setRemainingFireTicks(original.getRemainingFireTicks());
        return copy;
    }
    public static List<ItemStack> roll(ServerLevel level,LivingEntity entity,Player killer,
            ResourceLocation root,LootTable table) {
        entity.setLastHurtByPlayer(killer);entity.setLastHurtByMob(killer);
        ((LivingEntityLootAccessor)entity).recursivecraft$setPlayerHitTime(100);
        entity.setHealth(0);
        DamageSource source=level.damageSources().playerAttack(killer);
        LootParams params=new LootParams.Builder(level)
                .withParameter(LootContextParams.THIS_ENTITY,entity)
                .withParameter(LootContextParams.ORIGIN,entity.position())
                .withParameter(LootContextParams.DAMAGE_SOURCE,source)
                .withParameter(LootContextParams.ATTACKING_ENTITY,killer)
                .withParameter(LootContextParams.DIRECT_ATTACKING_ENTITY,killer)
                .withParameter(LootContextParams.LAST_DAMAGE_PLAYER,killer)
                .withLuck(killer.getLuck()).create(LootContextParamSets.ENTITY);
        var access=(LivingEntityLootAccessor)entity;
        List<ItemEntity> drops=NativeEntityLootCapture.collect(entity::captureDrops,
                ()->{for(var stack:LootRollContext.roll(table,params,root,level.random))entity.spawnAtLocation(stack);},
                ()->access.recursivecraft$customLoot(level,source,true),access::recursivecraft$equipmentLoot,
                captured->CommonHooks.onLivingDrops(entity,source,captured,true));
        return drops.stream().map(ItemEntity::getItem).filter(stack->!stack.isEmpty()).map(ItemStack::copy).toList();
    }
}
