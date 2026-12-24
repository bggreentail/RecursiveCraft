package dev.recursivecraft.content;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;

/** Serialized piglin/wandering-trader item used by the ME trade station. */
public final class PortableMerchantItem extends Item {
    public enum Kind { PIGLIN, WANDERING_TRADER }
    private static final String ENTITY = "merchant_entity";
    private final Kind kind;

    public PortableMerchantItem(Kind kind, Properties properties) {
        super(properties.stacksTo(1));
        this.kind = kind;
    }

    public Kind kind() { return kind; }

    public static ItemStack capture(PortableMerchantItem item, Entity entity) {
        ItemStack stack = new ItemStack(item);
        CompoundTag entityTag = new CompoundTag();
        if (!entity.save(entityTag)) return ItemStack.EMPTY;
        entityTag.remove("Pos");
        entityTag.remove("Motion");
        entityTag.remove("Rotation");
        CompoundTag root = new CompoundTag();
        root.put(ENTITY, entityTag);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        if (entity.hasCustomName()) stack.set(DataComponents.CUSTOM_NAME, entity.getCustomName());
        return stack;
    }

    public static Entity createEntity(ItemStack stack, ServerLevel level) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        CompoundTag root = data.copyTag();
        if (!root.contains(ENTITY, Tag.TAG_COMPOUND)) return null;
        return EntityType.loadEntityRecursive(root.getCompound(ENTITY), level, value -> value);
    }

    public static void saveEntity(ItemStack stack, Entity entity) {
        CompoundTag entityTag = new CompoundTag();
        if (!entity.save(entityTag)) return;
        entityTag.remove("Pos");
        entityTag.remove("Motion");
        entityTag.remove("Rotation");
        CompoundTag root = new CompoundTag();
        root.put(ENTITY, entityTag);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
    }

    @Override public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        ItemStack stack = context.getItemInHand();
        Entity entity = createEntity(stack, level);
        if (entity == null) return InteractionResult.FAIL;
        var position = context.getClickedPos().relative(context.getClickedFace());
        entity.moveTo(position.getX() + 0.5, position.getY(), position.getZ() + 0.5,
                context.getRotation(), 0.0F);
        if (!level.noCollision(entity)) {
            entity.discard();
            return InteractionResult.FAIL;
        }
        level.addFreshEntityWithPassengers(entity);
        if (context.getPlayer() == null || !context.getPlayer().getAbilities().instabuild) {
            stack.shrink(1);
        }
        return InteractionResult.CONSUME;
    }

    @Override public void appendHoverText(
            ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.recursivecraft.portable_merchant")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("tooltip.recursivecraft.portable_merchant.me")
                .withStyle(ChatFormatting.GOLD));
    }
}
