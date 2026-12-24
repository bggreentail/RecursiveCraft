package dev.recursivecraft.content;

import appeng.api.config.*;
import appeng.api.stacks.*;
import appeng.core.definitions.AEItems;
import appeng.menu.AEBaseMenu;
import appeng.menu.guisync.GuiSync;
import com.google.gson.*;
import java.util.*;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

/** Real upgrade/player slots, synchronization-only ghost slots, authoritative AE menu actions. */
public final class MossIOBusMenu extends AEBaseMenu {
    public static final int REAL_SLOTS=41, GHOST_SLOTS=63;
    private final MossIOController bus;
    @GuiSync(20) public boolean inputOn=false;
    @GuiSync(21) public boolean outputOn=false;
    @GuiSync(22) public String inputQuery="";
    @GuiSync(23) public String outputQuery="";
    @GuiSync(24) public String inputBindings="{}";
    @GuiSync(25) public String outputBindings="{}";
    @GuiSync(26) public String inputError="";
    @GuiSync(27) public String outputError="";
    @GuiSync(28) public int capacity=18;
    @GuiSync(29) public String redstone="IGNORE";
    @GuiSync(30) public String fuzzy="IGNORE_ALL";
    @GuiSync(31) public String scheduling="DEFAULT";
    @GuiSync(32) public boolean craftOnly;
    @GuiSync(33) public boolean connected;
    @GuiSync(34) public String actionError="";
    @GuiSync(35) public String inputBooks="[]";
    @GuiSync(36) public String outputBooks="[]";
    @GuiSync(37) public int priority;
    @GuiSync(38) public String containerScheduling="ROUND_ROBIN";
    @GuiSync(39) public boolean rateUnlocked;
    @GuiSync(40) public boolean customRate;
    @GuiSync(41) public int inputRate=MossTransferSettings.DEFAULT_RATE;
    @GuiSync(42) public int outputRate=MossTransferSettings.DEFAULT_RATE;
    private String cachedInputBooks="",cachedOutputBooks="";
    private List<dev.recursivecraft.search.MossBusRuleMerge.Rule> inputRules=List.of(),outputRules=List.of();
    public MossIOBusMenu(MenuType<?> type,int id,Inventory inventory,MossIOBusPart bus) {
        this(type,id,inventory,bus,bus.io());
    }
    public MossIOBusMenu(MenuType<?> type,int id,Inventory inventory,MossIOInterfaceBlockEntity block){this(type,id,inventory,block,block.io());}
    private MossIOBusMenu(MenuType<?> type,int id,Inventory inventory,Object host,MossIOController bus){
        super(type,id,inventory,host); this.bus=bus;
        var upgrades=bus.getUpgrades();
        for(int i=0;i<5;i++){
            final int index=i;
            addSlot(new Slot(upgrades.toContainer(),i,MossIOBusLayout.UPGRADE_X,MossIOBusLayout.UPGRADE_Y+i*MossIOBusLayout.PITCH){
                @Override public boolean mayPlace(ItemStack stack){return upgrades.isItemValid(index,stack);}
                @Override public int getMaxStackSize(){return upgrades.getSlotLimit(index);}
            });
        }
        for(int i=0;i<36;i++)addSlot(new Slot(inventory,i,MossIOBusLayout.playerX(i),MossIOBusLayout.playerY(i)));
        for(boolean importing:new boolean[]{true,false}) {
            var wrapper=bus.samples(importing).createMenuWrapper();
            for(int i=0;i<GHOST_SLOTS;i++) {
                addSlot(new Slot(wrapper.toContainer(),i,-10000,-10000){
                    @Override public boolean isActive(){return false;}
                    @Override public boolean mayPlace(ItemStack stack){return false;}
                    @Override public boolean mayPickup(Player player){return false;}
                    @Override public ItemStack remove(int amount){return ItemStack.EMPTY;}
                });
            }
        }
        registerClientAction("moss",String.class,this::handle);
    }
    public String query(boolean importing){return importing?inputQuery:outputQuery;}
    public List<dev.recursivecraft.search.MossBusRuleMerge.Rule> rules(boolean importing){
        String json=importing?inputBooks:outputBooks;
        if(importing&&!json.equals(cachedInputBooks)){inputRules=MossBusRules.decode(json);cachedInputBooks=json;}
        if(!importing&&!json.equals(cachedOutputBooks)){outputRules=MossBusRules.decode(json);cachedOutputBooks=json;}
        return importing?inputRules:outputRules;
    }
    public String bindings(boolean importing){return importing?inputBindings:outputBindings;}
    public String error(boolean importing){return !actionError.isEmpty()?actionError:importing?inputError:outputError;}
    public boolean enabled(boolean importing){return importing?inputOn:outputOn;}
    public GenericStack marker(boolean importing,int index) {
        if(index<0||index>=GHOST_SLOTS)return null;
        return GenericStack.fromItemStack(slots.get(REAL_SLOTS+(importing?0:GHOST_SLOTS)+index).getItem());
    }
    public boolean hasUpgrade(net.minecraft.world.level.ItemLike item){return bus.getUpgrades().isInstalled(item);}
    public void action(String operation,boolean importing,String value) {
        var json=new JsonObject();json.addProperty("op",operation);json.addProperty("input",importing);json.addProperty("value",value);
        sendClientAction("moss",json.toString());
    }
    public void query(boolean importing,String text,Map<String,String> bindings) {
        var json=new JsonObject();json.addProperty("text",text);json.add("bindings",new Gson().toJsonTree(bindings));action("query",importing,json.toString());
    }
    public void addMarker(boolean importing,AEKey key) {
        if(key!=null){String tag=key.toTagGeneric(getPlayer().registryAccess()).toString();if(tag.length()>8192){actionError="样本组件过大";return;}action("add",importing,tag);}
    }
    private void handle(String raw) {
        if(isClientSide()||!stillValid(getPlayer())||raw==null||raw.length()>16000)return;
        try {
            var json=JsonParser.parseString(raw).getAsJsonObject();boolean importing=json.get("input").getAsBoolean();String value=json.get("value").getAsString();
            actionError="";
            switch(json.get("op").getAsString()) {
                case "toggle" -> bus.setEnabled(importing,!bus.enabled(importing));
                case "query" -> {
                    var rule=JsonParser.parseString(value).getAsJsonObject();bus.setQuery(importing,rule.get("text").getAsString(),MossIOBusPart.decodeBindings(rule.get("bindings").toString()));
                }
                case "rule_add", "rule_update", "rule_remove" -> {
                    var rules=new ArrayList<>(bus.rules(importing));String operation=json.get("op").getAsString();
                    if(operation.equals("rule_remove")){var object=JsonParser.parseString(value).getAsJsonObject();int index=object.get("index").getAsInt();
                        if(index<0||index>=rules.size()||!rules.get(index).equals(MossBusRules.decodeRule(object.getAsJsonObject("expected")))){actionError="规则已变化，请重新选择";break;}rules.remove(index);}
                    else{var object=JsonParser.parseString(value).getAsJsonObject();var rule=MossBusRules.decodeRule(object);
                        if(rule.text().isBlank()||rule.text().equals("!")||rule.text().equals("！"))return;
                        if(operation.equals("rule_add"))rules.add(rule);
                        else{int index=object.get("index").getAsInt();
                            if(index<0||index>=rules.size()||!rules.get(index).equals(MossBusRules.decodeRule(object.getAsJsonObject("expected")))){actionError="规则已变化，请重新选择";break;}rules.set(index,rule);}}
                    bus.setRules(importing,rules);
                }
                case "priority" -> appeng.menu.MenuOpener.open(appeng.menu.implementations.PriorityMenu.TYPE,getPlayer(),getLocator());
                case "add" -> {
                    if(value.length()>8192){actionError="样本组件过大";break;}
                    var key=AEKey.fromTagGeneric(getPlayer().registryAccess(),TagParser.parseTag(value));
                    if(key==null||!(key instanceof AEItemKey||key instanceof AEFluidKey)){actionError="不支持此资源";break;}
                    var inventory=bus.samples(importing);if(inventory.keySet().contains(key))break;
                    var rule=MossBusFilterCatalog.compile(getPlayer().getServer(),bus.query(importing),bus.bindings(importing),63);
                    if(!rule.valid()){actionError=rule.error();break;}
                    if(inventory.keySet().size()+rule.terms()>=bus.capacity()){actionError="过滤条件已满";break;}
                    for(int i=0;i<bus.capacity();i++)if(inventory.getKey(i)==null){inventory.setStack(i,new GenericStack(key,1));bus.changed();break;}
                }
                case "remove" -> {int index=Integer.parseInt(value);if(index>=0&&index<63){bus.samples(importing).setStack(index,null);bus.changed();}}
                case "redstone" -> {if(hasUpgrade(AEItems.REDSTONE_CARD)){var modes=RedstoneMode.values();bus.getConfigManager().putSetting(Settings.REDSTONE_CONTROLLED,modes[(bus.getRSMode().ordinal()+1)%modes.length]);}}
                case "fuzzy" -> {if(hasUpgrade(AEItems.FUZZY_CARD)){var modes=FuzzyMode.values();var current=bus.getConfigManager().getSetting(Settings.FUZZY_MODE);bus.getConfigManager().putSetting(Settings.FUZZY_MODE,modes[(current.ordinal()+1)%modes.length]);}}
                case "book_order", "container_order" -> bus.setOrder(json.get("op").getAsString().equals("book_order"),MossTransferSettings.Order.valueOf(value));
                case "rate" -> bus.setRate(importing,MossTransferSettings.parse(value));
                case "rate_reset" -> bus.resetRate();
                case "craft" -> {if(hasUpgrade(AEItems.CRAFTING_CARD)){var current=bus.getConfigManager().getSetting(Settings.CRAFT_ONLY);bus.getConfigManager().putSetting(Settings.CRAFT_ONLY,current==YesNo.YES?YesNo.NO:YesNo.YES);}}
                default -> {return;}
            }
            broadcastChanges();
        }catch(IllegalArgumentException exception){actionError="无效或过长的过滤配置";}
        catch(Exception exception){actionError="无效过滤配置";}
    }
    @Override public void broadcastChanges() {
        if(!isClientSide()) {
            bus.compile();inputOn=bus.enabled(true);outputOn=bus.enabled(false);inputQuery=bus.query(true);outputQuery=bus.query(false);
            inputBindings=new Gson().toJson(bus.bindings(true));outputBindings=new Gson().toJson(bus.bindings(false));
            inputBooks=MossBusRules.encode(bus.rules(true));outputBooks=MossBusRules.encode(bus.rules(false));priority=bus.getPriority();
            inputError=bus.error(true);outputError=bus.error(false);capacity=bus.capacity();connected=bus.getMainNode().isActive();
            redstone=bus.getRSMode().name();fuzzy=bus.getConfigManager().getSetting(Settings.FUZZY_MODE).name();
            scheduling=bus.bookmarkOrder().name();containerScheduling=bus.containerOrder().name();rateUnlocked=bus.rateUnlocked();customRate=bus.customRate();inputRate=bus.rate(true);outputRate=bus.rate(false);craftOnly=bus.getConfigManager().getSetting(Settings.CRAFT_ONLY)==YesNo.YES;
        }
        super.broadcastChanges();
    }
    @Override public boolean stillValid(Player player) {
        if(!super.stillValid(player)||!bus.host().canUseIo(player))return false;
        var pos=bus.host().getBlockEntity().getBlockPos();
        return player.distanceToSqr(pos.getX()+.5,pos.getY()+.5,pos.getZ()+.5)<=64;
    }
    @Override public void clicked(int index,int button,ClickType type,Player player) {if(index<REAL_SLOTS)super.clicked(index,button,type,player);}
    @Override public void setFilter(int slot,ItemStack item) { } // AE generic filter packets must not bypass this menu's capacity checks.
    @Override public void doAction(net.minecraft.server.level.ServerPlayer player,appeng.helpers.InventoryAction action,int slot,long id) {if(slot>=0&&slot<REAL_SLOTS&&stillValid(player))super.doAction(player,action,slot,id);}
    @Override public ItemStack quickMoveStack(Player player,int index) {
        if(index<0||index>=REAL_SLOTS||!stillValid(player))return ItemStack.EMPTY;
        var slot=slots.get(index);if(!slot.hasItem()||!slot.mayPickup(player))return ItemStack.EMPTY;
        var stack=slot.getItem();var copy=stack.copy();
        if(index<5){if(!moveItemStackTo(stack,5,REAL_SLOTS,true))return ItemStack.EMPTY;}
        else if(!moveItemStackTo(stack,0,5,false)) {
            if(index<14){if(!moveItemStackTo(stack,14,REAL_SLOTS,false))return ItemStack.EMPTY;}
            else if(!moveItemStackTo(stack,5,14,false))return ItemStack.EMPTY;
        }
        if(stack.isEmpty())slot.setByPlayer(ItemStack.EMPTY);else slot.setChanged();slot.onTake(player,stack);return copy;
    }
}
