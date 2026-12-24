package dev.recursivecraft.mixin;
import dev.recursivecraft.runtime.TouhouAltarAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
/** Observe successful vanilla spawn (including lightning), without changing world insertion. */
@Mixin(ServerLevel.class)
abstract class TouhouAltarWorldSpawnMixin {
    @Inject(method={"addFreshEntity","tryAddFreshEntityWithPassengers"},at=@At("RETURN"))
    private void recursivecraft$receipt(Entity entity,CallbackInfoReturnable<Boolean> cir){if(cir.getReturnValueZ())TouhouAltarAccess.recordWorldSpawn((ServerLevel)(Object)this,entity);}
}
