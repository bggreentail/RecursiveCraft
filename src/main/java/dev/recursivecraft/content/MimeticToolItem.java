package dev.recursivecraft.content;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.ItemAbilities;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShearsItem;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class MimeticToolItem extends Item {
    public static final TagKey<Item> RIGHT_CLICK_TOOLS = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("recursivecraft", "mimetic_right_click_tools"));
    public MimeticToolItem(Properties properties) { super(properties.stacksTo(1)); }
    @Override public boolean isFoil(ItemStack stack) { return false; }
    @Override public boolean isNotReplaceableByPickAction(ItemStack stack, Player player, int inventorySlot) {
        return player.isShiftKeyDown();
    }
    @Override public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        // The fixed exterior does not change when its stored tools repair, wear or switch.
        return slotChanged || !sameHost(oldStack, newStack);
    }
    @Override public boolean shouldCauseBlockBreakReset(ItemStack oldStack, ItemStack newStack) {
        return !sameHost(oldStack, newStack);
    }
    /** Fixed exterior identity, shared with optional first-person animation adapters. */
    public boolean sameHost(ItemStack oldStack, ItemStack newStack) {
        if (!oldStack.is(this) || !newStack.is(this)) return false;
        if (oldStack == newStack) return true;
        var before = oldStack.getOrDefault(DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.EMPTY).copyTag().getCompound(MimeticToolData.ROOT);
        var after = newStack.getOrDefault(DataComponents.CUSTOM_DATA,
                net.minecraft.world.item.component.CustomData.EMPTY).copyTag().getCompound(MimeticToolData.ROOT);
        return before.hasUUID("id") && after.hasUUID("id") && before.getUUID("id").equals(after.getUUID("id"));
    }
    public static boolean accepts(ItemStack stack) {
        return !stack.isEmpty() && !stack.is(ModContent.MIMETIC_TOOL.get())
                && (stack.is(ItemTags.PICKAXES) || stack.is(ItemTags.AXES)
                || stack.is(ItemTags.SHOVELS) || stack.is(ItemTags.HOES)
                || stack.is(ItemTags.SWORDS) || stack.getItem() instanceof ShearsItem
                || rightClickKind(stack, 0) || rightClickKind(stack, 1)
                || rightClickKind(stack, 2) || rightClickKind(stack, 3)
                || rightClickKind(stack, 4));
    }
    public static boolean rightClickKind(ItemStack stack, int kind) {
        Item item = stack.getItem();
        return switch (kind) {
            case 0 -> stack.is(ItemTags.HOES) || item.canPerformAction(stack, ItemAbilities.HOE_TILL);
            case 1 -> stack.is(ItemTags.SHOVELS) || item.canPerformAction(stack, ItemAbilities.SHOVEL_FLATTEN)
                    || item.canPerformAction(stack, ItemAbilities.SHOVEL_DOUSE);
            case 2 -> stack.is(ItemTags.AXES) || item.canPerformAction(stack, ItemAbilities.AXE_STRIP)
                    || item.canPerformAction(stack, ItemAbilities.AXE_SCRAPE)
                    || item.canPerformAction(stack, ItemAbilities.AXE_WAX_OFF);
            case 3 -> item.canPerformAction(stack, ItemAbilities.FIRESTARTER_LIGHT)
                    || item instanceof net.minecraft.world.item.FlintAndSteelItem
                    || item instanceof net.minecraft.world.item.FireChargeItem;
            case 4 -> item instanceof ShearsItem || stack.is(RIGHT_CLICK_TOOLS)
                    || item.canPerformAction(stack, ItemAbilities.SHEARS_TRIM)
                    || item.canPerformAction(stack, ItemAbilities.SHEARS_CARVE);
            default -> false;
        };
    }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("Shift + 鼠标中键：配置内部工具"));
        if (dev.recursivecraft.runtime.MimeticTravel.installed(stack)) {
            tooltip.add(Component.translatable("tooltip.recursivecraft.travel.use"));
        }
    }
    @Override public void inventoryTick(ItemStack stack, Level level, net.minecraft.world.entity.Entity entity, int slot, boolean selected) {
        if (level.isClientSide) return;
        var root = stack.getOrDefault(DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.EMPTY).copyTag().getCompound(MimeticToolData.ROOT);
        int care = MimeticToolData.Upgrade.CARE.bit();
        if ((root.getInt("upgrades") & root.getInt("enabledUpgrades") & care) == 0) return;
        MimeticToolData data = MimeticToolData.load(stack, level.registryAccess());
        if (data.repairTick()) {
            data.saveContents(stack, level.registryAccess());
            // Native container synchronization handles the held item; configuration state is
            // only sent to its matching open menu, never to every idle player every second.
            if (entity instanceof net.minecraft.server.level.ServerPlayer player
                    && player.containerMenu instanceof MimeticToolMenu menu && menu.matches(data.id)
                    && level.getGameTime() % 20 == 0) menu.refreshFromHost();
        }
    }
    @Override public boolean canPerformAction(ItemStack host, net.neoforged.neoforge.common.ItemAbility ability) {
        ItemStack tool = selectedTool(host);
        return !tool.isEmpty() && tool.canPerformAction(ability);
    }
    @Override public boolean canDisableShield(ItemStack host, ItemStack shield, LivingEntity entity, LivingEntity attacker) {
        ItemStack tool = selectedTool(host);
        return !tool.isEmpty() && tool.canDisableShield(shield, entity, attacker);
    }
    private static ItemStack selectedTool(ItemStack host) {
        return MimeticToolData.selectedDelegate(host);
    }
    /** Loot must see the selected item's identity, using the snapshot taken before tool wear. */
    public static ItemStack harvestTool(ItemStack snapshot, net.minecraft.core.HolderLookup.Provider registries) {
        if (!snapshot.is(ModContent.MIMETIC_TOOL.get())) return snapshot;
        ItemStack selected = MimeticToolData.load(snapshot, registries).selected();
        return selected.isEmpty() ? snapshot : selected.copy();
    }
    @Override public float getAttackDamageBonus(net.minecraft.world.entity.Entity target, float damage,
                                                net.minecraft.world.damagesource.DamageSource source) {
        if (!(source.getEntity() instanceof Player player)) return 0;
        ItemStack host = player.getMainHandItem();
        if (!host.is(ModContent.MIMETIC_TOOL.get())) return 0;
        MimeticToolData data = MimeticToolData.load(host, player.registryAccess());
        if (!data.chainEnabled() || data.selected().isEmpty()) return 0;
        return invokeAdditional(player, host, data, data.selected,
                tool -> tool.getItem().getAttackDamageBonus(target, damage, source));
    }
    @Override public boolean mineBlock(ItemStack host, Level level, BlockState state, BlockPos pos, LivingEntity miner) {
        if (!(miner instanceof Player player) || level.isClientSide) return true;
        MimeticToolData data = MimeticToolData.load(host, level.registryAccess());
        if (data.selected().isEmpty()) return false;
        if (!dev.recursivecraft.runtime.MimeticToolSafety.safe(data,data.selected(),
                dev.recursivecraft.runtime.MimeticToolSafety.miningCost(data.selected()))) return false;
        int index = data.selected;
        invoke(player, host, data, index, InteractionHand.MAIN_HAND, tool -> {
            tool.mineBlock(level, state, pos, player); return true;
        });
        showUsed(player, data.tools.get(index));
        return true;
    }
    @Override public boolean hurtEnemy(ItemStack host, LivingEntity target, LivingEntity attacker) {
        if (attacker.level().isClientSide) return true;
        if (!(attacker instanceof Player player)) return false;
        MimeticToolData data = MimeticToolData.load(host, attacker.registryAccess());
        if (data.selected().isEmpty()) return false;
        return invoke(player, host, data, data.selected, InteractionHand.MAIN_HAND,
                tool -> tool.hurtEnemy(target, player));
    }
    @Override public void postHurtEnemy(ItemStack host, LivingEntity target, LivingEntity attacker) {
        if (attacker.level().isClientSide || !(attacker instanceof Player player)) return;
        MimeticToolData data = MimeticToolData.load(host, attacker.registryAccess());
        if (data.selected().isEmpty()) return;
        int index = data.selected;
        invoke(player, host, data, index, InteractionHand.MAIN_HAND, tool -> {
            tool.postHurtEnemy(target, player); return true;
        });
        showUsed(player, data.tools.get(index));
    }
    private static <T> T invoke(Player player, ItemStack host, MimeticToolData data, int index,
            InteractionHand hand, java.util.function.Function<ItemStack, T> action) {
        ItemStack active = data.tools.get(index);
        ItemStack used = active;
        T result;
        player.setItemInHand(hand, active);
        try (var protection = dev.recursivecraft.runtime.MimeticToolSafety.protect(data, active)) {
            result = action.apply(active);
            used = player.getItemInHand(hand);
            protection.finish(used);
        } finally {
            player.setItemInHand(hand, host);
        }
        if (used.isEmpty()) data.removeTool(index);
        else { data.tools.set(index, used); data.selected = index; }
        dev.recursivecraft.runtime.MimeticToolRuntime.saveAndRefresh(player, host, data);
        return result;
    }
    /** A delayed hit uses its original tool without changing the current automatic selection. */
    public static <T> T invokeAdditional(Player player, ItemStack host, MimeticToolData data, int index,
                                        java.util.function.Function<ItemStack,T> action) {
        int selected = data.selected;
        try { return invoke(player, host, data, index, InteractionHand.MAIN_HAND, action); }
        finally {
            data.selected = selected >= 0 && selected < data.tools.size() && !data.tools.get(selected).isEmpty() ? selected : -1;
            dev.recursivecraft.runtime.MimeticToolRuntime.saveAndRefresh(player, host, data);
        }
    }
    @Override public net.minecraft.world.InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack host=player.getItemInHand(hand);
        return new net.minecraft.world.InteractionResultHolder<>(dev.recursivecraft.runtime.MimeticTravel.use(host,level,player),host);
    }
    @Override public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        ItemStack host = context.getItemInHand();
        InteractionResult travel=dev.recursivecraft.runtime.MimeticTravel.use(host,context.getLevel(),player);
        if (travel!=InteractionResult.PASS) return travel;
        MimeticToolData data = MimeticToolData.load(host, context.getLevel().registryAccess());
        BlockHitResult hit = new BlockHitResult(context.getClickLocation(), context.getClickedFace(),
                context.getClickedPos(), context.isInside());
        for (int kind : data.useOrder) for (int i = 0; i < data.capacity(); i++) {
            ItemStack active = data.tools.get(i);
            if (active.isEmpty() || !rightClickKind(active, kind)
                    || !dev.recursivecraft.runtime.MimeticToolSafety.safe(data, active, 1)) continue;
            InteractionResult result = invoke(player, host, data, i, context.getHand(),
                    tool -> tool.useOn(new UseOnContext(player, context.getHand(), hit)));
            if (result.consumesAction()) {
                if (!context.getLevel().isClientSide) showUsed(player, data.tools.get(i));
                return result;
            }
        }
        return InteractionResult.PASS;
    }
    @Override public InteractionResult interactLivingEntity(ItemStack host, Player player, LivingEntity entity, InteractionHand hand) {
        if (player.isShiftKeyDown()) {
            InteractionResult travel=dev.recursivecraft.runtime.MimeticTravel.use(host,player.level(),player);
            if (travel!=InteractionResult.PASS) return travel;
        }
        if (!(entity instanceof net.neoforged.neoforge.common.IShearable shearable)) return InteractionResult.PASS;
        MimeticToolData data = MimeticToolData.load(host, player.registryAccess());
        for (int i = 0; i < data.capacity(); i++) {
            ItemStack active = data.tools.get(i);
            if (active.isEmpty() || !(active.getItem() instanceof ShearsItem)
                    && !active.canPerformAction(ItemAbilities.SHEARS_TRIM)) continue;
            if (!dev.recursivecraft.runtime.MimeticToolSafety.safe(data, active, 1)
                    || !shearable.isShearable(player, active, entity.level(), entity.blockPosition())) continue;
            InteractionResult result = invoke(player, host, data, i, hand,
                    tool -> tool.interactLivingEntity(player, entity, hand));
            if (result.consumesAction()) {
                if (!entity.level().isClientSide) showUsed(player, data.tools.get(i));
                return result;
            }
        }
        return InteractionResult.PASS;
    }
    private static void showUsed(Player player, ItemStack tool) {
        if (player instanceof net.minecraft.server.level.ServerPlayer server && !tool.isEmpty()) {
            ItemStack display = new ItemStack(tool.getItem());
            for (var type : java.util.List.of(DataComponents.CUSTOM_NAME, DataComponents.DAMAGE, DataComponents.MAX_DAMAGE))
                copyDisplayComponent(display, tool, type);
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(server,
                    new dev.recursivecraft.network.MimeticToolPayloads.Used(display));
        }
    }
    private static <T> void copyDisplayComponent(ItemStack display, ItemStack source, net.minecraft.core.component.DataComponentType<T> type) {
        T value = source.get(type); if (value != null) display.set(type, value);
    }
}
