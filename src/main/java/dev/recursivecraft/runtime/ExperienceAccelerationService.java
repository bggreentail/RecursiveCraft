package dev.recursivecraft.runtime;

import java.util.*;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.data.AccelerationTimeData;
import dev.recursivecraft.config.RecursiveCraftConfig;
import dev.recursivecraft.network.TerminalFeaturePayloads;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="recursivecraft")
public final class ExperienceAccelerationService {
    private record Boost(UUID owner,int factor,long expires,long duration,BlockPos displayPos,BlockEntity machine,Block block,boolean fluidPaid,boolean continuous,UUID orderId) {}
    /** 一次手动加速的结果：面向玩家的文案 + 真正落地的倍率（{@code 0} = 没加成）。 */
    public record BoostResult(String message,int factor) {}
    private static final Map<GlobalPos,Boost> ACTIVE=new LinkedHashMap<>();
    private static final Map<UUID,Long> ONLINE=new HashMap<>();
    /** 上一次实际打满的倍率（EMA），用来如实告诉界面「标称 ×N / 实际 ×M」。 */
    private static final Map<GlobalPos,Double> EFFECTIVE=new HashMap<>();
    private static int rotation;
    /** 单刻额外推进次数的硬上限，只作最后兜底。 */
    private static final int MAX_EXTRA_CALLS=16_384;
    /** 持续加速用不到期时间戳兜底：真正收尾靠「机器停转 / 订单结束 / 银行见底」。 */
    private static final long CONTINUOUS_EXPIRES=Long.MAX_VALUE/4;

    /** 本刻解析出来的一台待加速机器：倍率对应的额外推进次数已经在构造时算好。 */
    private record Active(GlobalPos key,Boost boost,ServerPlayer player,
                          java.util.function.BooleanSupplier run,int extra) {}

    /**
     * 订单级**持续加速**：给「该订单当前正在工作的那台机器」挂一个不过期的加速，
     * 机器换了就跟着换（由 {@link OrderAccelerationService#follow} 每 5 tick 对齐），
     * 直到订单跑完或玩家把倍率调回 0。
     *
     * <p>与手动加速的区别是计费方式：持续加速**按实际运行的 tick 扣费**（见 {@link #tick}），
     * 而不是一次性预付整段时长——否则「整个工作周期」这种没有固定终点的加速根本没法定价，
     * 而且中途换机器会把预付的钱浪费掉。
     *
     * @return {@code null} 表示已经在该机器上生效（或暂时付不起，等下一轮再试）；
     *         非 {@code null} 是需要告诉玩家的原因。
     */
    public static String applyContinuousOrder(ServerPlayer player,NetworkLinkerAccess.Handle handle,
            NetworkLinkerUpgradeData data,ServerLevel level,BlockPos pos,int factor,UUID orderId) {
        GlobalPos key=GlobalPos.of(level.dimension(),pos);long now=System.nanoTime();
        if((orderId==null?RegionHarvestService.resolve(player,level,pos):runner(player,level,pos))==null)return null;
        int maximum=JustDireTimeCompat.maximum();
        int applied=Math.clamp(factor,2,maximum);
        Boost old=ACTIVE.get(key);
        if(old!=null&&!old.owner().equals(player.getUUID()))return "该机器正在由其他玩家加速";
        if(old!=null&&old.continuous()&&old.factor()==applied&&old.owner().equals(player.getUUID())
                && java.util.Objects.equals(old.orderId(),orderId))
            return null;
        if(!canAffordOneTick(player,data))return null;
        // Returning from a manual prepaid boost to per-tick billing releases only
        // its unused finite payment. Continuous boosts never carry a prepayment.
        if(old!=null)refundUnused(dev.recursivecraft.schematic.ProjectionBuildService.isDebug(player),
                player,old,now,player.server);
        ACTIVE.put(key,new Boost(player.getUUID(),applied,CONTINUOUS_EXPIRES,0,pos.immutable(),
                level.getBlockEntity(pos),level.getBlockState(pos).getBlock(),data.accelerationFluid(),true,orderId));
        return "加速倍率 ×"+applied;
    }

