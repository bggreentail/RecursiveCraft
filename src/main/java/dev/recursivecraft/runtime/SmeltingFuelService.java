package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.content.SmeltingFuelBudget;
import dev.recursivecraft.integration.ae2.AeStorageAccess;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;

/** A selected fuel is a marker; replenish by debiting AE stock only when work needs it. */
public final class SmeltingFuelService {
    public record Consumption(double work,boolean purchased) { }
    private SmeltingFuelService() { }
    public static boolean accepts(ItemStack stack) {
        if(stack.isEmpty())return false;
        return stack.getBurnTime(RecipeType.SMELTING)>0;
    }
    public static Consumption consume(ServerPlayer player,IGrid grid,NetworkLinkerUpgradeData data,double requested) {
        if(requested<=0)return new Consumption(0,false);
        if(data.smeltPower()) {
            var key=dev.recursivecraft.integration.ae2.AeFeFuelBridge.key();
            long extracted=key==null?0:AeStorageAccess.extractUnpowered(grid,key,SmeltingFuelBudget.energy(requested),false,
                    appeng.api.networking.security.IActionSource.ofPlayer(player));
            return new Consumption(Math.min(requested,extracted/(double)SmeltingFuelBudget.FE_PER_PROGRESS),false);
        }
        boolean[] purchased={false};
        var payment=dev.recursivecraft.content.SmeltingFuelLedger.pay(requested,data.smeltFuelCredit(),()-> {
            ItemStack fuel=data.smeltFuel(player.registryAccess());
            if(fuel.isEmpty())return 0;
            int burn=fuel.getBurnTime(RecipeType.SMELTING);
            if(burn<=0)return 0;
            boolean fluidLava=fuel.is(net.minecraft.world.item.Items.LAVA_BUCKET)
                    && AeStorageAccess.extractUnpowered(grid,appeng.api.stacks.AEFluidKey.of(net.minecraft.world.level.material.Fluids.LAVA),1000,true,
                            appeng.api.networking.security.IActionSource.ofPlayer(player))>=1000;
            if(fluidLava) {
                if(AeStorageAccess.extractUnpowered(grid,appeng.api.stacks.AEFluidKey.of(net.minecraft.world.level.material.Fluids.LAVA),1000,false,
                        appeng.api.networking.security.IActionSource.ofPlayer(player))!=1000)return 0;
            } else {
                var key=AeStorageAccess.key(CraftResource.item(fuel),player.registryAccess());
                if(key==null || AeStorageAccess.extractUnpowered(grid,key,1,false,
                        appeng.api.networking.security.IActionSource.ofPlayer(player))!=1)return 0;
                ItemStack remainder=fuel.getCraftingRemainingItem();
                if(!remainder.isEmpty()) {
                    var resource=CraftResource.item(remainder);
                    var remainderKey=AeStorageAccess.key(resource,player.registryAccess());
                    long returned=remainderKey==null?0:AeStorageAccess.insertUnpowered(grid,remainderKey,remainder.getCount(),false,
                            appeng.api.networking.security.IActionSource.ofPlayer(player));
                    if(returned<remainder.getCount())data.addSmeltOutput(resource.wire(),remainder.getCount()-returned);
                }
            }
            purchased[0]=true;
            return burn;
        });
        double paid=payment.work();
        data.setSmeltFuelCredit(payment.remaining());
        return new Consumption(paid,purchased[0]);
    }
}
