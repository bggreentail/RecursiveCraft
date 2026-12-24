package dev.recursivecraft.runtime;

import dev.recursivecraft.data.CraftlineSavedData;
import java.util.List;
import java.util.Map;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;

/** Legacy item/blueprint entry, using the same catalog and solver as the planning tree. */
public final class PlanningService {
    private PlanningService() {}

    public static PlanningResult plan(ServerPlayer player,GlobalPos anchor,ResourceLocation targetId,long count) {
        if(count<1 || count>1_000_000L)return PlanningResult.failure(targetId,count,"error.recursivecraft.invalid_amount");
        var target=BuiltInRegistries.ITEM.get(targetId);
        if(target==Items.AIR)return PlanningResult.failure(targetId,count,"error.recursivecraft.unknown_item");
        var data=CraftlineSavedData.get(player.server);
        var owner=player.getUUID();
        var result=RecipeTreePlanning.plan(player,anchor,CraftResource.item(target),count,
                data.recipeDefaults(owner),data.ingredientDefaults(owner),data.recipeAmountOverrides(owner),data.prunedResources(owner));
        return new PlanningResult(targetId,count,result.craftable(),result.error(),result.missing(),result.steps(),result.seedReserves());
    }

    public record PlanningResult(ResourceLocation target,long count,boolean craftable,String error,
            Map<CraftResource,Long> missing,List<OrderStep> steps,Map<CraftResource,Long> seedReserves) {
        public PlanningResult(ResourceLocation target,long count,boolean craftable,String error,
                Map<CraftResource,Long> missing,List<OrderStep> steps) {
            this(target,count,craftable,error,missing,steps,Map.of());
        }
        public PlanningResult {missing=Map.copyOf(missing);steps=List.copyOf(steps);seedReserves=Map.copyOf(seedReserves);}
        static PlanningResult failure(ResourceLocation target,long count,String error) {
            return new PlanningResult(target,count,false,error,Map.of(),List.of());
        }
    }
}
