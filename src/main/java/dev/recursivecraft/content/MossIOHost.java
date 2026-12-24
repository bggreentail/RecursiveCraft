package dev.recursivecraft.content;

import appeng.api.networking.*;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEKey;
import appeng.api.upgrades.IUpgradeInventory;
import appeng.api.util.IConfigManager;
import appeng.helpers.IPriorityHost;
import appeng.util.ConfigInventory;
import java.util.List;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Public host contract shared by the block interface and saved legacy cable parts. */
public interface MossIOHost extends IActionHost,IPriorityHost {
    MossIOController io();
    IManagedGridNode getMainNode();
    BlockEntity getBlockEntity();
    ConfigInventory getConfig();
    IConfigManager getConfigManager();
    IUpgradeInventory getUpgrades();
    List<MossBusEndpoint> adjacent();
    void saveIo();
    boolean validIo();
    boolean readyIo();
    boolean requestIoCraft(ICraftingService service,int slot,AEKey key,long amount);
    default boolean canUseIo(Player player){var be=getBlockEntity();return validIo()&&be.getLevel()==player.level()&&player.mayInteract(player.level(),be.getBlockPos());}
    @Override default int getPriority(){return io().getPriority();}
    @Override default void setPriority(int priority){io().setPriority(priority);}
}
