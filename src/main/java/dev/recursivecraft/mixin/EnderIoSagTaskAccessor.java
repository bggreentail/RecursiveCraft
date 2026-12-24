package dev.recursivecraft.mixin;

import com.enderio.enderio.foundation.task.host.CraftingMachineTaskHost;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read native task presence; power loss and redstone pauses must never finish a batch. */
@Mixin(targets="com.enderio.enderio.content.machines.sag_mill.SagMillBlockEntity", remap=false)
public interface EnderIoSagTaskAccessor {
    @Accessor("craftingTaskHost") CraftingMachineTaskHost<?,?> recursivecraft$taskHost();
}
