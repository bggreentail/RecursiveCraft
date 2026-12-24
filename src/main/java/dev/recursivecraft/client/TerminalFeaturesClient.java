package dev.recursivecraft.client;

import dev.recursivecraft.network.TerminalFeaturePayloads;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid="recursivecraft",value=Dist.CLIENT)
public final class TerminalFeaturesClient {
    private static String pending="";
    private static net.minecraft.client.gui.screens.Screen pendingScreen;
    static void cancelPendingOpen() { pending=""; pendingScreen=null; }
    static void cancelPendingExcept(String page) { if(!pending.equals(page)) cancelPendingOpen(); }
    static void cancelPendingOn(net.minecraft.client.gui.screens.Screen screen) { if(pendingScreen==screen) cancelPendingOpen(); }
    private static boolean selecting;
    static net.minecraft.core.BlockPos firstCorner;
    /** 等一条「打开选区设置」的回包：feature + 源下标（-1 = 没有在等）。 */
    private static String settingsFeature="";
    private static int settingsSource=-1;
    /** 「我刚按了确定，在等这一帧回包」——用来决定响"建成"还是"没落上"（规范 10 §2.A-1）。 */
    private static boolean awaitingCreate;

    /**
     * 选区模式里对准一条选区按中键 → 请服务端把那份列表回一份，再弹设置面板。
     *
     * <p>为什么不让客户端拿手上那份镜像直接开：镜像是**只发启用中条目、且不带倍率**的，
     * 而设置面板要显示「开关」和「加速倍率」的真值，只能看服务端那份全量（含未启用条目）。
     */
    static void requestRegionSettings(String feature,int source) {
        if(feature.equals("mining_region")){send(feature,"settings","",source);return;}
        if(!RegionSettingsScreen.supports(feature))return;
        settingsFeature=feature;settingsSource=source;
        send(feature,"settings","",source);
    }

