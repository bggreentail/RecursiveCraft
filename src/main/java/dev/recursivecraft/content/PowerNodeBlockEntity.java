package dev.recursivecraft.content;

import appeng.api.config.*;
import appeng.api.networking.*;
import appeng.api.networking.energy.IAEPowerStorage;
import appeng.api.networking.security.IActionSource;
import appeng.api.util.AECableType;
import appeng.me.helpers.IGridConnectedBlockEntity;
import dev.recursivecraft.runtime.PowerEnergy;
import dev.recursivecraft.runtime.PowerNetworkPolicy;
import dev.recursivecraft.runtime.PowerNodeLink;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.energy.IEnergyStorage;

/** Real AE node; local FE-equivalent escrow prevents partial transfers from losing energy. */
public final class PowerNodeBlockEntity extends BlockEntity implements IGridConnectedBlockEntity,MenuProvider,IAEPowerStorage,ConnectorBindable {
    public static final int CAPACITY=1_000_000;
    private final IManagedGridNode node=GridHelper.createManagedNode(this,(host,n)->host.setChanged()).setInWorldNode(true).setIdlePowerUsage(0).setTagName("node");
    private final IEnergyStorage fe=new Port();
    private UUID owner;
    private GlobalPos networkAnchor;
    private final PowerNodeLink wireless=new PowerNodeLink();
    private String name="";
    public boolean enabled=true,convert=true,unlimited=false,smartReserve=true;
    public int mode=2,limit=64000,sides=63;
    public double reserve=10000,credit;
    private long totalInput,lastSample=-1,windowTick=-1;
    private double totalRemainder;
    private double inputSum,outputSum,inRate=Double.NaN,outRate=Double.NaN;
    private double maintenanceSum,maintenanceRate=Double.NaN;
    // UI telemetry uses actual source withdrawals; simulation never contributes.
    private double sourceFeSum,sourceAeSum,sourceFeRate=Double.NaN,sourceAeRate=Double.NaN;
    private long receivedThisTick,outputThisTick;
    private int firstSide;
    private final Map<Direction,BlockCapabilityCache<IEnergyStorage,Direction>> targets=new EnumMap<>(Direction.class);
    public PowerNodeBlockEntity(BlockPos p,BlockState s){
        super(PowerContent.NODE.get(),p,s);
        if(!input()){mode=2;limit=32000;sides=1<<Direction.NORTH.ordinal();node.addService(IAEPowerStorage.class,this);}else reserve=0;
        node.setVisualRepresentation(s.getBlock());
    }
    public boolean input(){return getBlockState().getBlock() instanceof PowerNodeBlock b&&b.input();}
    @Override public IManagedGridNode getMainNode(){return node;}
    @Override public void saveChanges(){setChanged();}
    @Override public AECableType getCableConnectionType(Direction side){return AECableType.GLASS;}
    @Override public void clearRemoved(){super.clearRemoved();GridHelper.onFirstTick(this,be->be.node.create(be.getLevel(),be.getBlockPos()));}
    @Override public void setRemoved(){wireless.clear();node.destroy();targets.clear();super.setRemoved();}
    @Override public void onChunkUnloaded(){wireless.clear();super.onChunkUnloaded();}
    public void setOwner(Player p){owner=p.getUUID();node.setOwningPlayer(p);setChanged();}
    public boolean canConfigure(ServerPlayer p){return owner==null||p.hasPermissions(2)||owner.equals(p.getUUID());}
    @Override public boolean bindConnector(ServerPlayer player,ItemStack linker){
        if(player.isShiftKeyDown())return unbindConnector(player);
        if(!canConfigure(player))return bindingFailure(player,"error.recursivecraft.machine_permission");
        var anchor=AeNetworkLink.read(linker);
        if(anchor.isEmpty())return bindingFailure(player,"error.recursivecraft.network_not_linked");
        var network=AeNetworkLink.resolve(player.getServer(),anchor.get());
        if(network.isEmpty())return bindingFailure(player,"error.recursivecraft.network_offline");
        if(!AeNetworkLink.canAccess(player,network.get().grid()))return bindingFailure(player,"error.recursivecraft.network_permission");
        if(owner==null)setOwner(player);
        wireless.clear();networkAnchor=anchor.get();node.setExposedOnSides(EnumSet.noneOf(Direction.class));
        refreshWireless();setChanged();
        player.displayClientMessage(Component.literal("电力节点已绑定 AE 网络"),true);return true;
    }
    @Override public boolean unbindConnector(ServerPlayer player){
        if(!canConfigure(player))return bindingFailure(player,"error.recursivecraft.machine_permission");
        if(networkAnchor==null)return false;
        wireless.clear();networkAnchor=null;node.setExposedOnSides(EnumSet.allOf(Direction.class));setChanged();
        player.displayClientMessage(Component.translatable("message.recursivecraft.machine_unbound"),true);return true;
    }
    private static boolean bindingFailure(ServerPlayer player,String key){player.displayClientMessage(Component.translatable(key),true);return false;}
    private void refreshWireless(){
        if(networkAnchor==null||!(level instanceof ServerLevel serverLevel))return;
        var remoteLevel=serverLevel.getServer().getLevel(networkAnchor.dimension());
        // No chunk loading or nearby-network guessing; unloaded/replaced anchors sever the old link.
        IGridNode target=remoteLevel!=null&&remoteLevel.hasChunkAt(networkAnchor.pos())
                ?AeNetworkLink.gridNode(remoteLevel,networkAnchor.pos()):null;
        wireless.update(node.getNode(),target);
    }
    public IEnergyStorage energy(Direction side){return side==null||(sides&(1<<side.ordinal()))!=0?fe:null;}
    public long stored(){return (long)Math.floor(credit);}
    public double inputRate(){return inRate;}
    public double outputRate(){return outRate;}
    public String name(){return name.isBlank()?Component.translatable(input()?"block.recursivecraft.power_input":"block.recursivecraft.power_output").getString():name;}
    public String customName(){return name;}
    private long policyTick(){return level instanceof ServerLevel s?s.getServer().getTickCount():0;}
    public double effectiveReserve(){return PowerNetworkPolicy.reserve(node.getGrid(),policyTick());}
    private double withdrawOutput(int requested,IActionSource source){
        var got=PowerNetworkPolicy.withdraw(node.getGrid(),policyTick(),requested,mode,convert,source);
        sourceFeSum+=got.fe();sourceAeSum+=got.ae();return got.total();
    }
    private void maintain(IActionSource source){
        var result=PowerNetworkPolicy.maintain(node.getGrid(),policyTick(),credit,CAPACITY,remaining(outputThisTick),convert,source);
        double before=credit;credit=result.credit();maintenanceSum+=result.supplied();
        outputThisTick+=(long)Math.ceil(result.supplied());
        if(input())outgoing(result.supplied());
        if(credit!=before||result.supplied()>0)setChanged();
    }
    /** Unlimited removes the configured tick budget; each FE call remains bounded by its int API. */
    private int remaining(long used){return unlimited?Integer.MAX_VALUE:(int)Math.max(0,limit-used);}
    private void budgets(){long t=level.getGameTime();if(t!=windowTick){
        windowTick=t;receivedThisTick=0;outputThisTick=0;}}
    private void incoming(double actual){if(actual<=0||!Double.isFinite(actual))return;inputSum+=actual;double sum=totalRemainder+actual;long whole=(long)sum;totalRemainder=sum-whole;totalInput=totalInput>Long.MAX_VALUE-whole?Long.MAX_VALUE:totalInput+whole;setChanged();}
    private void outgoing(double actual){if(actual<=0)return;outputSum+=actual;setChanged();}
    public void tick(){
        refreshWireless();
        budgets();long now=level.getGameTime();if(lastSample<0)lastSample=now;
        if(now-lastSample>=20){double elapsed=now-lastSample;inRate=inputSum/elapsed;outRate=outputSum/elapsed;
            sourceFeRate=sourceFeSum/elapsed;sourceAeRate=sourceAeSum/elapsed;maintenanceRate=maintenanceSum/elapsed;inputSum=outputSum=sourceFeSum=sourceAeSum=maintenanceSum=0;lastSample=now;}
        var grid=node.getGrid();if(!enabled||grid==null)return;
        var source=IActionSource.empty();
        maintain(source);
        if(input()){
            var result=PowerNetworkPolicy.storeInput(grid,credit,remaining(outputThisTick),convert,source);
            credit=result.credit();outputThisTick+=(long)Math.ceil(result.supplied());outgoing(result.supplied());
        }else{
            // AE-only output is supplied to this grid by its native energy service through our provider.
            if(mode==0){if(!convert)return;int request=(int)Math.min(remaining(outputThisTick),CAPACITY-credit);long got=PowerEnergy.disk(grid,request,false,false,source);sourceFeSum+=got;credit+=got;if(got>0)setChanged();
                // AE removes an exhausted provider, including when this tick's throughput limit is reached.
                // Re-arm it on the next tick while there is real energy in the buffer.
                if(credit>0)grid.postEvent(new appeng.api.networking.events.GridPowerStorageStateChanged(this,appeng.api.networking.events.GridPowerStorageStateChanged.PowerEventType.PROVIDE_POWER));return;}
            var directions=Direction.values();firstSide=(firstSide+1)%directions.length;
            for(int i=0;i<directions.length;i++){Direction side=directions[(firstSide+i)%directions.length];
                if((sides&(1<<side.ordinal()))==0||remaining(outputThisTick)==0)continue;
                BlockPos p=worldPosition.relative(side);if(!level.hasChunkAt(p)||level.getBlockEntity(p) instanceof PowerNodeBlockEntity)continue;
                var cache=targets.computeIfAbsent(side,d->BlockCapabilityCache.create(Capabilities.EnergyStorage.BLOCK,(ServerLevel)level,p,d.getOpposite(),()->!isRemoved(),()->{}));
                var receiver=cache.getCapability();if(receiver==null||!receiver.canReceive())continue;
                int offer=Math.min(CAPACITY,remaining(outputThisTick));
                int wanted=Math.clamp(receiver.receiveEnergy(offer,true),0,offer);
                if(credit<wanted){double got=withdrawOutput((int)Math.ceil(wanted-credit),source);credit+=got;if(got>0)setChanged();}
                int actual=PowerEnergy.deliver(receiver,wanted,credit);credit=Math.max(0,credit-actual);outputThisTick+=actual;outgoing(actual);
            }
        }
    }
    public void configure(String action,String text,int value){
        switch(action){case "rename"->name=cleanName(text);
            case "enabled"->enabled=value!=0;case "convert"->convert=value!=0;case "destination"->{}case "mode"->mode=Math.clamp(value,0,2);
            case "smartReserve"->smartReserve=value!=0;case "unlimited"->unlimited=value!=0;case "limit"->limit=Math.clamp(value,1,1_000_000);case "reserve"->reserve=Math.max(0,value);case "sides"->sides=value&63;default->{}}
        PowerNetworkPolicy.invalidate(node.getGrid());if(level!=null)level.invalidateCapabilities(worldPosition);setChanged();
    }
    private static String cleanName(String text){return text.codePoints().filter(c->!Character.isISOControl(c)&&c!='§').limit(48).collect(StringBuilder::new,StringBuilder::appendCodePoint,StringBuilder::append).toString().strip();}
    private CompoundTag settingsTag(){var t=new CompoundTag();t.putString("name",name);t.putBoolean("enabled",enabled);t.putBoolean("convert",convert);
        t.putInt("priorityPolicyVersion",1);t.putBoolean("unlimited",unlimited);t.putBoolean("smartReserve",smartReserve);t.putInt("mode",mode);t.putInt("limit",limit);t.putInt("sides",sides);t.putDouble("reserve",reserve);
        t.putDouble("credit",credit);t.putLong("totalInput",totalInput);t.putDouble("totalRemainder",totalRemainder);return t;}
    public CompoundTag snapshot(){var t=settingsTag();t.putBoolean("input",input());t.putDouble("inputRate",inRate);t.putDouble("outputRate",outRate);
        var grid=node.getGrid();t.putBoolean("connected",PowerNodeLink.connected(node.getNode()));t.putBoolean("wireless",networkAnchor!=null);t.putBoolean("disk",PowerEnergy.hasDisk(grid,IActionSource.empty()));
        t.putDouble("sourceFeRate",sourceFeRate);t.putDouble("sourceAeRate",sourceAeRate);
        t.putBoolean("protecting",PowerNetworkPolicy.protecting(grid,policyTick()));t.putDouble("maintenanceRate",maintenanceRate);
        if(grid!=null){t.putDouble("reserveIdle",grid.getEnergyService().getIdlePowerUsage()*PowerMultiplier.CONFIG.multiplier);
            t.putDouble("reserveWork",PowerNetworkPolicy.work(grid,policyTick()));}
        t.putDouble("effectiveReserve",effectiveReserve());return t;}
    @Override public Component getDisplayName(){return name.isBlank()?Component.translatable(input()?"block.recursivecraft.power_input":"block.recursivecraft.power_output"):Component.literal(name);}
    @Override public AbstractContainerMenu createMenu(int id,Inventory inventory,Player player){return new PowerNodeMenu(id,inventory,this);}
    @Override protected void saveAdditional(CompoundTag t,HolderLookup.Provider r){super.saveAdditional(t,r);t.put("settings",settingsTag());if(owner!=null)t.putUUID("owner",owner);if(networkAnchor!=null){t.putString("powerNetworkDimension",networkAnchor.dimension().location().toString());t.putLong("powerNetworkPosition",networkAnchor.pos().asLong());}node.saveToNBT(t);}
    @Override protected void loadAdditional(CompoundTag t,HolderLookup.Provider r){super.loadAdditional(t,r);var s=t.getCompound("settings");
        if(!s.isEmpty()){name=cleanName(s.getString("name"));enabled=s.getBoolean("enabled");convert=s.getBoolean("convert");mode=Math.clamp(s.getInt("mode"),0,2);
            // Adopt the newly requested FE-first/AE-fallback policy once; subsequent manual choices persist.
            if(!input()&&s.getInt("priorityPolicyVersion")==0&&mode==1)mode=2;
            smartReserve=!s.contains("smartReserve")||s.getBoolean("smartReserve");unlimited=s.getBoolean("unlimited");limit=Math.clamp(s.getInt("limit"),1,1_000_000);sides=s.getInt("sides")&63;reserve=Double.isFinite(s.getDouble("reserve"))?Math.clamp(s.getDouble("reserve"),0,Integer.MAX_VALUE):0;credit=Double.isFinite(s.getDouble("credit"))?Math.clamp(s.getDouble("credit"),0,CAPACITY):0;totalInput=Math.max(0,s.getLong("totalInput"));}
        totalRemainder=s.getDouble("totalRemainder");if(!Double.isFinite(totalRemainder)||totalRemainder<0||totalRemainder>=1)totalRemainder=0;
        owner=t.hasUUID("owner")?t.getUUID("owner"):null;
        var dimension=net.minecraft.resources.ResourceLocation.tryParse(t.getString("powerNetworkDimension"));
        networkAnchor=dimension!=null&&t.contains("powerNetworkPosition",net.minecraft.nbt.Tag.TAG_LONG)?GlobalPos.of(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,dimension),BlockPos.of(t.getLong("powerNetworkPosition"))):null;
        node.setExposedOnSides(networkAnchor==null?EnumSet.allOf(Direction.class):EnumSet.noneOf(Direction.class));node.loadFromNBT(t);}
    @Override public double injectAEPower(double amount,Actionable action){
        if(!input()||!enabled||mode==1||level==null||level.isClientSide)return amount;
        budgets();double accepted=Math.max(0,Math.min(amount,Math.min(CAPACITY-credit,remaining(receivedThisTick))/PowerEnergy.ratio()));
        if(action==Actionable.MODULATE){credit+=accepted*PowerEnergy.ratio();receivedThisTick+=(long)Math.ceil(accepted*PowerEnergy.ratio());incoming(accepted*PowerEnergy.ratio());}return amount-accepted;
    }
    @Override public double extractAEPower(double amount,Actionable action,PowerMultiplier multiplier){
        if(input()||!enabled||mode!=0||!convert||level==null||level.isClientSide)return 0;budgets();
        double actual=Math.max(0,Math.min(multiplier.multiply(amount),Math.min(credit,remaining(outputThisTick))/PowerEnergy.ratio()));
        if(action==Actionable.MODULATE){double fe=actual*PowerEnergy.ratio();credit-=fe;outputThisTick+=(long)Math.ceil(fe);outgoing(fe);}return multiplier.divide(actual);
    }
    @Override public double getAEMaxPower(){return input()?0:CAPACITY/PowerEnergy.ratio();}
    @Override public double getAECurrentPower(){return !input()&&enabled&&mode==0&&convert?credit/PowerEnergy.ratio():0;}
    @Override public boolean isAEPublicPowerStorage(){return !input();}
    @Override public AccessRestriction getPowerFlow(){return AccessRestriction.READ;}
    private final class Port implements IEnergyStorage {
        @Override public int receiveEnergy(int request,boolean simulate){
            if(!canReceive()||level==null||level.isClientSide)return 0;budgets();int accepted=(int)Math.max(0,Math.min(request,Math.min(CAPACITY-credit,remaining(receivedThisTick))));
            if(!simulate&&accepted>0){credit+=accepted;receivedThisTick+=accepted;incoming(accepted);}return accepted;
        }
        @Override public int extractEnergy(int request,boolean simulate){
            if(!canExtract()||level==null||level.isClientSide)return 0;budgets();int offered=Math.min(Math.min(CAPACITY,Math.max(0,request)),remaining(outputThisTick));
            var source=IActionSource.empty();
            if(simulate)return (int)Math.min(offered,Math.floor(credit+PowerNetworkPolicy.available(node.getGrid(),policyTick(),(int)Math.ceil(Math.max(0,offered-credit)),mode,convert,source)));
            maintain(source);offered=Math.min(offered,remaining(outputThisTick));
            if(credit<offered){double got=withdrawOutput((int)Math.ceil(offered-credit),IActionSource.empty());credit+=got;if(got>0)setChanged();}
            int actual=(int)Math.min(offered,Math.floor(credit));credit-=actual;outputThisTick+=actual;outgoing(actual);return actual;
        }
        @Override public int getEnergyStored(){return (int)Math.floor(credit);}
        @Override public int getMaxEnergyStored(){return CAPACITY;}
        @Override public boolean canReceive(){return input()&&enabled&&mode!=0;}
        @Override public boolean canExtract(){return !input()&&enabled&&mode!=0;}
    }
}
