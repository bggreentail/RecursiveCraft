package dev.recursivecraft.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.recursivecraft.runtime.MimeticChainAttack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import java.util.List;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import net.neoforged.neoforge.event.entity.player.SweepAttackEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Player.class)
public abstract class MimeticChainPlayerMixin {
    @WrapMethod(method="attack", require=1)
    private void recursivecraft$attack(Entity target, Operation<Void> original) {
        MimeticChainAttack.attackScope((Player)(Object)this, target, () -> original.call(target));
    }
    @WrapOperation(method="attack", at=@At(value="INVOKE", target="Lnet/neoforged/neoforge/common/CommonHooks;fireCriticalHit(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;ZF)Lnet/neoforged/neoforge/event/entity/player/CriticalHitEvent;", remap=false), require=1)
    private CriticalHitEvent recursivecraft$critical(Player player, Entity target, boolean critical, float multiplier,
                                                    Operation<CriticalHitEvent> original) {
        CriticalHitEvent event = original.call(player, target, critical, multiplier);
        MimeticChainAttack.critical(player, event); return event;
    }
    @WrapOperation(method="attack", at=@At(value="INVOKE", target="Lnet/neoforged/neoforge/common/CommonHooks;fireSweepAttack(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/entity/Entity;Z)Lnet/neoforged/neoforge/event/entity/player/SweepAttackEvent;", remap=false), require=1)
    private SweepAttackEvent recursivecraft$sweepDecision(Player player, Entity target, boolean sweeping,
                                                          Operation<SweepAttackEvent> original) {
        SweepAttackEvent event = original.call(player, target, sweeping);
        MimeticChainAttack.sweepDecision(player, event); return event;
    }
    @WrapOperation(method="attack", at=@At(value="INVOKE", target="Lnet/minecraft/world/entity/Entity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"), require=1)
    private boolean recursivecraft$primary(Entity target, DamageSource source, float damage, Operation<Boolean> original) {
        return MimeticChainAttack.primaryHit((Player)(Object)this, target, source, damage,
                (replacement, amount) -> original.call(target, replacement, amount));
    }
    @WrapOperation(method="attack", at=@At(value="INVOKE", target="Lnet/minecraft/world/entity/LivingEntity;hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z"), require=1)
    private boolean recursivecraft$sweep(LivingEntity target, DamageSource source, float damage, Operation<Boolean> original) {
        return MimeticChainAttack.sweepHit((Player)(Object)this, target, source, damage,
                (replacement, amount) -> original.call(target, replacement, amount));
    }
    @WrapOperation(method="attack", at=@At(value="INVOKE", target="Lnet/minecraft/world/level/Level;getEntitiesOfClass(Ljava/lang/Class;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"), require=1)
    private <T extends Entity> List<T> recursivecraft$sweepTargets(Level level, Class<T> type, AABB area, Operation<List<T>> original) {
        return MimeticChainAttack.sweepTargets((Player)(Object)this, original.call(level, type, area));
    }
    @Inject(method="getAttackStrengthScale", at=@At("HEAD"), cancellable=true, require=1)
    private void recursivecraft$strength(float partial, CallbackInfoReturnable<Float> result) {
        Float strength = MimeticChainAttack.secondaryStrength((Player)(Object)this);
        if (strength != null) result.setReturnValue(strength);
    }
}
