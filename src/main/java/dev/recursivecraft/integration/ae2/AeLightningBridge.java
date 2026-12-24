package dev.recursivecraft.integration.ae2;

import appeng.api.stacks.AEKey;
import dev.recursivecraft.runtime.CraftResource;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

/** Optional AE2LT API bridge; an absent integration never loads its classes. */
public final class AeLightningBridge {
    private static final String KEY="com.moakiee.ae2lt.me.key.LightningKey";
    public static final ResourceLocation HIGH=ResourceLocation.parse("ae2lt:high_voltage_lightning");
    public static final ResourceLocation EXTREME=ResourceLocation.parse("ae2lt:extreme_high_voltage_lightning");
    private AeLightningBridge(){}
    public static CraftResource resource(AEKey key){
        return key!=null&&key.getClass().getName().equals(KEY)?new CraftResource(CraftResource.Kind.LIGHTNING,key.getId()):null;
    }
    public static AEKey key(CraftResource resource){
        if(resource==null||resource.kind()!=CraftResource.Kind.LIGHTNING||!ModList.get().isLoaded("ae2lt"))return null;
        String field=resource.id().equals(HIGH)?"HIGH_VOLTAGE":resource.id().equals(EXTREME)?"EXTREME_HIGH_VOLTAGE":null;
        if(field==null)return null;
        try{return (AEKey)Class.forName(KEY).getField(field).get(null);}
        catch(ReflectiveOperationException|LinkageError ignored){return null;}
    }
    public static int config(String getter){
        if(!ModList.get().isLoaded("ae2lt"))return 0;
        try{return ((Number)Class.forName("com.moakiee.ae2lt.config.AE2LTCommonConfig").getMethod(getter).invoke(null)).intValue();}
        catch(ReflectiveOperationException|LinkageError ignored){return 0;}
    }
}
