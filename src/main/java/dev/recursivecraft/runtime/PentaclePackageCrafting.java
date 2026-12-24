package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.content.PentaclePackageRecipe;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.*;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.crafting.Ingredient;

final class PentaclePackageCrafting {
    static String craft(ServerPlayer player, IGrid grid, GlobalPos anchor, PentaclePackageRecipe recipe,
            List<CraftResource> preferred) {
        var blueprint = PentacleBlueprint.get(recipe);
        var consumed = new LinkedHashMap<AEItemKey, Long>();
        var choices = new ListTag();
        var contents = new ArrayList<ItemStack>();
        for (int i=0; i<blueprint.groups().size(); i++) {
            var group = blueprint.groups().get(i);
            var wanted = i < preferred.size() ? preferred.get(i) : null;
            var ingredient = Ingredient.of(group.choices().stream().map(c -> c.item().getDefaultInstance()));
            var candidates = AeStorageAccess.matching(grid, ingredient);
            AEItemKey key = candidates.stream().filter(c -> (wanted == null || wanted.equals(CraftResource.item(c.key().getReadOnlyStack())))
                    && c.amount() - consumed.getOrDefault(c.key(),0L) >= group.count()
                    && (group.chalk() || ItemStack.isSameItemSameComponents(c.key().getReadOnlyStack(), c.key().getItem().getDefaultInstance())))
                    .map(AeStorageAccess.AvailableItem::key).findFirst().orElse(null);
            ItemStack chosen = key == null ? ItemStack.EMPTY : key.toStack();
            if (chosen.isEmpty() && group.chalk()) {
                for (int slot=0; slot<player.getInventory().getContainerSize(); slot++) {
                    var stack = player.getInventory().getItem(slot);
                    if (ingredient.test(stack) && (wanted == null || wanted.equals(CraftResource.item(stack)))) { chosen = stack; break; }
                }
            }
            if (chosen.isEmpty()) return "order.recursivecraft.waiting_inputs";
            choices.add(StringTag.valueOf(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(chosen.getItem()).toString()));
            if (!group.chalk()) {
                consumed.merge(key, (long)group.count(), Long::sum);
                int left = group.count();
                while (left > 0) { int count=Math.min(left,chosen.getMaxStackSize()); contents.add(chosen.copyWithCount(count)); left-=count; }
            }
        }
        ItemStack output = recipe.getResultItem(player.registryAccess());
        var tag = new CompoundTag(); tag.put("choices", choices); tag.putString("pentacle",recipe.pentacle().toString());
        tag.putInt("bowls",recipe.bowls());
        output.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        output.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(contents));
        if (AeStorageAccess.insert(grid, output, 1, true, player) != 1) return "order.recursivecraft.network_full";
        var extracted = new LinkedHashMap<AEItemKey,Long>();
        for (var entry : consumed.entrySet()) {
            long amount=AeStorageAccess.extract(grid,entry.getKey(),entry.getValue(),false,player);
            if (amount > 0) extracted.put(entry.getKey(),amount);
            if (amount != entry.getValue()) {
                extracted.forEach((item,count)->MachineRefunds.giveBack(player,grid,anchor,item,count));
                return "order.recursivecraft.inputs_changed";
            }
        }
        if (AeStorageAccess.insert(grid,output,1,false,player)!=1) {
            extracted.forEach((item,count)->MachineRefunds.giveBack(player,grid,anchor,item,count));
            return "order.recursivecraft.network_full";
        }
        return "";
    }
}
