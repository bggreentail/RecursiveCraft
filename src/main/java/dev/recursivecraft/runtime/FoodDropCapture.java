package dev.recursivecraft.runtime;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

/** Scope only the native helper call belonging to a machine, never nearby item entities. */
public final class FoodDropCapture {
    private static final ThreadLocal<BlockPos> MACHINE=new ThreadLocal<>();
    public static boolean capture(Level level,Entity entity){var p=MACHINE.get();return p!=null&&NativeMachineOutputs.capture(level,p,entity);}
    public static void spawn(BlockPos p,Level level,ItemStack stack,double x,double y,double z,double vx,double vy,double vz){
        var before=MACHINE.get();MACHINE.set(p);try{vectorwing.farmersdelight.common.utility.ItemUtils.spawnItemEntity(level,stack,x,y,z,vx,vy,vz);}finally{if(before==null)MACHINE.remove();else MACHINE.set(before);}
    }
}
