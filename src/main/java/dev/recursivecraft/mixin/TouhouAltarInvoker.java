package dev.recursivecraft.mixin;
import com.github.tartaricacid.touhoulittlemaid.tileentity.TileEntityAltar;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.gen.Invoker;
@Pseudo @Mixin(targets="com.github.tartaricacid.touhoulittlemaid.block.BlockAltar",remap=false)
public interface TouhouAltarInvoker {
    @Invoker("altarCraft") void recursivecraft$craft(Level level,TileEntityAltar altar,Player player);
}