    /** 撤销某个订单的持续加速（订单完成 / 取消：该订单占用的那些机器）。 */
    public static void stopContinuous(UUID orderId) {
        if(orderId==null)return;
        ACTIVE.values().removeIf(boost->boost.continuous()&&orderId.equals(boost.orderId()));
    }

    /** 撤销某个玩家的全部持续加速（倍率调回 0 / 终端失去加速升级 / 没有在跑的任务）。 */
    public static void stopContinuousForPlayer(UUID playerId) {
        if(playerId==null)return;
        ACTIVE.values().removeIf(boost->boost.continuous()&&playerId.equals(boost.owner()));
    }

    /**
     * 只保留该玩家在 {@code keep}（这批机器）上的持续加速，其余一律撤掉。
     *
     * <p>加速是「同时套到所有正在工作的机器」的，所以对齐必须用**整批目标机器**做白名单。
     * 以前那版 {@code stopContinuousExcept(orderId, dim, pos)} 是单机白名单，现在用它会把同一批
     * 里其它机器刚挂上的加速又撤掉，所以换成本方法。
     */
    public static void retainContinuous(UUID playerId,Set<GlobalPos> keep) {
        if(playerId==null)return;
        ACTIVE.entrySet().removeIf(entry->entry.getValue().continuous()
                && playerId.equals(entry.getValue().owner())
                && !keep.contains(entry.getKey()));
    }

    /** 持续加速每 tick 的价钱：与一次性预付同一套单价（{@code 50 × (倍率-1)} / tick）。 */
    private static long continuousCostPerTick(int factor) { return 50L*(factor-1); }

    /** 撤掉一台加速：退还没跑完的费用 + 清账。 */
    private static void stop(Active entry, MinecraftServer server) {
        ACTIVE.remove(entry.key());
        EFFECTIVE.remove(entry.key());
        refundUnused(dev.recursivecraft.schematic.ProjectionBuildService.isDebug(entry.player()),
                entry.player(), entry.boost(), System.nanoTime(), server);
    }

    /** 能不能负担至少一个 tick；付不起就先不挂加速，等时间银行回血后由 follow 自动补挂。 */
    private static boolean canAffordOneTick(ServerPlayer player,NetworkLinkerUpgradeData data) {
        if(dev.recursivecraft.schematic.ProjectionBuildService.isDebug(player))return true;
        long cost=continuousCostPerTick(Math.max(2,data.accelerationMultiplier()));
        if(cost<=0)return true;
        if(data.accelerationFluid()) {
            var handle=NetworkLinkerAccess.first(player);
            return handle!=null&&JustDireTimeCompat.present();
        }
        return AccelerationTimeData.get(player.server).balance(player.getUUID())>=cost;
    }

    public static int nextFactor(int previous){return AccelerationCostPolicy.next(previous,JustDireTimeCompat.maximum());}
    public static CompoundTag act(ServerPlayer player,NetworkLinkerAccess.Handle handle,NetworkLinkerUpgradeData data,String action,int value) {
        return act(player,handle,data,action,"",value);
    }
    public static CompoundTag act(ServerPlayer player,NetworkLinkerAccess.Handle handle,NetworkLinkerUpgradeData data,String action,String value,int number) {
        if(!data.has(NetworkLinkerUpgradeData.Upgrade.ACCELERATION)) {
            var result=new CompoundTag();result.putString("feedback","终端尚未安装加速升级");
            result.putBoolean("failed",true);result.putBoolean("quiet",true);return result;
        }
        String feedback="";
        boolean failed=false;
        // 这一轮真正落到机器上的倍率与它所在的格：前者决定音高、后者决定声音响在哪（参考实现同此口径）。
        int boostFactor=0;BlockPos boostPos=null;
        if(action.equals("source")){data.setAccelerationFluid(number==1&&JustDireTimeCompat.present());NetworkLinkerUpgradeRuntime.save(player,handle,data);}
        if(action.equals("duration")){data.setAcceleration(2,number);NetworkLinkerUpgradeRuntime.save(player,handle,data);}
        if(action.equals("boost") && player.pick(player.blockInteractionRange(),0,false) instanceof BlockHitResult hit) {
            BlockPos pos=dev.recursivecraft.content.LargeMachineStructure.controller(player.level(),hit.getBlockPos());
            BoostResult result=applyBoost(player,handle,data,player.serverLevel(),pos,hit.getBlockPos(),0);
            if(result!=null){feedback=result.message();failed=result.factor()<2;
                if(!failed){boostFactor=result.factor();boostPos=hit.getBlockPos();}}
        }
        if(action.equals("boost") && feedback.isEmpty()){feedback="请瞄准可加速的机器";failed=true;}
        if(action.equals("stop"))ACTIVE.values().removeIf(boost->boost.owner().equals(player.getUUID()));
        CompoundTag result=state(player,data);
        if(!feedback.isEmpty()){result.putString("feedback",feedback);result.putBoolean("failed",failed);}
        if(action.equals("boost")){
            result.putBoolean("quiet",true);
            if(boostFactor>=2){result.putInt("accel_factor",boostFactor);result.putLong("accel_pos",boostPos.asLong());}
        }
        return result;
    }

