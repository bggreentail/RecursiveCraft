package dev.recursivecraft.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.recursivecraft.RecursiveCraftMod;
import dev.recursivecraft.network.RegionPayloads;
import dev.recursivecraft.runtime.RegionService;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 选区系统的输入（V1 全部临时绑在**木棍**上）。
 *
 * <p>键位按设计稿：
 * <ul>
 *   <li><b>左键点方块</b>：第一下记角一、第二下记角二（第三下重新开框），客户端本地预览；</li>
 *   <li><b>右键空气</b>：确定 —— 把两个角 + 当前类型发给服务端落盘；
 *       <b>潜行 + 右键空气</b>换类型（三色循环）；</li>
 *   <li><b>回车</b>：确定（和右键空气同一条路径；磁铁禁区那条链路用回车，见
 *       {@code TerminalFeaturesClient}）；</li>
 *   <li><b>Delete</b>：准星对准某个选区时弹二次确认面板。</li>
 * </ul>
 *
 * <p>右键空气对原版物品**不会发包**，所以确认这一步只能由客户端自己检测、自己建 payload。
 * 服务端仍然全量复核（同维度、够得着、边长 ≤128、总数 ≤64），客户端说不上算。
 */
@EventBusSubscriber(modid = RecursiveCraftMod.MOD_ID, value = Dist.CLIENT)
public final class RegionInput {
    private RegionInput() {
    }

    /** Capture the selection key before vanilla requires a collidable block. */
    @SubscribeEvent(priority=net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void selectCorner(InputEvent.InteractionKeyMappingTriggered event) {
        if(MossBusLinkClient.capturing()||event.isUseItem()&&MossBusLinkClient.claimsUse())return;
        Minecraft mc=Minecraft.getInstance();
        if(event.isCanceled() || ProjectionClientState.selecting || TerminalFeaturesClient.selectingRegion()
                || mc.player==null || mc.screen!=null || !RegionClientState.holdingTrigger()
                || !(event.isAttack() || event.isUseItem()))return;
        event.setCanceled(true);event.setSwingHand(false);
        if(event.getHand()!=net.minecraft.world.InteractionHand.MAIN_HAND)return;
        if(event.isAttack())RegionClientState.setCornerA(RegionClientState.cursorBlock());
        else if(mc.player.isShiftKeyDown())RegionClientState.cycleType();
        else if(mc.hitResult==null || mc.hitResult.getType()!=net.minecraft.world.phys.HitResult.Type.BLOCK) {
            if(RegionClientState.hasPending())confirm();
            else RegionClientState.setCornerB(RegionClientState.cursorBlock());
        } else RegionClientState.setCornerB(RegionClientState.cursorBlock());
    }

    /**
     * **左键点方块 = 第一角**。手持木棍时顺手取消事件，免得创造模式把它敲掉。
     *
     * <p>两个角是两个独立槽位：右键点方块记第二角，谁先选都行（可调换顺序）；
     * 右键**空气** = 确定创建。
     */
    @SubscribeEvent
    public static void leftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        if (!event.getLevel().isClientSide()) return;
        if(ProjectionClientState.selecting)return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        if (!RegionClientState.isTrigger(mc.player.getMainHandItem())) return;
        RegionClientState.setCornerA(event.getPos());
        event.setCanceled(true);
    }

