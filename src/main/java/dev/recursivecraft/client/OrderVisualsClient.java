package dev.recursivecraft.client;

import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.network.OrderVisualsPayload;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class OrderVisualsClient {
    private record StepKey(UUID order,int step) { }
    private record MachineKey(String dimension,long position) { }
    private static final class Receipt { long total,delta,flashAt; }
    private record Machine(String block,long expires,long flashAt) { }
    private static final Map<StepKey,Receipt> receipts=new LinkedHashMap<>(256,.75F,true) {
        @Override protected boolean removeEldestEntry(Map.Entry<StepKey,Receipt> e) { return size()>8192; }
    };
    private static final Map<MachineKey,Machine> machines=new LinkedHashMap<>();
    private static Object world;
    private OrderVisualsClient() { }
    private static void checkWorld() {
        var current=Minecraft.getInstance().level;
        if(world!=current) { world=current;receipts.clear();machines.clear(); }
    }
    public static void receive(OrderVisualsPayload packet) {
        checkWorld();
        if(world==null) return;
        long now=Util.getMillis();
        for(var event:packet.activities()) {
            var receipt=receipts.computeIfAbsent(new StepKey(event.order(),event.step()),ignored->new Receipt());
            boolean advanced=event.totalReturned()>receipt.total;
            receipt.total=Math.max(receipt.total,event.totalReturned());
            if(event.returned()>0 && advanced) { receipt.delta=event.returned();receipt.flashAt=now; }
            if(event.dimension().isEmpty()) continue;
            var key=new MachineKey(event.dimension(),event.position());
            Machine old=machines.get(key);
            long flash=event.returned()>0?now:old==null?0:old.flashAt();
            machines.put(key,new Machine(event.block(),now+(event.active()?1500:650),flash));
        }
        while(machines.size()>128) machines.remove(machines.keySet().iterator().next());
    }
    public static void observe(CraftlinePayloads.OrderDetail detail) {
        checkWorld();
        long now=Util.getMillis();
        for(var step:detail.steps()) {
            var key=new StepKey(detail.id(),step.index());
            var previous=receipts.get(key);
            if(previous==null) { previous=new Receipt();previous.total=step.returnedAmount();receipts.put(key,previous); }
            else if(step.returnedAmount()>previous.total) {
                previous.delta=step.returnedAmount()-previous.total;
                previous.total=step.returnedAmount();previous.flashAt=now;
            }
        }
    }
    public static long returned(UUID order,CraftlinePayloads.OrderStepDetail step) {
        Receipt r=receipts.get(new StepKey(order,step.index()));
        return Math.max(step.returnedAmount(),r==null?0:r.total);
    }
    public static float flash(UUID order,int step) {
        Receipt r=receipts.get(new StepKey(order,step));
        if(r==null || r.flashAt==0) return 0;
        long elapsed=Util.getMillis()-r.flashAt;
        if(elapsed>=650) return 0;
        return (float)((1-elapsed/650.0)*(.65+.35*Math.cos(elapsed/48.0)));
    }
    /** Independent monotonic UI wave; the existing status flash retains its original animation. */
    public static float receiptPulse(UUID order,int step) {
        Receipt receipt=receipts.get(new StepKey(order,step));
        if(receipt==null||receipt.flashAt==0)return 0;
        return Math.max(0,Math.min(1,1-(Util.getMillis()-receipt.flashAt)/650F));
    }
    public static boolean recent(UUID order,int step) {
        Receipt r=receipts.get(new StepKey(order,step));
        return r!=null && r.flashAt>0 && Util.getMillis()-r.flashAt<650;
    }
    public static long delta(UUID order,int step) {
        Receipt r=receipts.get(new StepKey(order,step));return r==null?0:r.delta;
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        checkWorld();long now=Util.getMillis();machines.values().removeIf(m->m.expires()<now);
    }
    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || machines.isEmpty()) return;
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.player==null || mc.options.hideGui) return;
        long now=Util.getMillis();
        var pose=event.getPoseStack();var camera=event.getCamera().getPosition();
        var buffers=mc.renderBuffers().bufferSource();var lines=buffers.getBuffer(RenderType.lines());
        pose.pushPose();pose.translate(-camera.x,-camera.y,-camera.z);
        int shown=0;
        for(var entry:machines.entrySet()) {
            var key=entry.getKey();var value=entry.getValue();var pos=BlockPos.of(key.position());
            if(value.expires()<now || !key.dimension().equals(mc.level.dimension().location().toString())
                    || mc.player.distanceToSqr(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5)>128*128
                    || !mc.level.hasChunkAt(pos)
                    || !BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(pos).getBlock()).toString().equals(value.block())) continue;
            if(shown++>=64) break;
            float flash=value.flashAt()==0?0:Math.max(0,1-(now-value.flashAt())/650F);
            float alpha=.48F+.14F*(float)Math.sin(now/240.0)+flash*.25F;
            LevelRenderer.renderLineBox(pose,lines,new AABB(pos).inflate(.035+flash*.025),
                    .3F+flash*.65F,.85F+flash*.15F,.72F+flash*.28F,Math.min(1,alpha));
        }
        pose.popPose();buffers.endBatch(RenderType.lines());
    }
}
