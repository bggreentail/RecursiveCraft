package dev.recursivecraft.mixin;
import dev.recursivecraft.runtime.TouhouAltarAccess;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Pseudo @Mixin(targets="com.github.tartaricacid.touhoulittlemaid.crafting.AltarRecipe",remap=false)
abstract class TouhouAltarOutputMixin {
    @Redirect(method={"spawnItem","rebornMaid"},at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),require=2)
    private boolean recursivecraft$spawn(ServerLevel level,Entity entity){return TouhouAltarAccess.add(level,entity,false);}
    @Redirect(method="spawnBoxMaid",at=@At(value="INVOKE",target="Lnet/minecraft/server/level/ServerLevel;tryAddFreshEntityWithPassengers(Lnet/minecraft/world/entity/Entity;)Z"),require=1)
    private boolean recursivecraft$box(ServerLevel level,Entity entity){return TouhouAltarAccess.add(level,entity,true);}
}
