package dev.recursivecraft.runtime;

import appeng.api.stacks.AEFluidKey;
import appeng.api.networking.security.IActionSource;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.integration.ae2.*;
import dev.recursivecraft.network.BucketModePayloads;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.fluids.*;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-owned transient mode; all withdrawn/recovered fluid uses the existing durable linker outbox. */
public final class BucketModeService {
    private static final java.util.Map<ServerPlayer,Mode> MODES=new java.util.WeakHashMap<>();
    private static final class Mode { boolean placing;long used=Long.MIN_VALUE; }
    public static boolean active(ServerPlayer p){return MODES.containsKey(p);}
    private static void reply(ServerPlayer p,NetworkLinkerUpgradeData data){var mode=MODES.get(p);PacketDistributor.sendToPlayer(p,new BucketModePayloads.State(mode!=null,mode!=null&&mode.placing,data==null?"":data.fluidFilter()));}
    private static void hint(ServerPlayer p,String text){p.displayClientMessage(Component.literal(text),true);}
    public static void act(ServerPlayer p,String action){
        if(action.equals("exit")){MODES.remove(p);reply(p,null);return;}
        var handle=NetworkLinkerAccess.first(p);
        if(handle==null){MODES.remove(p);reply(p,null);return;}
        var data=NetworkLinkerUpgradeRuntime.get(p,handle.stack());
        if(data.transfers().frozen()){UpgradeAssetTransfers.notice(p);return;}
        if(!data.has(NetworkLinkerUpgradeData.Upgrade.FLUID)){MODES.remove(p);reply(p,null);return;}
        if(action.equals("begin")){
            data.setFluid(false,data.fluidFilter());NetworkLinkerUpgradeRuntime.save(p,handle,data);
            MODES.put(p,new Mode());p.closeContainer();reply(p,data);return;
        }
        var mode=MODES.get(p);if(mode==null)return;
        if(action.equals("place")||action.equals("absorb")){mode.placing=action.equals("place");reply(p,data);return;}
        if(!action.equals("use"))return;
        long now=p.level().getGameTime();if(mode.used!=Long.MIN_VALUE&&now-mode.used<4)return;mode.used=now;
        var network=AeNetworkLink.resolve(p.server,handle.stack()).filter(n->AeNetworkLink.canAccess(p,n.grid())).orElse(null);
        if(network==null){hint(p,"需要可访问的 AE 网络");return;}
        if(data.pendingFluidAmount()>0){hint(p,"等待 AE 接收上次操作的流体");return;}
        var eye=p.getEyePosition();var end=eye.add(p.getLookAngle().scale(p.blockInteractionRange()));
        var hit=p.level().clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,mode.placing?ClipContext.Fluid.NONE:ClipContext.Fluid.SOURCE_ONLY,p));
        if(hit.getType()!=HitResult.Type.BLOCK||!p.mayBuild()||!p.level().mayInteract(p,hit.getBlockPos()))return;
        try {
            if(mode.placing)place(p,data,handle,network.grid(),hit);
            else absorb(p,data,network.grid(),hit);
        }finally{NetworkLinkerUpgradeRuntime.save(p,handle,data);reply(p,data);}
    }
    private static void absorb(ServerPlayer p,NetworkLinkerUpgradeData data,appeng.api.networking.IGrid grid,BlockHitResult hit){
        var pos=hit.getBlockPos();var level=p.serverLevel();var state=level.getBlockState(pos);var source=state.getFluidState();
        if(!source.isSource()||!(state.getBlock() instanceof BucketPickup)){hint(p,"请对准可用桶吸取的液体源");return;}
        var event=new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(level,pos,state,p);
        if(NeoForge.EVENT_BUS.post(event).isCanceled())return;
        var key=AEFluidKey.of(source.getType());
        if(AeStorageAccess.insertUnpowered(grid,key,1000,true,IActionSource.ofPlayer(p))<1000){hint(p,"AE 流体空间不足");return;}
        var result=FluidUtil.tryPickUpFluid(Items.BUCKET.getDefaultInstance(),p,level,pos,hit.getDirection());
        if(!result.isSuccess())return;
        var fluid=FluidUtil.getFluidContained(result.getResult()).orElse(FluidStack.EMPTY);
        if(fluid.isEmpty())return;
        String wire=CraftResource.fluid(fluid.getFluid()).wire();
        data.setPendingFluid(wire,fluid.getAmount());data.setFluid(false,wire);
        long inserted=AeStorageAccess.insertUnpowered(grid,AEFluidKey.of(fluid),fluid.getAmount(),false,IActionSource.ofPlayer(p));
        data.setPendingFluid(wire,fluid.getAmount()-inserted);
    }
    private static void place(ServerPlayer p,NetworkLinkerUpgradeData data,NetworkLinkerAccess.Handle handle,appeng.api.networking.IGrid grid,BlockHitResult hit){
        var resource=CraftResource.parse(data.fluidFilter());
        if(resource==null||resource.kind()!=CraftResource.Kind.FLUID){hint(p,"请先在流体统合面板选择流体，或吸收一次液体");return;}
        var fluid=BuiltInRegistries.FLUID.get(resource.id());var stack=new FluidStack(fluid,1000);var key=AEFluidKey.of(fluid);
        if(stack.isEmpty())return;
        var level=p.serverLevel();var pos=hit.getBlockPos();
        IFluidHandler destination=null;
        if(p.isShiftKeyDown()){
            destination=level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK,pos,hit.getDirection());
            if(destination==null||destination.fill(stack,IFluidHandler.FluidAction.SIMULATE)<1000){hint(p,"此面无法单次接收 1000 mB");return;}
        }else{
            var state=level.getBlockState(pos);
            if(!(state.getBlock() instanceof LiquidBlockContainer container&&container.canPlaceLiquid(p,level,pos,state,fluid)))pos=pos.relative(hit.getDirection());
            if(!level.hasChunkAt(pos)||level.isOutsideBuildHeight(pos)||!level.mayInteract(p,pos)||!p.mayUseItemAt(pos,hit.getDirection(),Items.BUCKET.getDefaultInstance()))return;
            var event=new net.neoforged.neoforge.event.level.BlockEvent.EntityPlaceEvent(net.neoforged.neoforge.common.util.BlockSnapshot.create(level.dimension(),level,pos),level.getBlockState(hit.getBlockPos()),p);
            if(NeoForge.EVENT_BUS.post(event).isCanceled())return;
        }
        if(AeStorageAccess.extract(grid,key,1000,true,p)<1000){hint(p,"AE 中所选流体不足 1000 mB");return;}
        long taken=AeStorageAccess.extract(grid,key,1000,false,p);if(taken<=0)return;
        data.setPendingFluid(resource.wire(),taken);NetworkLinkerUpgradeRuntime.save(p,handle,data);
        var tank=new FluidTank(1000);tank.fill(stack.copyWithAmount((int)taken),IFluidHandler.FluidAction.EXECUTE);
        try {
            if(taken==1000){
                if(destination!=null){int accepted=Math.clamp(destination.fill(stack,IFluidHandler.FluidAction.EXECUTE),0,1000);tank.drain(accepted,IFluidHandler.FluidAction.EXECUTE);}
                else FluidUtil.tryPlaceFluid(p,level,InteractionHand.MAIN_HAND,pos,tank,stack);
            }
        }finally{
            int remaining=tank.getFluidAmount();data.setPendingFluid(resource.wire(),remaining);
            if(remaining>0){long returned=AeStorageAccess.insertUnpowered(grid,key,remaining,false,IActionSource.ofPlayer(p));data.setPendingFluid(resource.wire(),remaining-returned);}
        }
    }
}
