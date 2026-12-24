package dev.recursivecraft.content;

import appeng.api.parts.PartHelper;
import net.minecraft.core.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

public final class MossBusLinkAccess {
    private MossBusLinkAccess(){}
    public static ItemStack held(Player player){
        if(player.getMainHandItem().is(ModContent.NETWORK_LINKER.get()))return player.getMainHandItem();
        return player.getOffhandItem().is(ModContent.NETWORK_LINKER.get())?player.getOffhandItem():ItemStack.EMPTY;
    }
    public static MossIOHost selected(Level level,BlockHitResult hit){
        if(!level.hasChunkAt(hit.getBlockPos()))return null;
        if(level.getBlockEntity(hit.getBlockPos()) instanceof MossIOInterfaceBlockEntity block)return block;
        var host=PartHelper.getPartHost(level,hit.getBlockPos());
        return host!=null&&host.selectPartWorld(hit.getLocation()).part instanceof MossIOHost io?io:null;
    }
    public static int side(MossIOHost host){return host instanceof MossIOBusPart part?part.getSide().ordinal():-1;}
    public static MossIOHost resolve(Level level,BlockPos pos,int side){
        if(!level.hasChunkAt(pos))return null;
        if(side==-1)return level.getBlockEntity(pos) instanceof MossIOInterfaceBlockEntity block?block:null;
        if(side<0||side>=6)return null;var host=PartHelper.getPartHost(level,pos);
        return host!=null&&host.getPart(Direction.values()[side]) instanceof MossIOHost io?io:null;
    }
}