    /** Text input accepts every integer multiplier; the slider remains logarithmic. */
    public static int clampFactor(int requested) {
        return Math.clamp(requested,2,JustDireTimeCompat.maximum());
    }

    /**
     * 对一台机器发动加速：**指定倍率**（{@code factor<=0} 表示沿用「按下一次自动升一档」的旧手感），
     * 时长一律取「加速升级」页设置的单次时长。
     *
     * <p>{@code level} 是**机器所在**的维度，不一定是玩家所在维度——终端「合成执行」页可以加速
     * 另一维度的机器，所以不能拿 {@code player.level()} 当基准。
     *
     * <p>同一玩家重复加速同一台机器时，先按剩余时长退回旧的那一份，再一次性付清新倍率的整段——
     * 否则终端页的拖动条每松手一次就叠一层费用，拖两下就把时间银行掏空。
     *
     * @return 结果文案 + 落地倍率；{@code null} 表示没有可加速的目标。
     */
    public static BoostResult applyBoost(ServerPlayer player,NetworkLinkerAccess.Handle handle,NetworkLinkerUpgradeData data,
                                         ServerLevel level,BlockPos pos,BlockPos displayPos,int factor) {
        GlobalPos key=GlobalPos.of(level.dimension(),pos);long now=System.nanoTime();
        boolean debug=dev.recursivecraft.schematic.ProjectionBuildService.isDebug(player);
        if(runner(player,level,pos)==null)return new BoostResult("请瞄准可加速的机器",0);
        var bank=AccelerationTimeData.get(player.server);
        Boost old=ACTIVE.get(key);
        if(old!=null&&!old.owner().equals(player.getUUID()))return new BoostResult("该机器正在由其他玩家加速",0);
        int previous=old!=null&&old.expires()>now?old.factor():0;
        int maximum=JustDireTimeCompat.maximum();
        int requested;
        if(factor>0)requested=factor;
        else {
            if(previous>=maximum)return new BoostResult("已达到最大加速倍率",0);
            requested=AccelerationCostPolicy.next(previous,maximum);
        }
        int applied=clampFactor(requested);
        if(applied<requested)return new BoostResult("最高只能加速到 ×"+maximum,0);
        long duration=data.accelerationTicks()*50L;
        boolean fluid=data.accelerationFluid();
        // 两种付费方式同构：一次付清整个周期，此后全程按倍率跑。原来时间银行是每 tick
        // 扣 50，而在线累积只有 1:2（每 tick +100），倍率一高银行立刻枯竭，
        // 数学上最多持续 ~×3，永远跑不到配置的速度上限。
        long upfront=fluid
                ?AccelerationCostPolicy.fluidCost(applied,data.accelerationTicks(),JustDireTimeCompat.rate())
                :50L*(applied-1)*data.accelerationTicks();
        boolean paid=debug || (fluid
                ?payFluid(player,handle,upfront)
                :bank.balance(player.getUUID())>=upfront && bank.spend(player.getUUID(),upfront));
        if(!paid)return new BoostResult(fluid?"AE 库存中的时间流体不足":"储存时间不足，在线即可积累时间",0);
        if(old!=null&&old.expires()>now){refundUnused(debug,player,old,now,player.server);ACTIVE.remove(key);}
        ACTIVE.put(key,new Boost(player.getUUID(),applied,now+duration*1_000_000L,duration,displayPos.immutable(),
                level.getBlockEntity(pos),level.getBlockState(pos).getBlock(),fluid,false,null));
        return new BoostResult("加速倍率 ×"+applied+(fluid?"  使用时间流体":"  剩余储存时间："+AccelerationTimeText.balance(bank.balance(player.getUUID()),debug)),applied);
    }
    /** 当前加速状态（剩余储存时间、单次时长、每台在跑机器的倍率与剩余毫秒），随反馈一起下发。 */
    public static CompoundTag state(ServerPlayer player,NetworkLinkerUpgradeData data) {
        var result=new CompoundTag();result.putInt("ticks",data.accelerationTicks());
        result.putLong("stored",AccelerationTimeData.get(player.server).balance(player.getUUID()));
        result.putInt("ratio",RecursiveCraftConfig.ACCELERATION_TIME_RATIO.get());
        result.putBoolean("unlimited",dev.recursivecraft.schematic.ProjectionBuildService.isDebug(player));
        result.putBoolean("fluid_mode",data.accelerationFluid());result.putBoolean("fluid_available",JustDireTimeCompat.present());
        result.putInt("maximum",JustDireTimeCompat.maximum());
        var fluidKey=JustDireTimeCompat.key();
        result.putString("fluid_id",fluidKey==null?"":net.minecraft.core.registries.BuiltInRegistries.FLUID.getKey(fluidKey.getFluid()).toString());
        long fluidAmount=0;var handle=NetworkLinkerAccess.first(player);
        if(fluidKey!=null&&handle!=null){var network=dev.recursivecraft.integration.ae2.AeNetworkLink.resolve(player.server,handle.stack()).filter(n->dev.recursivecraft.integration.ae2.AeNetworkLink.canAccess(player,n.grid()));
            if(network.isPresent())fluidAmount=dev.recursivecraft.integration.ae2.AeStorageAccess.extract(network.get().grid(),fluidKey,Long.MAX_VALUE,true,player);}
        result.putLong("fluid_stored",fluidAmount);
        long now=System.nanoTime();var machines=new ListTag();
        for(var entry:ACTIVE.entrySet())if(entry.getValue().owner().equals(player.getUUID())) {
            var boost=entry.getValue();var machine=new CompoundTag();
            machine.putString("dimension",entry.getKey().dimension().location().toString());
            machine.putLong("pos",entry.getKey().pos().asLong());machine.putLong("display_pos",boost.displayPos().asLong());
            machine.putInt("factor",boost.factor());machine.putLong("duration",boost.duration());
            // 实际推进倍率：达到次数上限或目标失效时可能低于设定值。
            machine.putInt("effective",(int)Math.round(EFFECTIVE.getOrDefault(entry.getKey(),(double)boost.factor())));
            machine.putBoolean("fluid_paid",boost.fluidPaid());
            machine.putBoolean("continuous",boost.continuous());
            // Region targets have no order id. Keep them in world/state updates,
            // but do not let them take over the player's action bar.
            machine.putBoolean("region",boost.continuous()&&boost.orderId()==null);
            // 持续加速没有固定到期时间，用 -1 明确告诉界面「跟着流程走」。
            machine.putLong("remaining",AccelerationTimeText.remainingMillis(boost.continuous(),boost.expires(),now));machines.add(machine);
        }
        result.put("machines",machines);
        return result;
    }
    private static boolean payFluid(ServerPlayer player,NetworkLinkerAccess.Handle handle,long amount){
        var key=JustDireTimeCompat.key();if(key==null)return false;
        var network=dev.recursivecraft.integration.ae2.AeNetworkLink.resolve(player.server,handle.stack())
                .filter(n->dev.recursivecraft.integration.ae2.AeNetworkLink.canAccess(player,n.grid())).orElse(null);
        if(network==null)return false;
        if(amount==0)return true;
        if(dev.recursivecraft.integration.ae2.AeStorageAccess.extract(network.grid(),key,amount,true,player)<amount)return false;
        long extracted=dev.recursivecraft.integration.ae2.AeStorageAccess.extract(network.grid(),key,amount,false,player);
        if(extracted==amount)return true;
        if(extracted>0)MachineRefunds.giveBack(player,network.grid(),network.anchor(),key,extracted);
        return false;
    }
    /** 中途失效（机器消失/被占/报错）时，把没跑完的那部分按比例退回时间银行。 */
    private static void refundUnused(boolean debug,ServerPlayer player,Boost boost,long now,MinecraftServer server){
        if(debug)return;
        long refund=AccelerationCostPolicy.unusedTimeRefund(boost.factor(),boost.expires(),now,
                boost.duration(),boost.continuous(),boost.fluidPaid());
        if(refund>0)AccelerationTimeData.get(server).credit(player.getUUID(),refund);
    }
    private static void accrue(ServerPlayer player,long now) {
        Long last=ONLINE.putIfAbsent(player.getUUID(),now);if(last==null)return;
        long elapsed=(now-last)/1_000_000L;
        if(elapsed>=1000) {
            AccelerationTimeData.get(player.server).credit(player.getUUID(),elapsed*RecursiveCraftConfig.ACCELERATION_TIME_RATIO.get());
            ONLINE.put(player.getUUID(),now);
        }
    }
    private static java.util.function.BooleanSupplier runner(ServerPlayer player,ServerLevel level,BlockPos pos) {
        return MachineAccelerationRunner.resolve(player,level,pos);
    }

