package dev.recursivecraft.content;

import appeng.api.crafting.PatternDetailsHelper;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.core.definitions.AEItems;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import dev.recursivecraft.runtime.ExternalRecipeSnapshot;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;

/** Uses AE's processing editor and data format, but deliberately registers no AE pattern decoder. */
public final class ManualPatternItem extends Item {
    public static final String PREFIX = "recursivecraft:manual/";
    public ManualPatternItem(Properties properties) { super(properties); }
    public static ItemStack convert(ItemStack stack, Item item) {
        var result = new ItemStack(item, 1);
        result.applyComponents(stack.getComponentsPatch());
        return result;
    }
    public static AEProcessingPattern decode(ItemStack stack, Level level) {
        if (stack.isEmpty() || !(stack.is(ModContent.MANUAL_PATTERN.get()) || stack.is(AEItems.PROCESSING_PATTERN.asItem()))) return null;
        try {
            return PatternDetailsHelper.decodePattern(convert(stack, AEItems.PROCESSING_PATTERN.asItem()), level)
                    instanceof AEProcessingPattern pattern ? pattern : null;
        } catch (RuntimeException invalid) { return null; }
    }
    public static ExternalRecipeSnapshot snapshot(ItemStack stack, Level level) {
        var pattern = decode(stack, level);
        if (pattern == null) return null;
        try {
            var inputs = pattern.getSparseInputs().stream().filter(Objects::nonNull).map(s ->
                    new ExternalRecipeSnapshot.Ingredient(substitutes(Objects.requireNonNull(AeStorageAccess.resource(s.what())), level), s.amount())).toList();
            var outputs = pattern.getSparseOutputs().stream().filter(Objects::nonNull).map(s ->
                    new ExternalRecipeSnapshot.Output(Objects.requireNonNull(AeStorageAccess.resource(s.what())), s.amount(), 1_000_000)).toList();
            if (inputs.isEmpty() || outputs.isEmpty()) return null;
            // Content identity freezes the exact recipe, independent of the slot or provider count.
            String canonical = inputs.toString() + "->" + outputs;
            var id = ResourceLocation.parse(PREFIX + UUID.nameUUIDFromBytes(canonical.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            var main = outputs.getFirst();
            return new ExternalRecipeSnapshot(id, id.toString(), main.resource(), main.amount(), inputs, outputs.subList(1, outputs.size()));
        } catch (RuntimeException invalid) { return null; }
    }
    /** Only explicitly named moss-provider groups can replace a processing-pattern input. */
    private static List<dev.recursivecraft.runtime.CraftResource> substitutes(dev.recursivecraft.runtime.CraftResource primary, Level level) {
        var result = new LinkedHashSet<dev.recursivecraft.runtime.CraftResource>();
        result.add(primary);
        if (primary.kind() != dev.recursivecraft.runtime.CraftResource.Kind.ITEM || !primary.variant().isEmpty()) return List.copyOf(result);
        var item = BuiltInRegistries.ITEM.get(primary.id());
        if (item == null) return List.copyOf(result);
        item.builtInRegistryHolder().tags()
                .filter(tag -> tag.location().getNamespace().equals("recursivecraft")
                        && tag.location().getPath().startsWith("manual_pattern_substitutes/"))
                .forEach(tag -> BuiltInRegistries.ITEM.getTagOrEmpty(tag).forEach(holder ->
                        result.add(dev.recursivecraft.runtime.CraftResource.item(holder.value()))));
        return List.copyOf(result);
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (!player.isShiftKeyDown()) return InteractionResultHolder.pass(stack);
        var restored = convert(stack, AEItems.PROCESSING_PATTERN.asItem());
        if (!level.isClientSide) player.setItemInHand(hand, restored);
        return InteractionResultHolder.sidedSuccess(restored, level.isClientSide);
    }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        lines.add(Component.literal("专用样板 · 本模组优先配方"));
        lines.add(Component.literal("AE 加工样板放入苔晶供应器后自动转换"));
        lines.add(Component.literal("放入专用供应器；Shift 右键还原为 AE 加工样板以编辑"));
        var pattern = decode(stack, context.level());
        if (pattern != null) {
            for (var s : pattern.getSparseInputs()) if (s != null) lines.add(Component.literal("输入 " + s.amount() + " × ").append(s.what().getDisplayName()));
            for (var s : pattern.getSparseOutputs()) if (s != null) lines.add(Component.literal("输出 " + s.amount() + " × ").append(s.what().getDisplayName()));
        }
    }
}
