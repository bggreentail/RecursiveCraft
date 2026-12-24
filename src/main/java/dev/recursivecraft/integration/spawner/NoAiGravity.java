package dev.recursivecraft.integration.spawner;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** NoAI disables normal travel; restore vertical physics, including existing NoAI mobs. */
@EventBusSubscriber(modid="recursivecraft")
public final class NoAiGravity {
    private static final String TAG="recursivecraft_no_ai_gravity";
    private NoAiGravity() { }
    public static void configure(Mob mob,boolean noAi) {
        mob.setNoAi(noAi);
        if(noAi) {mob.setNoGravity(false);mob.getPersistentData().putBoolean(TAG,true);}
        else mob.getPersistentData().remove(TAG);
    }
    @SubscribeEvent public static void tick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide()
                || !mob.isNoAi()
                || !mob.isAlive() || mob.isPassenger() || mob.isNoGravity()) return;
        boolean liquid=mob.isInWaterOrBubble() || mob.isInLava();
        double speed=Math.max(-3.92,((mob.onGround()?0:mob.getDeltaMovement().y)-(liquid?.02:.08))*(liquid?.8:.98));
        mob.setDeltaMovement(mob.getDeltaMovement().x,speed,mob.getDeltaMovement().z);
        mob.move(MoverType.SELF,new Vec3(0,speed,0));
    }
}