    /**
     * 持续加速的每 tick 结算。返回 {@code false} 表示付不起（时间银行见底 / 时间流体不足），
     * 调用方会把加速撤掉；机器本身继续按原速跑，不会卡住任务。
     */
    private static boolean chargeContinuous(ServerPlayer player,Boost boost){
        if(dev.recursivecraft.schematic.ProjectionBuildService.isDebug(player))return true;
        long cost=continuousCostPerTick(boost.factor());
        if(cost<=0)return true;
        if(boost.fluidPaid()){
            var handle=NetworkLinkerAccess.first(player);
            if(handle==null)return false;
            long mb=AccelerationCostPolicy.fluidCost(boost.factor(),1,JustDireTimeCompat.rate());
            return mb<=0||payFluid(player,handle,mb);
        }
        var bank=AccelerationTimeData.get(player.server);
        return bank.balance(player.getUUID())>=cost && bank.spend(player.getUUID(),cost);
    }

    @SubscribeEvent public static void tick(ServerTickEvent.Post event) {
        var server=event.getServer();long now=System.nanoTime();
        RegionHarvestService.tick(server);
        MiningJobs.tick(server);
        for(var player:server.getPlayerList().getPlayers())accrue(player,now);
        ONLINE.keySet().removeIf(id->server.getPlayerList().getPlayer(id)==null);
        var active=collect(server,now);
        if(active.isEmpty()){
            rotation=0;EFFECTIVE.clear();
            pushMarkers(server,now);
            return;
        }
        rotation=Math.floorMod(rotation,active.size());

        // 每轮每台机器推进一次，只按请求倍率和次数上限停止，不按耗时降速。
        int maxExtra=0;for(var entry:active)maxExtra=Math.max(maxExtra,entry.extra());
        Map<GlobalPos,Integer> applied=new HashMap<>();
        int calls=0;
        dispatch:
        for(int pass=0;pass<maxExtra;pass++){
            boolean progressed=false;
            for(int step=0;step<active.size();step++){
                var entry=active.get(Math.floorMod(step+rotation,active.size()));
                if(pass>=entry.extra()||!ACTIVE.containsKey(entry.key()))continue;
                if(calls>=MAX_EXTRA_CALLS)break dispatch;
                calls++;
                try{
                    if(!entry.run().getAsBoolean()){stop(entry,server);continue;}
                }catch(RuntimeException exception){
                    dev.recursivecraft.RecursiveCraftMod.LOGGER.warn("停止机器加速：{}",entry.key(),exception);
                    stop(entry,server);continue;
                }
                applied.merge(entry.key(),1,Integer::sum);progressed=true;
            }
            if(!progressed)break;
        }

        // 回填「实际打满的倍率」（平滑），界面据此如实显示标称 / 实际两组数字。
        for(var entry:active){
            if(!ACTIVE.containsKey(entry.key()))continue;
            double actual=1+applied.getOrDefault(entry.key(),0);
            EFFECTIVE.merge(entry.key(),actual,(old,value)->old*.75+value*.25);
        }
        EFFECTIVE.keySet().removeIf(key->!ACTIVE.containsKey(key));
        rotation=Math.floorMod(rotation+1,active.size());
        pushMarkers(server,now);
    }

