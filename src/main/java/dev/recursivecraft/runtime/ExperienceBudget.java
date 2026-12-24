package dev.recursivecraft.runtime;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionSource;
import dev.recursivecraft.integration.ae2.ExperienceFluidCompat;
import java.util.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Virtual recipes use spendable XP points, with player XP before network fluid. */
public final class ExperienceBudget {
    public static final CraftResource RESOURCE=new CraftResource(CraftResource.Kind.EXPERIENCE,ResourceLocation.parse("minecraft:experience"));
    public static Map<CraftResource,Long> stock(ServerPlayer player,IGrid grid,Map<CraftResource,Long> original){
        var stock=new HashMap<>(original);
        stock.put(RESOURCE,ExperienceFluidCompat.currentPlayerPoints(player)+ExperienceFluidCompat.storedPoints(grid));
        return stock;
    }
    static boolean consume(ServerPlayer player,IGrid grid,long points){
        if(points<=0)return true;
        long personal=Math.min(points,ExperienceFluidCompat.currentPlayerPoints(player));
        if(personal+ExperienceFluidCompat.storedPoints(grid)<points)return false;
        long network=ExperienceFluidCompat.extractPoints(grid,points-personal,IActionSource.ofPlayer(player));
        if(network!=points-personal){
            // Extraction is synchronous. If a third-party storage accepts only part,
            // return its points to the player rather than lose XP or craft for free.
            while(network>0){int n=(int)Math.min(Integer.MAX_VALUE,network);player.giveExperiencePoints(n);network-=n;}
            return false;
        }
        while(personal>0){int n=(int)Math.min(Integer.MAX_VALUE,personal);player.giveExperiencePoints(-n);personal-=n;}
        ExperienceFluidCompat.normalizePlayerPoints(player);return true;
    }
    private ExperienceBudget(){}
}
