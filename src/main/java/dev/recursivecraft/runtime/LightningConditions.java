package dev.recursivecraft.runtime;

import dev.recursivecraft.integration.ae2.AeLightningBridge;
import java.util.List;
import java.util.function.ToLongFunction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/** Paid conditions for world item transformations, never a substitute for native machine lightning. */
public final class LightningConditions {
    public static final CraftResource HIGH=new CraftResource(CraftResource.Kind.LIGHTNING,AeLightningBridge.HIGH);
    public static final CraftResource CHARGED_SNOWBALL=new CraftResource(CraftResource.Kind.ITEM,
            ResourceLocation.parse("powah:charged_snowball"));
    private LightningConditions(){}

    public static List<CraftResource> alternatives(){
        return alternatives(BuiltInRegistries.ITEM.containsKey(CHARGED_SNOWBALL.id()));
    }
    static List<CraftResource> alternatives(boolean snowballRegistered){
        return snowballRegistered?List.of(HIGH,CHARGED_SNOWBALL):List.of(HIGH);
    }
    private static boolean pair(List<CraftResource> alternatives){
        return alternatives.size()==2&&alternatives.contains(HIGH)&&alternatives.contains(CHARGED_SNOWBALL);
    }
    /** Preserve explicit snowball choices; a previously selected HV condition can fall back if stock changed. */
    static CraftResource select(List<CraftResource> alternatives,CraftResource preferred,long required,
            ToLongFunction<CraftResource> available){
        if(required<1)return null;
        for(var choice:alternatives){
            boolean fallback=pair(alternatives)&&HIGH.equals(preferred)&&CHARGED_SNOWBALL.equals(choice);
            if(preferred!=null&&!preferred.equals(choice)&&!fallback)continue;
            if(available.applyAsLong(choice)>=required)return choice;
        }
        return null;
    }
    /** Only the one-condition-per-32 world group gets HV priority, not arbitrary ingredient alternatives. */
    static int planningPriority(List<CraftResource> alternatives,CraftResource choice,long hvStock,
            long conditionCount,boolean worldGroup){
        return worldGroup&&pair(alternatives)&&hvStock>=conditionCount?(HIGH.equals(choice)?0:1):0;
    }
}