    /** **右键点方块 = 第二角**（先右键后左键也一样成立）。 */
    @SubscribeEvent
    public static void rightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().isClientSide()) return;
        if(ProjectionClientState.selecting)return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        if (!RegionClientState.isTrigger(mc.player.getMainHandItem())) return;
        RegionClientState.setCornerB(event.getPos());
        event.setCanceled(true);
    }

    /** 右键空气：潜行 = 换类型，否则 = 确定当前框选。 */
    @SubscribeEvent
    public static void rightClickEmpty(PlayerInteractEvent.RightClickEmpty event) {
        if(ProjectionClientState.selecting)return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        if (!RegionClientState.isTrigger(mc.player.getMainHandItem())) return;
        if (mc.player.isShiftKeyDown()) {
            RegionClientState.cycleType();
            return;
        }
        confirm();
    }

    static void confirm() {
        if (!RegionClientState.hasPending()) {
            RegionClientState.feedback(net.minecraft.network.chat.Component.translatable(
                    "error.recursivecraft.region_incomplete").getString(), true);
            return;
        }
        // ★ 成功音不在这里响：包发出去只是"申请"，建没建成由服务端说了算
        //   （`RegionClientState` 收到全量 → confirm 音；收到失败 → refuse 音）。
        RegionClientState.markAwaitingCreate();
        PacketDistributor.sendToServer(new RegionPayloads.Confirm(
                RegionClientState.type().ordinal(),
                RegionClientState.pendingA(), RegionClientState.pendingB()));
        // 预览框立刻收起来（框完就是框完了）；音效等结果，见上面那条注释
        RegionClientState.clearPending();
    }

    /**
     * 键盘：<b>回车 = 确定</b>、<b>Delete = 删除瞄准中的选区</b>。
     *
     * <p>回车只在手持触发物（木棍）时吃 —— 世界里单独按回车没有任何原版含义，不吃白不吃；
     * 界面开着时不拦截（那时回车属于界面，比如命名框的「确定」）。
     */
    @SubscribeEvent
    public static void key(InputEvent.Key event) {
        if(MossBusLinkClient.blocksOtherInput())return;
        if (event.getAction() != GLFW.GLFW_PRESS) return;
        int key = event.getKey();
        boolean enter = key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER;
        if (!enter && key != GLFW.GLFW_KEY_DELETE) return;
        if(ProjectionClientState.selecting)return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        if (enter) {
            if (RegionClientState.isTrigger(mc.player.getMainHandItem())
                    || RegionClientState.isTrigger(mc.player.getOffhandItem())) {
                confirm();
            }
            return;
        }
        // 先看磁铁禁区：它在世界里是另一份数据（网络链接器升级的设置），删法也不同
        RegionClientState.Zone zone = RegionClientState.magnetAimed();
        if (zone != null) {
            RegionSounds.open();
            mc.setScreen(new RegionDeleteScreen(zone.source(), zone.region(), "demagnet"));
            return;
        }
        // 加速选区同理：同一块二次确认面板，只是 feature 换成 accel_region
        RegionClientState.Zone accel = RegionClientState.accelAimed();
        if (accel != null) {
            RegionSounds.open();
            mc.setScreen(new RegionDeleteScreen(accel.source(), accel.region(), "accel_region"));
            return;
        }
        RegionClientState.Zone mining = RegionClientState.miningAimed();
        if (mining != null) {
            RegionSounds.open();
            mc.setScreen(new RegionDeleteScreen(mining.source(), mining.region(), "mining_region"));
            return;
        }
        RegionService.Region aimed = RegionClientState.aimed();
        if (aimed == null) return;
        RegionSounds.open();
        mc.setScreen(new RegionDeleteScreen(RegionClientState.aimIndex(), aimed, null));
    }

    /**
     * **中键 = 打开瞄准那条选区的设置面板**（磁性禁区 / 加速选区两份列表都认）。
     *
     * <p>只在这两份列表的**选区模式**里生效：{@code magnetAimed()} / {@code accelAimed()}
     * 本身就只在对应模式里才会命中（{@code RegionClientState.updateAim} 只在那时才把这两份
     * 纳入瞄准），所以不用再单独判模式。
     *
     * <p>顺手取消事件：中键在世界上原本是「选取方块」，不取消就会同时把方块picker 打开。
     */
    @SubscribeEvent
    public static void middleClick(InputEvent.MouseButton.Pre event) {
        if(MossBusLinkClient.blocksOtherInput())return;
        if (event.getAction() != GLFW.GLFW_PRESS
                || event.getButton() != GLFW.GLFW_MOUSE_BUTTON_MIDDLE || event.isCanceled()) return;
        if(ProjectionClientState.selecting)return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        if (mc.player.getMainHandItem().is(dev.recursivecraft.content.ModContent.MIMETIC_TOOL.get())) return;
        RegionClientState.Zone zone = RegionClientState.magnetAimed();
        String feature = "demagnet";
        if (zone == null) {
            zone = RegionClientState.accelAimed();
            feature = "accel_region";
        }
        if (zone == null) {zone=RegionClientState.miningAimed();feature="mining_region";}
        if (zone == null) return;
        event.setCanceled(true);
        TerminalFeaturesClient.requestRegionSettings(feature, zone.source());
    }

    @SubscribeEvent
    public static void scroll(InputEvent.MouseScrollingEvent event) {
        if(MossBusLinkClient.blocksOtherInput())return;
        if(BucketModeClient.active())return;
        if(ProjectionClientState.selecting)return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) return;
        if (!mc.player.isShiftKeyDown() && !net.minecraft.client.gui.screens.Screen.hasAltDown()) return;
        double delta = event.getScrollDeltaY();
        if (delta == 0) return;
        // 站在任何一条**可见**的选区里（含"创建中"那个框）：Shift + 滚轮 只用来改形状，不切物品。

        if (!RegionClientState.insideAnyRegion()) return;
        event.setCanceled(true);
        net.minecraft.core.Direction face = RegionClientState.facedFace(mc.player);
        int step = (delta > 0 ? 1 : -1) * (net.minecraft.client.gui.screens.Screen.hasAltDown() ? 16 : 1);
        // ① 创建中那个框：本地挪角，确定时随两个角一起落盘（两角没定全时往下走）
        if (RegionClientState.pendingBoxContains(mc.player.position())) {
            if (RegionClientState.resizePending(face, step)) {
                RegionSounds.step(step > 0);
            } else {
                RegionClientState.feedback(net.minecraft.network.chat.Component.translatable(
                        "error.recursivecraft.region_resize_rejected").getString(), true);
            }
            return;
        }
        // ② 已创建的那条：按「准星对着的 → 体积最小」挑，服务端复核后重推全量
        RegionClientState.ResizeTarget target = RegionClientState.resizeTarget();
        if (target == null) return;
        // 客户端只做「这一面还能不能动」的粗筛，避免连滚时白响一片；真正说算的是服务端。
        if (RegionService.resized(target.region().a(), target.region().b(), face, step, target.region().type()==RegionService.RegionType.MINING_UPGRADE?Integer.MAX_VALUE:RegionService.MAX_EDGE) == null) {
            RegionClientState.feedback(net.minecraft.network.chat.Component.translatable(
                    "error.recursivecraft.region_resize_rejected").getString(), true);
            return;
        }
        RegionSounds.step(step > 0);
        if (target.feature().isEmpty()) {
            // 玩家级选区（木棍那三类）：走自己的包
            PacketDistributor.sendToServer(
                    new RegionPayloads.Resize(target.source(), face.ordinal(), step));
        } else {
            // 磁铁禁区 / 加速选区：走终端那份动作通道（value = 面，number = 源下标）
            TerminalFeaturesClient.send(target.feature(), (step > 0 ? "extend" : "shrink") + (Math.abs(step)==16 ? "16" : ""),
                    face.getName(), target.source());
        }
    }

    /** 退出世界清缓存，免得下次进服还画着上一个存档的选区。 */
    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        RegionClientState.clear();
    }

    /** 键盘常量备查（面板里也用 GLFW，这里只是把依赖集中一下）。 */
    static InputConstants.Key deleteKey() {
        return InputConstants.Type.KEYSYM.getOrCreate(GLFW.GLFW_KEY_DELETE);
    }
}
