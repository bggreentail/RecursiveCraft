package dev.recursivecraft.client.integration.jei;
import dev.recursivecraft.content.MimeticToolData;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.NetworkLinkerUpgradeData;
import dev.recursivecraft.network.CraftlinePayloads;
import dev.recursivecraft.runtime.MimeticUpgradePlanning;
import dev.recursivecraft.runtime.UpgradePlanning;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
/** Selection persists across JEI pages and is scoped to the current player/world. */
final class JeiUpgradeSelection {
    private static final Set<MimeticToolData.Upgrade> TOOL=EnumSet.noneOf(MimeticToolData.Upgrade.class);
    private static final Set<NetworkLinkerUpgradeData.Upgrade> LINKER=EnumSet.noneOf(NetworkLinkerUpgradeData.Upgrade.class);
    private static final Set<MimeticToolData.Upgrade> OWNED_TOOL=EnumSet.noneOf(MimeticToolData.Upgrade.class);
    private static final Set<NetworkLinkerUpgradeData.Upgrade> OWNED_LINKER=EnumSet.noneOf(NetworkLinkerUpgradeData.Upgrade.class);
    private static Object player,level;
    private static int scannedTick=Integer.MIN_VALUE;
    private static void scope(){
        var mc=Minecraft.getInstance();
        if(player!=mc.player||level!=mc.level){TOOL.clear();LINKER.clear();player=mc.player;level=mc.level;scannedTick=Integer.MIN_VALUE;}
        if(mc.player==null){OWNED_TOOL.clear();OWNED_LINKER.clear();return;}
        if(scannedTick==mc.player.tickCount)return;
        scannedTick=mc.player.tickCount;OWNED_TOOL.clear();OWNED_LINKER.clear();
        // Decode each carried host once per tick, shared by all visible JEI pages and their buttons.
        for(int i=0;i<mc.player.getInventory().getContainerSize();i++){
            ItemStack stack=mc.player.getInventory().getItem(i);
            if(stack.is(ModContent.MIMETIC_TOOL.get())){
                var data=MimeticToolData.load(stack,mc.player.registryAccess());
                for(var upgrade:MimeticToolData.Upgrade.values())if(data.has(upgrade))OWNED_TOOL.add(upgrade);
            }else if(stack.is(ModContent.NETWORK_LINKER.get())){
                var data=NetworkLinkerUpgradeData.load(stack);
                for(var upgrade:NetworkLinkerUpgradeData.Upgrade.values())if(data.has(upgrade))OWNED_LINKER.add(upgrade);
            }
        }
    }
    static boolean installed(MimeticToolData.Upgrade upgrade){
        scope();return OWNED_TOOL.contains(upgrade);
    }
    static boolean installed(NetworkLinkerUpgradeData.Upgrade upgrade){
        scope();return OWNED_LINKER.contains(upgrade);
    }
    static boolean selected(MimeticToolData.Upgrade upgrade){scope();return !installed(upgrade)&&(TOOL.contains(upgrade)
            ||upgrade.chainStage>0&&TOOL.stream().anyMatch(value->value.chainStage>=upgrade.chainStage));}
    static boolean selected(NetworkLinkerUpgradeData.Upgrade upgrade){scope();return !installed(upgrade)&&LINKER.contains(upgrade);}
    static boolean toggle(MimeticToolData.Upgrade upgrade,boolean simulate){
        scope();if(installed(upgrade))return true;if(simulate)return true;
        if(!TOOL.remove(upgrade)){if(upgrade.chainStage>0)TOOL.removeIf(value->value.chainStage>0);TOOL.add(upgrade);}
        dev.recursivecraft.client.JeiUpgradeUi.click();return true;
    }
    static boolean toggle(NetworkLinkerUpgradeData.Upgrade upgrade,boolean simulate){
        scope();if(installed(upgrade))return true;if(simulate)return true;
        if(!LINKER.remove(upgrade))LINKER.add(upgrade);dev.recursivecraft.client.JeiUpgradeUi.click();return true;
    }
    static List<CraftlinePayloads.ResourceAmount> goals(boolean mimetic){
        scope();TOOL.removeIf(JeiUpgradeSelection::installed);LINKER.removeIf(JeiUpgradeSelection::installed);
        List<CraftlinePayloads.ResourceAmount> goals=new ArrayList<>();
        if(mimetic){
            TOOL.stream().filter(value->value.chainStage==0).forEach(value->goals.add(new CraftlinePayloads.ResourceAmount(MimeticUpgradePlanning.output(value).wire(),1)));
            TOOL.stream().filter(value->value.chainStage>0).max(Comparator.comparingInt(value->value.chainStage))
                    .ifPresent(value->goals.add(new CraftlinePayloads.ResourceAmount(MimeticUpgradePlanning.output(value).wire(),1)));
        }else LINKER.forEach(value->goals.add(new CraftlinePayloads.ResourceAmount(UpgradePlanning.output(value).wire(),1)));
        return List.copyOf(goals);
    }
    static int count(boolean mimetic){scope();return mimetic?(int)Arrays.stream(MimeticToolData.Upgrade.values()).filter(JeiUpgradeSelection::selected).count():goals(false).size();}
}
