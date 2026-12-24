package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmithingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;

/** Server-authoritative persistent real material slots used by inline anvil/smithing/stonecutting drawers. */
public final class PortableWorkstationSessionService {


    private PortableWorkstationSessionService() { }

    public static View view(ServerPlayer player, IGrid grid, String page) {
        Session session = session(player, page);
        return calculate(player, grid, page, session);
    }

    public static void toggle(ServerPlayer player,IGrid grid,String page,ItemStack offered) {
        Session session=session(player,page);
        int slot=targetSlot(player,page,session.inputs,offered);
        if(slot<0 || !session.inputs.get(slot).isEmpty())return;
        AEItemKey key=AEItemKey.of(offered);
        if(key==null)return;
        long extracted=AeStorageAccess.extractUnpowered(grid,key,1,false,IActionSource.ofPlayer(player));
        if(extracted==1) {session.inputs.set(slot,offered.copyWithCount(1));save(player,page,session);}
    }

    public static boolean clear(ServerPlayer player,String page,int slot) {return take(player,page,slot,false);}
    public static boolean take(ServerPlayer player,String page,int slot,boolean half) {
        Session session=session(player,page);
        if(slot<0 || slot>=session.inputs.size())return false;
        ItemStack input=session.inputs.get(slot),cursor=player.containerMenu.getCarried();
        if(input.isEmpty() || (!cursor.isEmpty() && !ItemStack.isSameItemSameComponents(input,cursor)))return false;
        int amount=Math.min(half?(input.getCount()+1)/2:input.getCount(),input.getMaxStackSize()-cursor.getCount());
        if(amount<=0)return false;
        player.containerMenu.setCarried(input.copyWithCount(cursor.getCount()+amount));
        input.shrink(amount); save(player,page,session); player.containerMenu.broadcastChanges(); return true;
    }

    public static boolean set(ServerPlayer player,String page,int slot,ItemStack offered,boolean single) {
        Session session=session(player,page);
        if(offered.isEmpty() || slot<0 || slot>=session.inputs.size() || !accepts(player,page,slot,offered))return false;
        ItemStack current=session.inputs.get(slot),cursor=player.containerMenu.getCarried();
        if(cursor.isEmpty() || !ItemStack.isSameItemSameComponents(cursor,offered))return false;
        if(!current.isEmpty() && !ItemStack.isSameItemSameComponents(current,cursor)) {
            session.inputs.set(slot,cursor.copy());player.containerMenu.setCarried(current);
        } else {
            int moved=Math.min(single?1:cursor.getCount(),cursor.getMaxStackSize()-current.getCount());
            if(moved<=0)return false;
            session.inputs.set(slot,cursor.copyWithCount(current.getCount()+moved));cursor.shrink(moved);
        }
        session.expected=ItemStack.EMPTY;
        save(player,page,session);player.containerMenu.broadcastChanges();return true;
    }

    public static void replaceFromJei(ServerPlayer player,IGrid grid,String page,List<ItemStack> offered,ItemStack expected) {
        Session session=session(player,page);
        List<ItemStack> wanted=new ArrayList<>(java.util.Collections.nCopies(session.inputs.size(),ItemStack.EMPTY));
        for(ItemStack stack:offered) {
            int slot=targetSlot(player,page,wanted,stack);
            if(slot<0 || !accepts(player,page,slot,stack))return;
            wanted.set(slot,stack.copyWithCount(1));
        }
        if(wanted.stream().anyMatch(ItemStack::isEmpty))return;
        IActionSource source=IActionSource.ofPlayer(player);
        // Return old real inputs first; retain any remainder instead of dropping it.
        for(int i=0;i<session.inputs.size();i++) {
            ItemStack old=session.inputs.get(i);
            if(old.isEmpty())continue;
            long stored=AeStorageAccess.insertUnpowered(grid,AEItemKey.of(old),old.getCount(),false,source);
            old.shrink((int)stored);save(player,page,session);
            if(!old.isEmpty())return;
        }
        for(int i=0;i<wanted.size();i++) {
            ItemStack target=wanted.get(i); AEItemKey key=AEItemKey.of(target);
            long extracted=AeStorageAccess.extractUnpowered(grid,key,1,false,source);
            if(extracted==0) {
                for(int j=0;j<player.getInventory().items.size();j++) {
                    ItemStack inv=player.getInventory().items.get(j);
                    if(!inv.isEmpty() && ItemStack.isSameItemSameComponents(inv,target)) {inv.shrink(1);extracted=1;break;}
                }
            }
            if(extracted>0) session.inputs.set(i,target.copyWithCount(1));
            save(player,page,session);
        }
        session.expected=expected.copy();save(player,page,session);
        player.containerMenu.broadcastChanges();
    }

