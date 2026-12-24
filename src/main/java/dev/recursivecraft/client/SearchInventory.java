package dev.recursivecraft.client;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.client.gui.me.common.Repo;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.ItemStack;

/** Last terminal snapshot survives GUI changes, but never a server connection change. */
@net.neoforged.fml.common.EventBusSubscriber(modid="recursivecraft",value=net.neoforged.api.distmarker.Dist.CLIENT)
public final class SearchInventory {
    private static Screen screen;
    private static Repo repo;
    private static final CachedInventorySnapshot<AEKey> snapshot=new CachedInventorySnapshot<>();
    private static final Map<Long,String> labels=new HashMap<>();
    public static String label(long amount){return labels.computeIfAbsent(amount,JeiSelectionOverlay::stockLabel);}
    private static Repo pending;
    @net.neoforged.bus.api.SubscribeEvent
    public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event){
        check();
        if(pending!=null&&System.nanoTime()-lastCapture>=100_000_000L){
            var source=pending;pending=null;if(repo==source)refresh(source);
        }
    }
    private static long lastCapture;
    /** Coalesce rapid terminal updates; all game reads remain on the client thread. */
    public static boolean refresh(Repo source){
        check();long now=System.nanoTime();
        if(repo==source&&now-lastCapture<100_000_000L){pending=source;return true;}
        pending=null;capture(source);lastCapture=now;return true;
    }
    private static long revision;
    private static long shapeRevision;
    private SearchInventory() { }
    public static void capture(Repo source){
        var current=Minecraft.getInstance().screen;if(!(current instanceof appeng.client.gui.me.common.MEStorageScreen))return;
        var next=new LinkedHashMap<AEKey,Long>();
        for(var entry:source.getAllEntries())next.put(entry.getWhat(),Math.max(0,entry.getStoredAmount()));
        if(repo==source&&screen==current&&snapshot.values().equals(next))return;
        if(repo!=source||screen!=current||!snapshot.values().keySet().equals(next.keySet()))shapeRevision++;
        repo=source;screen=current;snapshot.publish(Minecraft.getInstance().getConnection(),next);labels.clear();revision++;
    }
    public static long revision(){check();return revision;}
    public static long shapeRevision(){check();return shapeRevision;}
    public static boolean isSource(Repo source){check();return repo==source;}
    public static boolean available(){check();return snapshot.available();}
    public static boolean live(){check();return repo!=null;}
    private static void check(){
        if(!snapshot.available()&&repo==null)return;
        var mc=Minecraft.getInstance();
        if(mc==null){reset();return;}
        if(snapshot.invalidate(mc.getConnection(),mc.level!=null)){repo=null;pending=null;screen=null;labels.clear();revision++;shapeRevision++;return;}
        if(repo!=null&&mc.screen!=screen){repo=null;screen=null;pending=null;}
    }
    /** Flush a coalesced final update before releasing the terminal; retain only immutable data. */
    public static void detach(){
        if(repo!=null&&pending!=null&&Minecraft.getInstance().screen==screen)capture(repo);
        repo=null;screen=null;pending=null;
    }
    public static void reset(){if(snapshot.available()||repo!=null){snapshot.clear();repo=null;pending=null;screen=null;labels.clear();revision++;shapeRevision++;}}
    public static long amount(ItemStack stack){return available()?snapshot.values().getOrDefault(AEItemKey.of(stack),0L):-1;}
    public static long[] quantities(List<? extends mezz.jei.api.ingredients.ITypedIngredient<?>> ingredients){
        if(!available())return null;
        return ingredients.stream().mapToLong(t->t.getItemStack().map(SearchInventory::amount).orElse(-1L)).toArray();
    }
    public static List<mezz.jei.api.ingredients.ITypedIngredient<?>> includeStoredVariants(List<mezz.jei.api.ingredients.ITypedIngredient<?>> base){
        if(!available())return base;
        var result=new ArrayList<>(base);var seen=new HashSet<AEItemKey>();var allowedItems=new HashSet<net.minecraft.world.item.Item>();
        for(var typed:base)typed.getItemStack().ifPresent(stack->{seen.add(AEItemKey.of(stack));allowedItems.add(stack.getItem());});
        for(var key:snapshot.values().keySet())if(key instanceof AEItemKey item&&allowedItems.contains(item.getItem())&&seen.add(item)){
            var typed=dev.recursivecraft.client.integration.jei.JeiBookmarkBridge.visibleTyped(item.toStack());typed.ifPresent(result::add);
        }
        return List.copyOf(result);
    }
}
