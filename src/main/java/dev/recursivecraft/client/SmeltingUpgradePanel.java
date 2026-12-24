package dev.recursivecraft.client;

import dev.recursivecraft.content.SmeltingHeat;
import dev.recursivecraft.network.NetworkLinkerUpgradePayloads;
import dev.recursivecraft.runtime.CraftResource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.neoforge.network.PacketDistributor;

/** Twenty-seven input/output cells, one heat marker and network-supplied fuel. */
public final class SmeltingUpgradePanel extends TerminalSidecarPanel {
    public static final int WIDTH=178, HEIGHT=312, GRID_X=8, INPUT_Y=109, OUTPUT_Y=211, HEAT_Y=281, COLS=9, ROWS=3;
    public static final int FUEL_X=62;
    private static final ResourceLocation ARROW=ResourceLocation.fromNamespaceAndPath("recursivecraft","textures/gui/smelting_arrow.png");
    private NetworkLinkerUpgradePayloads.State state;
    private int lastLane = -1;
    private SmeltingUpgradePanel(AbstractContainerScreen<?> screen, NetworkLinkerUpgradePayloads.State state) {
        super(screen,"smelting",WIDTH,HEIGHT); this.state=state;
    }
    static void receive(Screen screen, NetworkLinkerUpgradePayloads.State state, boolean opening) {
        if (!(screen instanceof AbstractContainerScreen<?> container) || !(screen instanceof NativeSmeltingTerminal terminal)) return;
        if (opening) new SmeltingUpgradePanel(container,state).show();
        else if (active instanceof SmeltingUpgradePanel panel && panel.screen==screen) panel.state=state;
        terminal.recursivecraft$updateUpgrade(state);
    }
    public static int slotAt(double x,double y,int top) {
        return hit(x,y,GRID_X,top,COLS*18,ROWS*18)?(int)(y-top)/18*COLS+(int)(x-GRID_X)/18:-1;
    }
    private ItemStack icon(String wire) {
        var resource=CraftResource.parse(wire);
        return resource==null?ItemStack.EMPTY:resource.itemStack(Minecraft.getInstance().level.registryAccess());
    }
    private float progress(int index) {
        if(index<0 || index>=state.smeltInputs().size() || state.smeltInputCounts().get(index)<=0) return 0;
        var mc=Minecraft.getInstance();
        var recipe=mc.level.getRecipeManager().getRecipeFor(RecipeType.SMELTING,new SingleRecipeInput(icon(state.smeltInputs().get(index))),mc.level);
        return recipe.isEmpty()?0:Math.clamp(state.smeltProgress().get(index)/(float)Math.max(1,recipe.get().value().getCookingTime()),0,1);
    }
    @Override void draw(GuiGraphics g,int mx,int my,float partial) {
        drawToggle(g,"自动补充",38,state.smeltRefill(),mx,my);
        drawToggle(g,"自动均分",56,state.smeltDistribute(),mx,my);
        drawToggle(g,"回传网络",74,state.smeltSend(),mx,my);
        text(g,"输入",8,97);
        text(g,"输出",8,199);
        AeUi.wellFrame(g,GRID_X-1,INPUT_Y-1,164,56);
        AeUi.wellFrame(g,GRID_X-1,OUTPUT_Y-1,164,56);
        int selected=slotAt(mx,my,INPUT_Y), first=-1;
        boolean retained = false;
        for(int i=0;i<COLS*ROWS;i++) {
            int x=GRID_X+i%COLS*18, y=INPUT_Y+i/COLS*18;
            AeUi.slotFrame(g,x,y,AeUi.PANEL);
            ItemStack input=icon(state.smeltInputs().get(i));
            int count=state.smeltInputCounts().get(i);
            if(count>0 && !input.isEmpty()) {
                if(first<0)first=i;
                if (selected == i) lastLane = i;
                if (lastLane == i) retained = true;
                input.setCount(count); drawStack(g,input,x,y,mx,my);
            }
            y=OUTPUT_Y+i/COLS*18;
            AeUi.slotFrame(g,x,y,AeUi.PANEL);
            if(i<state.smeltOutputs().size()) {
                var output=state.smeltOutputs().get(i); ItemStack stack=icon(output.resource());
                stack.setCount((int)Math.min(Integer.MAX_VALUE,output.amount())); drawStack(g,stack,x,y,mx,my);
            }
        }
        int lane = retained ? lastLane : first;
        if (!retained) lastLane = -1;
        float value=progress(lane);
        // The native sprite contains opaque C6C6C6 background; this extracted copy masks it out.
        g.pose().pushPose();
        g.pose().translate(WIDTH/2.0+8,169,0);
        g.pose().mulPose(com.mojang.math.Axis.ZP.rotationDegrees(90));
        g.setColor(.55f,.55f,.55f,1);
        g.blit(ARROW,0,0,0,0,24,16,24,16);
        g.setColor(1,1,1,1);
        int fill=(int)Math.ceil(value*24);
        if(fill>0)g.blit(ARROW,0,0,0,0,fill,16,24,16);
        g.pose().popPose();
        if(lane>=0 && hit(mx,my,WIDTH/2-8,169,16,24))g.renderTooltip(Minecraft.getInstance().font,
                Component.literal("第 "+(lane+1)+" 个输入槽 · "+Math.round(value*100)+"%"),mx,my);
        text(g,"热源",8,269);
        AeUi.wellFrame(g,7,HEAT_Y-1,20,20);
        for(int i=0;i<state.smeltHeat().size();i++) {
            int x=8+i*18;
            AeUi.slotFrame(g,x,HEAT_Y,AeUi.PANEL);
            ItemStack stack=icon(state.smeltHeat().get(i));
            if(!stack.isEmpty()) {
                g.renderItem(stack,x+1,HEAT_Y+1);
                if(hit(mx,my,x,HEAT_Y,18,18)) {
                    int tier=SmeltingHeat.tier(stack);
                    double bonus=state.smeltHeatSpeed().get(i);
                    String speed=tier==6&&bonus<=0?"未识别耗时，暂无速度加成":
                            "+"+String.format(java.util.Locale.ROOT,"%.2f",bonus)+"/刻";
                    g.renderTooltip(Minecraft.getInstance().font,Component.literal(stack.getHoverName().getString()+" · 等级 "+tier+" · "+speed),mx,my);
                }
            }
        }
        text(g,"燃料",FUEL_X,269);
        AeUi.wellFrame(g,FUEL_X-1,HEAT_Y-1,20,20);
        AeUi.slotFrame(g,FUEL_X,HEAT_Y,AeUi.PANEL);
        if(!state.smeltFuel().isEmpty())g.renderItem(state.smeltFuel(),FUEL_X+1,HEAT_Y+1);
        if(state.smeltPower()) {
            var key=dev.recursivecraft.integration.ae2.AeFeFuelBridge.key();
            if(key!=null)appeng.api.client.AEKeyRendering.drawInGui(Minecraft.getInstance(),g,FUEL_X+1,HEAT_Y+1,key);
        }
        if(hit(mx,my,FUEL_X,HEAT_Y,18,18))g.renderTooltip(Minecraft.getInstance().font,java.util.List.of(
                Component.literal(state.smeltPower()?"FE":state.smeltFuel().isEmpty()?"选择网络燃料":state.smeltFuel().getHoverName().getString()),
                Component.literal(state.smeltPower()?"自动扣取网络 FE · 20 FE / 进度，标准配方 4,000 FE":"自动扣取网络库存 · 岩浆支持桶或 1,000 mB 流体"),
                Component.literal("中键选择终端燃料或 FE · 右键空手清除")),
                java.util.Optional.empty(),mx,my);
    }
    private void drawToggle(GuiGraphics g,String label,int y,boolean value,int mx,int my) {
        text(g,label,8,y+6);
        JoinedUpgradeSidecar.toggleRow(g,136,y,value,hit(mx,my,136,y,34,18));
    }
    private void drawStack(GuiGraphics g,ItemStack stack,int x,int y,int mx,int my) {
        if(stack.isEmpty())return;
        var font=Minecraft.getInstance().font;
        g.renderItem(stack,x+1,y+1);g.renderItemDecorations(font,stack,x+1,y+1);
        if(hit(mx,my,x,y,18,18))g.renderTooltip(font,stack,mx,my);
    }
    private void configure(String action,String value,int number) {
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure("smelting",action,value,number));
    }
    /** Native terminal middle selection copies a fuel/heat key; it never takes stock. */
    public static boolean selectKey(appeng.api.stacks.AEKey key) {
        String action,value="";
        if(dev.recursivecraft.integration.ae2.AeFeFuelBridge.isFE(key))action="smelt_fuel_fe";
        else if(key instanceof appeng.api.stacks.AEFluidKey fluid && fluid.getFluid()==net.minecraft.world.level.material.Fluids.LAVA) {
            action="smelt_fuel";value=CraftResource.item(net.minecraft.world.item.Items.LAVA_BUCKET).wire();
        } else if(key instanceof appeng.api.stacks.AEItemKey item) {
            ItemStack stack=item.getReadOnlyStack();
            if(SmeltingHeat.tier(stack)>0)action="smelt_heat";
            else if(dev.recursivecraft.runtime.SmeltingFuelService.accepts(stack))action="smelt_fuel";
            else return false;
            value=CraftResource.item(stack).wire();
        } else return false;
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure("smelting",action,value,0));
        UpgradeClickSound.play();return true;
    }
    public static net.minecraft.client.renderer.Rect2i markerDropArea(Screen screen,boolean fuel) {
        return active instanceof SmeltingUpgradePanel panel && panel.screen==screen
                ?panel.shell.rect(fuel?FUEL_X:8,HEAT_Y,18,18):null;
    }
    public static void dropMarker(Screen screen,ItemStack stack,boolean fuel) {
        if(markerDropArea(screen,fuel)==null || stack.isEmpty())return;
        PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.Configure("smelting",
                fuel?"smelt_fuel":"smelt_heat",CraftResource.item(stack).wire(),0));
        UpgradeClickSound.play();
    }
    public static void dropFe(Screen screen) {
        if(markerDropArea(screen,true)!=null)PacketDistributor.sendToServer(
                new NetworkLinkerUpgradePayloads.Configure("smelting","smelt_fuel_fe","",0));
    }
    @Override void click(double x,double y,int button) {
        if(button!=0 && button!=1)return;
        boolean[] flags={state.smeltRefill(),state.smeltDistribute(),state.smeltSend()};
        for(int i=0;i<3;i++)if(button==0&&hit(x,y,136,38+i*18,34,18)) {
            flags[i]=!flags[i];configure("smelting",flags[0]+"|"+flags[1]+"|"+flags[2],0);UpgradeClickSound.play();return;
        }
        boolean half=button==1;var carried=screen.getMenu().getCarried();
        int index=slotAt(x,y,INPUT_Y);
        if(index>=0) {
            if(Screen.hasShiftDown() || carried.isEmpty())configure(Screen.hasShiftDown()?"smelt_take_input_quick":half?"smelt_take_input_half":"smelt_take_input","",index);
            else PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.PlaceCarried("smelting","input",index,half));
            UpgradeClickSound.play();return;
        }
        index=slotAt(x,y,OUTPUT_Y);
        if(index>=0&&index<state.smeltOutputs().size()) {
            configure(Screen.hasShiftDown()?"smelt_take_quick":half?"smelt_take_half":"smelt_take",state.smeltOutputs().get(index).resource(),index);UpgradeClickSound.play();return;
        }
        if(hit(x,y,FUEL_X,HEAT_Y,18,18)) {
            if(carried.isEmpty()) { if(button==1)configure("smelt_clear_fuel","",0); }
            else PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.PlaceCarried("smelting","fuel",0));
            UpgradeClickSound.play();return;
        }
        for(int i=0;i<state.smeltHeat().size();i++)if(hit(x,y,8+i*18,HEAT_Y,18,18)) {
            if(carried.isEmpty())configure("smelt_clear_heat","",i);
            else PacketDistributor.sendToServer(new NetworkLinkerUpgradePayloads.PlaceCarried("smelting","heat",i));
            UpgradeClickSound.play();return;
        }
    }
}
