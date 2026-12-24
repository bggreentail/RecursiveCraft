package dev.recursivecraft.content;

import appeng.api.stacks.*;
import appeng.menu.AEBaseMenu;
import appeng.menu.guisync.GuiSync;
import com.google.gson.*;
import dev.recursivecraft.search.MossBusRuleMerge.Rule;
import java.util.*;
import net.minecraft.nbt.TagParser;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

/** Only player slots are real inventory. Rule markers and exposure previews are locked synchronization views. */
public final class MossInterfaceMenu extends AEBaseMenu {
    public static final int PLAYER_SLOTS=36,SAMPLE_START=36,PREVIEW_START=99;
    private final MossInterfaceBlockEntity host;
    private final SimpleContainer samples=new SimpleContainer(63),preview=new SimpleContainer(54);
    @GuiSync(20) public boolean enabled=true;
    @GuiSync(21) public String status="准备视图";
    @GuiSync(22) public String books="[]";
    @GuiSync(23) public int maintain=64;
    @GuiSync(24) public long reserve;
    @GuiSync(25) public int sides=63;
    @GuiSync(26) public String quantities="[]";
    @GuiSync(27) public int kinds;
    @GuiSync(28) public String actionError="";
    @GuiSync(29) public boolean ready;
    @GuiSync(30) public long epoch;
    @GuiSync(31) public int quota;
    @GuiSync(32) public String warning="";
    @GuiSync(33) public boolean rulesAccepted;
    @GuiSync(34) public String ruleToken="";
    @GuiSync(35) public String settingsAck="";
    private String cachedBooks="",cachedQuantities="";
    private List<Rule> decodedBooks=List.of();
    private JsonArray decodedQuantities=new JsonArray();
    public MossInterfaceMenu(MenuType<?> type,int id,Inventory inventory,MossInterfaceBlockEntity host){
        super(type,id,inventory,host);this.host=host;
        for(int i=0;i<36;i++)addSlot(new Slot(inventory,i,MossInterfaceLayout.playerX(i),MossInterfaceLayout.playerY(i)));
        locked(samples);locked(preview);registerClientAction("moss_interface",String.class,this::handle);
    }
    private void locked(SimpleContainer container){for(int i=0;i<container.getContainerSize();i++)addSlot(new Slot(container,i,-10000,-10000){
        @Override public boolean isActive(){return false;}
        @Override public boolean mayPlace(ItemStack stack){return false;}
        @Override public boolean mayPickup(Player player){return false;}
        @Override public ItemStack remove(int amount){return ItemStack.EMPTY;}
    });}
    public List<Rule> rules(){if(!books.equals(cachedBooks)){decodedBooks=MossBusRules.decode(books);cachedBooks=books;}return decodedBooks;}
    public AEItemKey sample(int slot){return key(SAMPLE_START+slot,slot,63);}
    public AEItemKey preview(int slot){return key(PREVIEW_START+slot,slot,54);}
    private AEItemKey key(int menuSlot,int slot,int size){return slot<0||slot>=size||getSlot(menuSlot).getItem().isEmpty()?null:AEItemKey.of(getSlot(menuSlot).getItem());}
    private JsonArray quantity(int slot){
        if(!quantities.equals(cachedQuantities)){decodedQuantities=JsonParser.parseString(quantities).getAsJsonArray();cachedQuantities=quantities;}
        return slot>=0&&slot<decodedQuantities.size()?decodedQuantities.get(slot).getAsJsonArray():new JsonArray();
    }
    public long amount(int slot){var row=quantity(slot);return row.size()<1?0:row.get(0).getAsLong();}
    public long retained(int slot){var row=quantity(slot);return row.size()<2?reserve:row.get(1).getAsLong();}
    public int maintained(int slot){var row=quantity(slot);return row.size()<4?maintain:row.get(3).getAsInt();}
    public boolean customMaintain(int slot){var row=quantity(slot);return row.size()>4&&row.get(4).getAsBoolean();}
    public boolean customReserve(int slot){var row=quantity(slot);return row.size()>2&&row.get(2).getAsBoolean();}
    public void action(String operation,JsonObject data){var json=data.deepCopy();json.addProperty("op",operation);sendClientAction("moss_interface",json.toString());}
    public void action(String operation){action(operation,new JsonObject());}
    public void addSample(AEItemKey key){if(key==null)return;var json=new JsonObject();json.addProperty("key",key.toTagGeneric(getPlayer().registryAccess()).toString());action("sample_add",json);}
    private AEItemKey readKey(JsonObject json){String text=json.get("key").getAsString();if(text.length()>8192)throw new IllegalArgumentException("样本组件过大");try{var key=AEKey.fromTagGeneric(getPlayer().registryAccess(),TagParser.parseTag(text));if(key instanceof AEItemKey item)return item;}catch(Exception ignored){}throw new IllegalArgumentException("物品键无效");}
    private void handle(String raw){
        if(isClientSide()||!stillValid(getPlayer())||raw==null||raw.length()>30000)return;
        String request="";
        try{
            var json=JsonParser.parseString(raw).getAsJsonObject();String operation=json.get("op").getAsString();actionError="";
            if(operation.equals("settings")&&json.has("request")){request=json.get("request").getAsString();if(request.length()>64)throw new IllegalArgumentException("无效保存请求");}
            switch(operation){
                case "toggle"->host.enabled(!host.enabled());
                case "confirm_rules"->host.confirmRules(json.get("expected").getAsString(),json.get("accept").getAsBoolean());
                case "sample_add"->host.addSample(readKey(json));
                case "sample_remove"->{int index=json.get("index").getAsInt();if(index<0||index>=host.samples().size()||!host.samples().get(index).equals(readKey(json)))throw new IllegalArgumentException("样本已变化");host.removeSample(index);}
                case "rule_add","rule_update","rule_remove"->{
                    var next=new ArrayList<>(host.rules());
                    if(operation.equals("rule_add"))next.add(MossBusRules.decodeRule(json.getAsJsonObject("rule")));
                    else{int index=json.get("index").getAsInt();if(index<0||index>=next.size()||!next.get(index).equals(MossBusRules.decodeRule(json.getAsJsonObject("expected"))))throw new IllegalArgumentException("规则已变化，请重新选择");
                        if(operation.equals("rule_remove"))next.remove(index);else next.set(index,MossBusRules.decodeRule(json.getAsJsonObject("rule")));}
                    host.setRules(next);
                }
                case "settings"->{
                    var numbers=MossInterfaceNumbers.parse(json.get("reserve").getAsString(),json.get("maintain").getAsString());long retained=numbers.reserve();int target=numbers.maintain();
                    if(json.has("slot")){int slot=json.get("slot").getAsInt();var key=readKey(json);if(!key.equals(host.binding(slot)))throw new IllegalArgumentException("预览已变化，请重新选择");
                        boolean inherit=json.has("inherit")&&json.get("inherit").getAsBoolean();host.settings(key,inherit?null:retained,inherit?null:target);}
                    else host.settings(retained,target);
                }
                default->{return;}
            }
        }catch(Exception exception){actionError=exception instanceof IllegalArgumentException&&exception.getMessage()!=null?exception.getMessage():"无效接口配置";}
        if(!request.isEmpty())settingsAck=request;
        broadcastChanges();
    }
    @Override public void broadcastChanges(){
        if(!isClientSide()){
            enabled=host.enabled();status=host.status();books=MossBusRules.encode(host.rules());maintain=host.defaultMaintain();reserve=host.defaultReserve();sides=host.sides();kinds=host.kinds();quota=host.quota();
            ready=host.ready();epoch=host.epoch();
            warning=host.warning();rulesAccepted=host.rulesAccepted();ruleToken=host.ruleToken();
            var exact=host.samples();for(int i=0;i<63;i++)samples.setItem(i,i<exact.size()?exact.get(i).toStack(1):ItemStack.EMPTY);
            var data=new JsonArray();for(int i=0;i<54;i++){var key=host.binding(i);preview.setItem(i,key==null?ItemStack.EMPTY:key.toStack(1));var row=new JsonArray();row.add(host.amount(i));row.add(key==null?reserve:host.reserve(key));row.add(key!=null&&host.customReserve(key));row.add(key==null?maintain:host.maintain(key));row.add(key!=null&&host.customMaintain(key));data.add(row);}quantities=data.toString();
        }
        super.broadcastChanges();
    }
    @Override public boolean stillValid(Player player){return super.stillValid(player)&&!host.isRemoved()&&player.level()==host.getLevel()
        &&player.distanceToSqr(host.getBlockPos().getCenter())<=64&&player.mayInteract(player.level(),host.getBlockPos())&&host.canUse(player);}
    @Override public void clicked(int index,int button,ClickType type,Player player){if(index<PLAYER_SLOTS&&stillValid(player))super.clicked(index,button,type,player);}
    @Override public void setFilter(int slot,ItemStack item){}
    @Override public void doAction(net.minecraft.server.level.ServerPlayer player,appeng.helpers.InventoryAction action,int slot,long id){if(slot>=0&&slot<PLAYER_SLOTS&&stillValid(player))super.doAction(player,action,slot,id);}
    @Override public ItemStack quickMoveStack(Player player,int index){
        if(index<0||index>=36||!stillValid(player))return ItemStack.EMPTY;var slot=getSlot(index);if(!slot.hasItem())return ItemStack.EMPTY;
        var stack=slot.getItem();var copy=stack.copy();if(!moveItemStackTo(stack,index<9?9:0,index<9?36:9,false))return ItemStack.EMPTY;
        if(stack.isEmpty())slot.setByPlayer(ItemStack.EMPTY);else slot.setChanged();slot.onTake(player,stack);return copy;
    }
}