    public static boolean apply(ServerPlayer player,IGrid grid,String page,int outputIndex) {
        Session session=session(player,page);
        View view=calculate(player,grid,page,session);
        if(outputIndex<0 || outputIndex>=view.outputs.size())return false;
        ItemStack output=view.outputs.get(outputIndex).copy(),cursor=player.containerMenu.getCarried();
        if(output.isEmpty() || (!cursor.isEmpty() && !ItemStack.isSameItemSameComponents(output,cursor))
                || cursor.getCount()+output.getCount()>output.getMaxStackSize())return false;
        int[] costs=costs(player,page,session.inputs,outputIndex);
        if(costs==null)return false;
        for(int i=0;i<costs.length;i++)if(session.inputs.get(i).getCount()<costs[i])return false;
        for(int i=0;i<costs.length;i++)session.inputs.get(i).shrink(costs[i]);
        player.containerMenu.setCarried(output.copyWithCount(output.getCount()+cursor.getCount()));
        save(player,page,session);player.containerMenu.broadcastChanges();return true;
    }

    private static View calculate(ServerPlayer player, IGrid grid, String page, Session session) {
        List<ItemStack> outputs = new ArrayList<>();
        int cost = 0;
        if (page.equals("stonecutting") && !session.inputs.get(0).isEmpty()) {
            SingleRecipeInput input = new SingleRecipeInput(session.inputs.get(0));
            for (var recipe : player.serverLevel().getRecipeManager().getRecipesFor(
                    RecipeType.STONECUTTING, input, player.serverLevel())) {
                ItemStack result = recipe.value().assemble(input, player.registryAccess());
                if (!result.isEmpty()) outputs.add(result);
            }
        } else if (page.equals("smithing") && session.inputs.stream().noneMatch(ItemStack::isEmpty)) {
            SmithingRecipeInput input = new SmithingRecipeInput(
                    session.inputs.get(0), session.inputs.get(1), session.inputs.get(2));
            var recipe = player.serverLevel().getRecipeManager().getRecipeFor(
                    RecipeType.SMITHING, input, player.serverLevel()).orElse(null);
            if (recipe != null) {
                ItemStack result = recipe.value().assemble(input, player.registryAccess());
                if (!result.isEmpty()) outputs.add(result);
            }
        } else if (page.equals("anvil") && session.inputs.stream().noneMatch(ItemStack::isEmpty)) {
            AnvilResult result = anvil(player, session.inputs);
            if (!result.output.isEmpty()) outputs.add(result.output);
            cost = result.cost;
        }
        if(!session.expected.isEmpty())outputs.sort(java.util.Comparator.comparingInt(
                item->ItemStack.isSameItemSameComponents(item,session.expected)?0:1));
        return new View(copy(session.inputs), copy(outputs.stream().limit(128).toList()), cost);
    }

    private static int[] costs(ServerPlayer player, String page, List<ItemStack> inputs, int outputIndex) {
        if (page.equals("stonecutting")) return new int[]{1};
        if (page.equals("smithing")) return new int[]{1, 1, 1};
        if (page.equals("anvil")) {
            AnvilResult result = anvil(player, inputs);
            return result.output.isEmpty() ? null : new int[]{1, Math.max(1, result.secondCost)};
        }
        return null;
    }

    private static AnvilResult anvil(ServerPlayer player, List<ItemStack> inputs) {
        AnvilMenu menu = new AnvilMenu(0, player.getInventory(), ContainerLevelAccess.NULL) {
            @Override public boolean stillValid(net.minecraft.world.entity.player.Player ignored) { return true; }
        };
        menu.getSlot(0).set(inputs.get(0).copyWithCount(1));
        menu.getSlot(1).set(inputs.get(1).copyWithCount(inputs.get(1).getMaxStackSize()));
        menu.createResult();
        return new AnvilResult(menu.getSlot(2).getItem().copy(), menu.getCost(), menu.repairItemCountCost);
    }