    static boolean selectingRegion(){return selecting;}
    /**
     * 加速倍率文案。
     *
     * <p>标称倍率与实际打满的倍率分开显示：加速预算被服务端健康度收缩、或机器一次只肯干这么多活时，
     * 实际值会低于标称值 —— 把真实数字摆出来，比只显示 ×N 诚实。
     */
    private static String factorText(int factor,int effective){
        return effective>0&&effective<factor?"×"+factor+"（实际 ×"+effective+"）":"×"+factor;
    }
    public static void open(String feature) {
        if(feature.equals("acceleration")){NetworkLinkerUpgradeClient.open(feature);return;}
        var screen=Minecraft.getInstance().screen;
        if(screen instanceof NativeSmeltingTerminal && java.util.Set.of("growth","detector").contains(feature)
                && !NetworkLinkerUpgradeClient.awaiting(screen,feature)) { NetworkLinkerUpgradeClient.open(feature); return; }
        pending=feature; pendingScreen=screen; send(feature,"open","",0);
    }
    public static void send(String feature,String action,String value,int number) {
        PacketDistributor.sendToServer(new TerminalFeaturePayloads.Request(feature,action,value,number));
    }
    public static void receive(TerminalFeaturePayloads.Reply packet) {
        var mc=Minecraft.getInstance();var data=packet.data();
        if (packet.feature().equals("power")) { PowerUpgradePanel.receive(mc.screen,data); return; }
        if((packet.feature().equals("acceleration")||packet.feature().equals("acceleration_live"))&&data.contains("stored"))AccelerationUpgradeClient.receive(data);
        if((packet.feature().equals("acceleration")||packet.feature().equals("acceleration_live"))&&data.contains("stored")) {
            // 加速升级的侧车：开着就刷数据；没开则是「点了加速页签」那条回包 → 挂上
            if(AccelerationUpgradePanel.isOpenOn(mc.screen))AccelerationUpgradePanel.receive(data);
            else if(packet.feature().equals("acceleration"))NetworkLinkerUpgradeClient.onAccelerationState(data);
        }
        if(packet.feature().equals("tools")){ToolUpgradeClient.receive(data);return;}
        if(data.contains("feedback")) {
            if(packet.feature().equals("acceleration") && data.getBoolean("quiet")) {
                if(mc.player!=null)mc.player.displayClientMessage(Component.literal(data.getString("feedback")),true);
                if(data.getBoolean("failed"))AccelerationSound.refuse();
                else AccelerationSound.engage(data.getInt("accel_factor"),
                        data.contains("accel_pos")?net.minecraft.core.BlockPos.of(data.getLong("accel_pos")):null);
            } else OperationFeedback.show(Component.literal(data.getString("feedback")),data.getBoolean("failed"));
        }
        if(packet.feature().equals("growth") && data.contains("applied")) {
            int applied=data.getInt("applied");
            boolean quantum = data.getString("upgrade_kind").equals("quantum");
            OperationFeedback.show(Component.literal(applied>0
                    ? quantum ? "量子核心升级已启用" : "已投入 "+applied+" 个，升级生效"
                    : quantum ? "量子核心不可用或已升级" : "AE 库存不足，未投入材料"),applied<=0);
        }
        if(packet.feature().equals("acceleration")&&data.contains("machines"))WorldFeatureOverlay.receive(data);
        if(packet.feature().equals("acceleration_live")) {
            WorldFeatureOverlay.receive(data);
            var machines=data.getList("machines",net.minecraft.nbt.Tag.TAG_COMPOUND);
            net.minecraft.nbt.CompoundTag feedbackMachine=null;
            for(int i=0;i<machines.size();i++)if(!machines.getCompound(i).getBoolean("region")) {
                feedbackMachine=machines.getCompound(i);break;
            }
            if(mc.player!=null && mc.screen==null && feedbackMachine!=null) {
                int factor=feedbackMachine.getInt("factor");
                int effective=feedbackMachine.getInt("effective");
                boolean fluid=feedbackMachine.getBoolean("fluid_paid");
                if(mc.hitResult instanceof BlockHitResult hit)for(int i=0;i<machines.size();i++) {
                    var machine=machines.getCompound(i);
                    if(!machine.getBoolean("region")&&machine.getLong("display_pos")==hit.getBlockPos().asLong()
                            && machine.getString("dimension").equals(mc.level.dimension().location().toString())){
                        factor=machine.getInt("factor");
                        effective=machine.getInt("effective");
                        fluid=machine.getBoolean("fluid_paid");
                    }
                }
                mc.player.displayClientMessage(Component.literal("加速倍率 "+factorText(factor,effective)
                        +"  "+AccelerationUpgradeClient.remainingText(fluid)),true);
            }
            return;
        }
        if(data.getBoolean("quiet"))return;
        if(packet.feature().equals("mining_region")&&mc.screen instanceof MiningRegionScreen screen){screen.receive(data);return;}
        if(packet.feature().equals("growth") && TerminalSidecarPanel.active instanceof CraftingCpuSidecar
                && TerminalSidecarPanel.isOpenOn(mc.screen)) {
            CraftingCpuSidecar.receive(mc.screen, data);return;
        }
        if(packet.feature().equals("growth") && mc.screen instanceof TerminalGrowthScreen screen){screen.receive(data);return;}
        // 终端选区列表那条链路现在有**两份**（磁铁禁区 / 加速选区），从进模式到命名全都共用
        // 这一套分支，只有 feature 名与提示文案不同 —— 规范 03 §4-8「面板别另写一套」。
        if(RegionClientState.isRegionFeature(packet.feature())) {
            boolean magnet=packet.feature().equals("demagnet");
            RegionClientState.setRegionFeature(packet.feature());
            // ★ **只有服务端真的报了选择态才动它**：这条链路里 toggle / rename / remove / speed /
            //   open / settings 这些动作的回包里都没有 "selecting" 字段，照着旧写法
            //   `selecting = data.getBoolean(...)` 会把 false 读进来 —— 于是
            //   **在选区模式里按中键开设置面板，回包一到就把模式给关了**。
            if(data.contains("selecting")) {
                selecting=data.getBoolean("selecting");
                firstCorner=selecting && data.contains("first")?net.minecraft.core.BlockPos.of(data.getLong("first")):null;
                // 选区模式中：预览框按来源上色（磁铁禁区粉红 / 加速选区浅绿），退出时还原
                if(magnet)RegionClientState.setDemagnetSelecting(selecting);
                else if(packet.feature().equals("mining_region"))RegionClientState.setMiningSelecting(selecting);
                else RegionClientState.setAccelSelecting(selecting);
                if(!selecting)RegionClientState.clearPending();
            }
            // ★ 中键那条必须在 `if(selecting)` **之前**：选区模式里 selecting 本来就是 true，
            //   而下面那一支会 mc.setScreen(null) 后直接 return —— 设置面板永远轮不到，
            //   要等到按 ESC 退出模式（selecting 变 false）之后的下一个回包才突然弹出来。
            // ★ 条件里**不能带 `!selecting`**：选区模式里 selecting 本来就是 true，带上它这一支永远不成立，

            //   正确的判据只有一条：我确实在等这个 feature 的设置回包。
            if(settingsSource>=0 && packet.feature().equals(settingsFeature)) {
                String feature=settingsFeature;int source=settingsSource;
                settingsFeature="";settingsSource=-1;
                RegionSounds.open();
                mc.setScreen(new RegionSettingsScreen(feature,source,data));
                return;
            }
            // ★ 设置面板**开着**时，它自己发出去的动作回包（toggle / speed）必须先回到面板里刷新 ——
            //   否则会落到下面 `if(selecting)` 那支去 `mc.setScreen(null)`，表现就是

            //   判据 = 面板自己的 feature，与"开门"那条一样只看"这是不是它那份数据的回包"。
            if(mc.screen instanceof RegionSettingsScreen settings
                    && settings.isFor(packet.feature())) {
                settings.receive(data);
                return;
            }
            if(selecting) {
                boolean created=data.contains("created");
                pending=packet.feature();

                //   面板就退一次）。动作回包上面已经交回面板了，这里再兜一层：面板的动作
                //   （toggle / speed / rename）本来就没有"框完一个"这回事，别被收屏动作顶掉。
                if(created || !(mc.screen instanceof RegionSettingsScreen)) mc.setScreen(null);

                // 成了 = 一声"建成"；这次申请被拒（够不着 / 超限）= 一声"没落上"。
                if(awaitingCreate) { awaitingCreate=false; if(!created) RegionSounds.refuse(); }
                if(created && mc.player!=null) {
                    // 刚框完一个：弹 AE 风格命名面板；**不退出选区模式**，关掉就能接着框下一个
                    RegionSounds.confirm();
                    mc.setScreen(new RegionRenameScreen(data.getInt("created"),
                            data.getString("created_name"), packet.feature()));
                } else if(mc.player!=null) {
                    // 提示走模组那条 AE 风格提示条（屏幕下方），不再走原版 action bar
                    RegionClientState.feedback(packet.feature().equals("mining_region") ? "挖掘选区：左键角一，右键角二，回车创建，ESC 退出" : Component.translatable(
                            magnet?"message.recursivecraft.demagnet_enter"
                                    :"message.recursivecraft.accel_region_enter").getString(),false);
                }
                return;
            }
        }
        if(mc.screen instanceof TerminalFeatureScreen screen && screen.feature.equals(packet.feature())) {
            screen.receive(data);return;
        }
        if(mc.screen instanceof RegionListScreen manager && RegionClientState.isRegionFeature(packet.feature())) {
            manager.receive(data);return;
        }
        if(mc.screen instanceof RegionSettingsScreen settings && RegionClientState.isRegionFeature(packet.feature())) {
            settings.receive(data);return;
        }
        if(!pending.equals(packet.feature()) || pendingScreen!=mc.screen)return;
        if(mc.screen instanceof NativeSmeltingTerminal && java.util.Set.of("growth","detector").contains(packet.feature())
                && !NetworkLinkerUpgradeClient.acceptFeature(mc.screen,packet.feature()))return;
        cancelPendingOpen();
        if(packet.feature().equals("growth") && mc.screen instanceof NativeSmeltingTerminal)
            CraftingCpuSidecar.attach(mc.screen, data);
        else if(packet.feature().equals("growth"))mc.setScreen(new TerminalGrowthScreen(data,mc.screen));
        else if(packet.feature().equals("detector")) {
            ItemStack stack=mc.level==null?ItemStack.EMPTY:ItemStack.parseOptional(mc.level.registryAccess(),data.getCompound("terminal"));
            if(!stack.isEmpty())DetectorUpgradePanel.attach(mc.screen,stack);
        } else if(RegionClientState.isRegionFeature(packet.feature())) {
            RegionSounds.open();
            mc.setScreen(new RegionListScreen(data,packet.feature()));
        }
        else mc.setScreen(new TerminalFeatureScreen(packet.feature(),data));
    }
    @SubscribeEvent public static void select(InputEvent.InteractionKeyMappingTriggered event) {
        if(!selecting || ProjectionClientState.selecting || event.isCanceled())return;
        var mc=Minecraft.getInstance();if(mc.player==null || mc.screen!=null)return;
        if ((RegionClientState.isDemagnetSelecting() || RegionClientState.isAccelSelecting() || RegionClientState.isMiningSelecting())
                && (event.isAttack() || event.isUseItem())) {
            event.setCanceled(true);event.setSwingHand(false);
            if(awaitingCreate || event.getHand()!=InteractionHand.MAIN_HAND)return;
            if(event.isAttack()) {
                var cursor=RegionClientState.cursorBlock();
                if(!RegionClientState.isMiningSelecting())RegionClientState.clearPending();
                RegionClientState.setCornerA(cursor);
            } else if(RegionClientState.isMiningSelecting())RegionClientState.setCornerB(RegionClientState.cursorBlock());
            else createFromPending();
            return;
        }
        // 口径照 zifeng 那套：**左键点方块 = 第一角，右键点方块 = 第二角（谁先选都行）**；
        // 右键**空气** = 确定创建；ESC = 弹二次确认框，确认了才退出选区模式。
        if(!(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=net.minecraft.world.phys.HitResult.Type.BLOCK) {
            if(event.isUseItem() && event.getHand()==InteractionHand.MAIN_HAND) {
                event.setCanceled(true);event.setSwingHand(false);
                createFromPending();
            }
            return;
        }
        event.setCanceled(true);event.setSwingHand(false);
        if(event.isAttack()) {
            RegionClientState.setCornerA(hit.getBlockPos());
            RegionClientState.feedback(Component.translatable(RegionClientState.hasPending()
                    ?"message.recursivecraft.demagnet_both"
                    :"message.recursivecraft.demagnet_first").getString(),false);
        } else if(event.isUseItem() && event.getHand()==InteractionHand.MAIN_HAND) {
            RegionClientState.setCornerB(hit.getBlockPos());
            RegionClientState.feedback(Component.translatable(RegionClientState.hasPending()
                    ?"message.recursivecraft.demagnet_both"
                    :"message.recursivecraft.demagnet_second").getString(),false);
        }
    }

    /**
     * 确定当前框选：把两个角发给服务端建区域；建好之后服务端回一帧
     * {@code created + created_name}，客户端据此弹 AE 风格命名面板。
     *
     * <p>**不退出选区模式**（服务端那边选择态保留）：关掉命名面板就能接着框下一个。
     */
    static void createFromPending() {
        if(awaitingCreate)return;
        if(RegionClientState.isDemagnetSelecting() || RegionClientState.isAccelSelecting()) {
            if(RegionClientState.pendingA()==null) {
                RegionClientState.feedback("请先左键选择起点",true);return;
            }
            var preview=RegionClientState.previewCorners();
            if(preview!=null && RegionClientState.pendingB()==null)RegionClientState.setCornerB(preview[1]);
        }
        if(!RegionClientState.hasPending()) {
            RegionClientState.feedback(Component.translatable(
                    "error.recursivecraft.demagnet_incomplete").getString(),true);
            return;
        }
        awaitingCreate=true;
        send(RegionClientState.regionFeature(),"create",
                RegionClientState.pendingA().asLong()+","+RegionClientState.pendingB().asLong(),0);
        RegionClientState.clearPending();
    }

    @SubscribeEvent public static void keys(InputEvent.Key event) {
        if(ProjectionClientState.selecting)return;
        // 「选区模式」（框选中）与「世界管理」（从列表点进来只看/只改）都吃这套退出键
        boolean managing=!RegionClientState.managingFeature().isEmpty();
        if(!selecting && !managing)return;
        if(event.getAction()!=org.lwjgl.glfw.GLFW.GLFW_PRESS)return;
        boolean enter=event.getKey()==org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER
                ||event.getKey()==org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER;
        if(!enter&&event.getKey()!=org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE)return;
        var mc=Minecraft.getInstance();
        if(mc.player==null || mc.screen!=null)return;
        if(enter) {
            // 世界管理不画新框：回车在那里没有含义
            if(selecting)createFromPending();
            return;
        }

        // 一下 ESC 就退出去太容易误触（框了半天全白框）。确认框里再按 ESC 才是退出。
        RegionSounds.open();
        mc.setScreen(new RegionExitScreen(selecting));
    }

    /**
     * 真的退出选区模式 / 世界管理：清本地状态、告诉服务端取消选择态、响一记收尾音。
     *
     * <p>由 {@link RegionExitScreen} 的「退出」按钮与它里面的 ESC 调用 —— 「ESC 退出」
     * 这条链路只有这一个出口，别再各写一份。
     */
    static void exitRegionMode() {
        // 世界管理只是本地状态，没有要发给服务端的取消
        boolean wasSelecting=selecting;
        selecting=false;firstCorner=null;pending="";
        // 两份列表的选择态一起清：这条 ESC 是它们的共用出口，分不清（也不必分）当前是哪一份
        RegionClientState.setDemagnetSelecting(false);
        RegionClientState.setAccelSelecting(false);RegionClientState.setMiningSelecting(false);
        RegionClientState.clearPending();
        RegionClientState.setManaging("");
        if(wasSelecting) {
            send(RegionClientState.regionFeature(),"cancel","",0);
            RegionSounds.close();
            RegionClientState.feedback(RegionClientState.regionFeature().equals("mining_region") ? "已退出挖掘选区" : Component.translatable(
                    RegionClientState.regionFeature().equals("demagnet")
                            ?"message.recursivecraft.demagnet_exit"
                            :"message.recursivecraft.accel_region_exit").getString(),false);
        } else {
            RegionSounds.close();
            RegionClientState.feedback(Component.translatable(
                    "message.recursivecraft.region_manage_exit").getString(),false);
        }
    }

    /** 选区进行中别让 ESC 顺手把暂停菜单也弹出来。 */
    @SubscribeEvent public static void opening(net.neoforged.neoforge.client.event.ScreenEvent.Opening event) {
        if((selecting || !RegionClientState.managingFeature().isEmpty())
                && event.getNewScreen() instanceof net.minecraft.client.gui.screens.PauseScreen) {
            event.setCanceled(true);
        }
    }
    @SubscribeEvent public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        if(Minecraft.getInstance().player==null) {selecting=false;pending="";firstCorner=null;WorldFeatureOverlay.clear();AccelerationUpgradeClient.clear();}
    }
}
