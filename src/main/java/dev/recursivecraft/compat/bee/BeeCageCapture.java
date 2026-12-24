package dev.recursivecraft.compat.bee;

import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import cy.jdkdigital.productivebees.common.item.BeeCage;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.integration.ae2.AeNetworkLink;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.runtime.NetworkLinkerAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.Bee;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

public final class BeeCageCapture {
    /** 空笼子的查找顺序：普通在前、坚固在后 —— 「对应」就是"AE 里有哪档就用哪档"。 */
    private static final ResourceLocation[] CAGE_IDS = {
            ResourceLocation.fromNamespaceAndPath("productivebees", "bee_cage"),
            ResourceLocation.fromNamespaceAndPath("productivebees", "sturdy_bee_cage"),
    };

    private BeeCageCapture() {
    }

    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!capture(event, event.getTarget())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /**
     * ★ **这条才是常态命中的那条**：客户端右键实体时先走 {@code gameMode.interactAt}（带命中点），
     * 服务端那一路落到 {@code entity.interactAt(...)} → 只发
     * {@link PlayerInteractEvent.EntityInteractSpecific}，**不发** {@code EntityInteract}。
     * 只挂后者的话表现就是「Shift 右键蜜蜂什么都不会发生」。
     */
    public static void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (!capture(event, event.getTarget())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
    }

    /** @return true = 已经装好笼子，调用方负责取消这次交互。 */
    private static boolean capture(PlayerInteractEvent event, net.minecraft.world.entity.Entity target) {
        if (!(event.getLevel() instanceof ServerLevel level)) return false;
        if (!(event.getEntity() instanceof ServerPlayer player)) return false;
        if (!(target instanceof Bee bee) || !bee.isAlive()) return false;
        if (!level.mayInteract(player, bee.blockPosition())) return false;

        //   空手也正好让「装好的笼子落到手上」成立 —— 就是那只手。
        net.minecraft.world.InteractionHand hand = event.getHand();
        if (!player.getItemInHand(hand).isEmpty()) return false;
        // AE 那头仍然要有一只链接器（拿在另一只手 / 背包 / 工具袋里都行），它才是网络入口
        NetworkLinkerAccess.Handle handle = NetworkLinkerAccess.first(player);
        if (!player.isShiftKeyDown()) {
            // 没潜行、空手、身上又有链接器：只在这只蜜蜂**真的能装**（AE 里有空笼子）时提示一次手势，
            // 免得「Shift 右键」这个前提没人知道；不该装的时候一句话都不说，不打扰日常右键。
            if (handle != null && hasEmptyCage(player, level, handle)) {
                player.displayClientMessage(
                        Component.translatable("message.recursivecraft.bee_cage_need_shift"), true);
            }
            return false;
        }
        // AE 的入口是链接器 —— 但**不挑手**：拿在哪只手 / 工具袋里都算（原来只认「这次交互那只手的物品」，
        // 主手拿着别的东西、链接器在副手时就会静默什么都不做）。
        if (handle == null) {
            player.displayClientMessage(
                    Component.translatable("message.recursivecraft.bee_cage_no_linker"), true);
            return false;
        }
        AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(player.server, handle.stack())
                .filter(candidate -> AeNetworkLink.canAccess(player, candidate.grid()))
                .orElse(null);
        if (network == null) {
            player.displayClientMessage(
                    Component.translatable("message.recursivecraft.bee_cage_no_network"), true);
            return false;
        }

        IActionSource source = IActionSource.ofPlayer(player);
        // 「加速判定」：一次快照问完两种笼子有没有，而不是**每种各来一轮** simulate 查询
        // （老写法是每档一次 extractUnpowered(simulate) → 最多两轮网络查询），命中之后才真扣。
        var stocked = AeStorageAccess.snapshotItemKeys(network.grid());
        AEItemKey cageKey = null;
        for (ResourceLocation id : CAGE_IDS) {
            Item item = BuiltInRegistries.ITEM.get(id);
            if (item == Items.AIR) continue;
            ItemStack empty = item.getDefaultInstance();
            if (BeeCage.isFilled(empty)) continue;
            AEItemKey candidate = AEItemKey.of(empty);
            if (candidate == null) continue;
            if (stocked.getOrDefault(candidate, 0L) < 1) continue;
            cageKey = candidate;
            break;
        }
        if (cageKey == null) {
            // 手上有链接器、但 AE 里一只空笼子都没有：给个明确的说法，别静默什么都不发生
            player.displayClientMessage(
                    Component.translatable("message.recursivecraft.bee_cage_missing"), true);
            return false;
        }

        // 真扣一只空笼子 → 装蜜蜂 → 把满笼子塞回 AE
        AeStorageAccess.extractUnpowered(network.grid(), cageKey, 1, false, source);
        if (bee.isLeashed()) bee.dropLeash(true, true);
        ItemStack filled = cageKey.getReadOnlyStack().copyWithCount(1);
        BeeCage.captureEntity(bee, filled);
        bee.discard();

        //   触发条件本来就是空手，所以正常就是落回手上；手被占了才退到背包，**玩家都收不下才塞回 AE**。
        if (!giveToPlayer(player, hand, filled)) {
            AEItemKey filledKey = AEItemKey.of(filled);
            long inserted = filledKey == null ? 0
                    : AeStorageAccess.insertUnpowered(network.grid(), filledKey, 1, false, source);
            if (inserted < 1) player.drop(filled, false);
        }
        player.displayClientMessage(Component.translatable("message.recursivecraft.bee_caged",
                filled.getHoverName()), true);
        player.swing(event.getHand(), true);
        return true;
    }

    /**
     * 把装好的笼子交给玩家：**主手为空就放主手** → 主手已有同种笼子且没满就并进去 →
     * 否则进背包。三条都不成立（背包也满）返回 {@code false}，由调用方转投 AE。
     */
    private static boolean giveToPlayer(ServerPlayer player, InteractionHand hand, ItemStack caged) {
        // ① 这次用的那只手（触发时空手，正常都走这条）
        if (player.getItemInHand(hand).isEmpty()) {
            player.setItemInHand(hand, caged);
            return true;
        }
        // ② 主手（若用的是副手）
        ItemStack main = player.getMainHandItem();
        if (main.isEmpty()) {
            player.setItemInHand(InteractionHand.MAIN_HAND, caged);
            return true;
        }
        if (ItemStack.isSameItemSameComponents(main, caged) && main.getCount() < main.getMaxStackSize()) {
            main.grow(1);
            return true;
        }
        return player.getInventory().add(caged);
    }

    /** AE 里有没有**空**笼子（普通或坚固）—— 只用于「你没潜行、但本来能装」那句手势提示。 */
    private static boolean hasEmptyCage(ServerPlayer player, ServerLevel level,
                                        NetworkLinkerAccess.Handle handle) {
        AeNetworkLink.ResolvedNetwork network = AeNetworkLink.resolve(player.server, handle.stack())
                .filter(candidate -> AeNetworkLink.canAccess(player, candidate.grid()))
                .orElse(null);
        if (network == null) return false;
        var stocked = AeStorageAccess.snapshotItemKeys(network.grid());
        for (ResourceLocation id : CAGE_IDS) {
            Item item = BuiltInRegistries.ITEM.get(id);
            if (item == Items.AIR) continue;
            ItemStack empty = item.getDefaultInstance();
            if (BeeCage.isFilled(empty)) continue;
            AEItemKey candidate = AEItemKey.of(empty);
            if (candidate != null && stocked.getOrDefault(candidate, 0L) > 0) return true;
        }
        return false;
    }
}