    private static int targetSlot(ServerPlayer player, String page, List<ItemStack> inputs, ItemStack stack) {
        if (page.equals("stonecutting")) return 0;
        if (page.equals("anvil")) return firstEmpty(inputs);
        if (!page.equals("smithing")) return -1;
        for (RecipeHolder<SmithingRecipe> holder : player.serverLevel().getRecipeManager().getAllRecipesFor(RecipeType.SMITHING)) {
            SmithingRecipe recipe = holder.value();
            if (inputs.get(0).isEmpty() && recipe.isTemplateIngredient(stack)) return 0;
            if (inputs.get(1).isEmpty() && recipe.isBaseIngredient(stack)) return 1;
            if (inputs.get(2).isEmpty() && recipe.isAdditionIngredient(stack)) return 2;
        }
        return -1;
    }

    private static boolean accepts(ServerPlayer player, String page, int slot, ItemStack stack) {
        if (page.equals("stonecutting")) {
            return slot == 0 && player.serverLevel().getRecipeManager().getRecipeFor(
                    RecipeType.STONECUTTING, new SingleRecipeInput(stack), player.serverLevel()).isPresent();
        }
        if (page.equals("anvil")) return slot < 2;
        if (!page.equals("smithing") || slot >= 3) return false;
        for (RecipeHolder<SmithingRecipe> holder : player.serverLevel().getRecipeManager()
                .getAllRecipesFor(RecipeType.SMITHING)) {
            SmithingRecipe recipe = holder.value();
            if (slot == 0 && recipe.isTemplateIngredient(stack)) return true;
            if (slot == 1 && recipe.isBaseIngredient(stack)) return true;
            if (slot == 2 && recipe.isAdditionIngredient(stack)) return true;
        }
        return false;
    }

    private static int firstEmpty(List<ItemStack> values) {
        for (int i = 0; i < values.size(); i++) if (values.get(i).isEmpty()) return i;
        return -1;
    }
    private static Session session(ServerPlayer player,String page) {
        Session session=new Session(page.equals("smithing")?3:page.equals("anvil")?2:1);
        var data=player.getPersistentData().getCompound("PlayerPersisted").getCompound("recursivecraft_workslots_v2").getCompound(page);
        var list=data.getList("inputs",net.minecraft.nbt.Tag.TAG_COMPOUND);
        for(int i=0;i<Math.min(list.size(),session.inputs.size());i++)
            session.inputs.set(i,ItemStack.parseOptional(player.registryAccess(),list.getCompound(i)));
        session.expected=ItemStack.parseOptional(player.registryAccess(),data.getCompound("expected"));
        return session;
    }
    private static void save(ServerPlayer player,String page,Session session) {
        var persisted=player.getPersistentData().getCompound("PlayerPersisted");
        var all=persisted.getCompound("recursivecraft_workslots_v2");
        var data=new net.minecraft.nbt.CompoundTag();var list=new net.minecraft.nbt.ListTag();
        for(ItemStack item:session.inputs)list.add(item.saveOptional(player.registryAccess()));
        data.put("inputs",list);data.put("expected",session.expected.saveOptional(player.registryAccess()));
        all.put(page,data);persisted.put("recursivecraft_workslots_v2",all);
        player.getPersistentData().put("PlayerPersisted",persisted);
    }
    private static List<ItemStack> copy(List<ItemStack> source) {
        return source.stream().map(ItemStack::copy).toList();
    }

    public record View(List<ItemStack> inputs, List<ItemStack> outputs, int levelCost) { }
    private record Key(UUID player, String page) { }
    private record AnvilResult(ItemStack output, int cost, int secondCost) { }
    private static final class Session {
        private final ArrayList<ItemStack> inputs;
        private ItemStack expected=ItemStack.EMPTY;
        private Session(int size) { inputs = new ArrayList<>(); for (int i=0;i<size;i++) inputs.add(ItemStack.EMPTY); }
        private void clear() { for (int i=0;i<inputs.size();i++) inputs.set(i, ItemStack.EMPTY); }
    }
}