    /** 本刻要加速的机器：先把失效的筛掉（并退费），再交给派发循环。 */
    private static List<Active> collect(MinecraftServer server,long now) {
        List<Active> active=new ArrayList<>();
        for(var entry:new ArrayList<>(ACTIVE.entrySet())) {
            GlobalPos key=entry.getKey();Boost boost=entry.getValue();
            ServerPlayer player=server.getPlayerList().getPlayer(boost.owner());
            if(player==null){ACTIVE.remove(key);EFFECTIVE.remove(key);continue;}
            // 持续加速按实际运行的 tick 扣费：付不起就收手（follow 会在银行回血后自动补挂）。
            if(now>=boost.expires()){ACTIVE.remove(key);EFFECTIVE.remove(key);continue;}
            boolean debug=dev.recursivecraft.schematic.ProjectionBuildService.isDebug(player);
            var handle=NetworkLinkerAccess.first(player);ServerLevel level=server.getLevel(key.dimension());
            if(handle==null || !NetworkLinkerUpgradeRuntime.get(player,handle.stack()).has(NetworkLinkerUpgradeData.Upgrade.ACCELERATION)
                    || level==null || !level.hasChunkAt(key.pos()) || level.getBlockEntity(key.pos())!=boost.machine()
                    || level.getBlockState(key.pos()).getBlock()!=boost.block()) {
                refundUnused(debug,player,boost,now,server);ACTIVE.remove(key);EFFECTIVE.remove(key);continue;
            }
            var run=boost.continuous()&&boost.orderId()==null?RegionHarvestService.resolve(player,level,key.pos()):runner(player,level,key.pos());
            if(run==null){refundUnused(debug,player,boost,now,server);ACTIVE.remove(key);EFFECTIVE.remove(key);continue;}
            if(boost.continuous()&&!chargeContinuous(player,boost)){ACTIVE.remove(key);EFFECTIVE.remove(key);continue;}
            active.add(new Active(key,boost,player,run,Math.max(0,boost.factor()-1)));
        }
        return active;
    }

