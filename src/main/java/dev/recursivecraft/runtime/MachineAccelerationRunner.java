package dev.recursivecraft.runtime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.BooleanSupplier;
import appeng.api.AECapabilities;
import appeng.api.networking.IGridNode;
import appeng.api.networking.ticking.IGridTickable;
import appeng.api.parts.IPartHost;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.mixin.LevelChunkTickerAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntityTicker;

/** Replays the target's real update route without advancing global world time. */
public final class MachineAccelerationRunner {
    private MachineAccelerationRunner() {}
    @SuppressWarnings({"unchecked","rawtypes"})
    public static BooleanSupplier resolve(ServerPlayer player,ServerLevel level,BlockPos pos) {
        var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
        if(chunk==null || !level.getChunkSource().isPositionTicking(chunk.getPos().toLong())
                || !player.mayBuild() || !level.mayInteract(player,pos))return null;
        var entity=level.getBlockEntity(pos);var block=level.getBlockState(pos).getBlock();
        if(entity!=null && entity.isRemoved())return null;
        BooleanSupplier stillPresent=()->level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)==chunk
                && level.getBlockState(pos).getBlock()==block && level.getBlockEntity(pos)==entity
                && (entity==null || !entity.isRemoved());

        var host=level.getCapability(AECapabilities.IN_WORLD_GRID_NODE_HOST,pos,null);
        Set<IGridNode> nodes=Collections.newSetFromMap(new IdentityHashMap<>());
        if(host!=null)for(Direction side:Direction.values()) {var node=host.getGridNode(side);if(node!=null)nodes.add(node);}
        if(entity instanceof IPartHost parts) {
            for(Direction side:Direction.values()) {
                var part=parts.getPart(side);if(part!=null && part.getGridNode()!=null)nodes.add(part.getGridNode());
            }
        }
        boolean accessible=false;
        var services=new ArrayList<Runnable>();
        Set<IGridTickable> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        for(var node:nodes) {
            var grid=node.getGrid();
            // 未上网格的节点 getGrid() 为 null，此时既不参与权限判定也不可 tick。
            if(grid!=null && !AeNetworkLink.canAccess(player,grid))return null;
            if(!node.isActive())continue;
            accessible=true;
            var service=node.getService(IGridTickable.class);
            if(service!=null && seen.add(service))services.add(()->{if(node.isActive())service.tickingRequest(node,1);});
        }
        // 自家队列驱动（PerformanceWorkScheduler）的机器不靠网格节点干活，节点离线/未上网格
        // 也必须能加速 —— 直接重放它的「工作单元」，所以有 queued 就不按「节点不可访问」收工。
        Runnable queued=entity==null?null:PerformanceWorkScheduler.extraWork(entity);
        if((host!=null || entity instanceof IPartHost) && !accessible && queued==null)return null;
        if(!services.isEmpty())return ()->{
            if(!stillPresent.getAsBoolean())return false;
            for(var service:services){if(!stillPresent.getAsBoolean())break;service.run();}
            if(entity!=null)entity.setChanged();return true;
        };

        // Queue-driven Recursive Craft machines need their work unit, not another queue submission.
        if(queued!=null)return ()->{if(!stillPresent.getAsBoolean())return false;queued.run();return true;};
        if(chunk instanceof LevelChunkTickerAccessor access) {
            var registered=access.recursivecraft$getTickers().get(pos);
            if(registered!=null && !registered.isRemoved())return ()->{
                if(!stillPresent.getAsBoolean() || registered.isRemoved())return false;
                registered.tick();if(entity!=null)entity.setChanged();return true;
            };
        }
        // Fallback for platforms/mods that do not expose the registered chunk ticker.
        if(entity!=null && block instanceof EntityBlock tickingBlock) {
            var ticker=tickingBlock.getTicker(level,entity.getBlockState(),entity.getType());
            if(ticker!=null)return ()->{
                if(!stillPresent.getAsBoolean())return false;
                ((BlockEntityTicker)ticker).tick(level,pos,entity.getBlockState(),entity);entity.setChanged();return true;
            };
        }
        if(level.getBlockState(pos).isRandomlyTicking())return ()->{
            if(!stillPresent.getAsBoolean())return false;
            var state=level.getBlockState(pos);if(!state.isRandomlyTicking())return false;
            state.randomTick(level,pos,level.random);return true;
        };
        return null;
    }
}