    /** 标记 / 状态推送 / 订单持续加速对齐。 */
    private static void pushMarkers(MinecraftServer server,long now) {
        if(server.overworld().getGameTime()%5==0)for(var entry:ACTIVE.entrySet()) {
            var level=server.getLevel(entry.getKey().dimension());var boost=entry.getValue();
            if(level!=null&&level.hasChunkAt(boost.displayPos()))AccelerationMarker.show(level,entry.getKey(),boost.displayPos(),boost.factor(),AccelerationTimeText.remainingMillis(boost.continuous(),boost.expires(),now));
        }
        AccelerationMarker.retain(ACTIVE.keySet());
        if(server.overworld().getGameTime()%10==0)for(var player:server.getPlayerList().getPlayers()) {
            var handle=NetworkLinkerAccess.first(player);if(handle==null)continue;
            var data=NetworkLinkerUpgradeRuntime.get(player,handle.stack());
            if(!data.has(NetworkLinkerUpgradeData.Upgrade.ACCELERATION))continue;
            PacketDistributor.sendToPlayer(player,new TerminalFeaturePayloads.Reply("acceleration_live",state(player,data)));
        }
        // 订单级持续加速：每 5 tick 把「该订单当前正在工作的机器」对齐一次。
        if(server.overworld().getGameTime()%5==0)OrderAccelerationService.follow(server);
    }
    @SubscribeEvent public static void logout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        ONLINE.remove(event.getEntity().getUUID());ACTIVE.values().removeIf(b->b.owner().equals(event.getEntity().getUUID()));
    }
    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {ACTIVE.clear();ONLINE.clear();AccelerationMarker.clear();AccelerationRegionService.clearTargetCache();}
}
