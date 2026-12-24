package dev.recursivecraft.client;

import dev.recursivecraft.client.integration.jei.*;
import dev.recursivecraft.runtime.CraftResource;
import java.util.*;
import mezz.jei.gui.overlay.elements.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.network.chat.Component;

/** Cached native elements: folders are virtual bookmarks and never real inventory items. */
final class JeiManualFolders {
    private static final String ID="recursivecraft_folder_id";
    final BookmarkFolderStore store;
    private final Map<String,ItemStack> markers=new HashMap<>();
    private final Map<String,IElement<?>> elements=new HashMap<>();
    JeiManualFolders(BookmarkFolderStore store){this.store=store;}
    static String id(ItemStack stack){var data=stack.get(DataComponents.CUSTOM_DATA);return data==null?"":data.copyTag().getString(ID);}
    ItemStack marker(BookmarkFolderStore.Folder folder){return markers.computeIfAbsent(folder.id(),key->{
        var stack=folder.query().isEmpty()?new ItemStack(Items.BOOK):JeiSearchBookmark.create(folder.query(),folder.bindings());
        CustomData.update(DataComponents.CUSTOM_DATA,stack,tag->tag.putString(ID,folder.id()));
        stack.set(DataComponents.CUSTOM_NAME,Component.literal(folder.name()));return stack;
    });}
    IElement<?> element(ItemStack stack){return elements.computeIfAbsent(CraftResource.exactItem(stack).wire(),key->
        JeiBookmarkBridge.typed(stack).<IElement<?>>map(IngredientElement::new).orElse(null));}
    List<IElement<?>> members(BookmarkFolderStore.Folder folder,mezz.jei.api.runtime.IJeiRuntime runtime){
        var result=new ArrayList<IElement<?>>();var seen=new HashSet<String>(folder.excluded());var header=element(marker(folder));if(header!=null)result.add(header);
        for(String wire:folder.items())try {
            var resource=CraftResource.parse(wire);if(resource==null)continue;
            var stack=resource.itemStack(Minecraft.getInstance().level.registryAccess());
            if(!stack.isEmpty()){var e=element(stack);if(e!=null){result.add(e);seen.add(CraftResource.exactItem(stack).wire());}}
        }catch(RuntimeException ignored){ /* Keep missing mod entries on disk for future recovery. */ }
        if(!folder.query().isEmpty())for(var match:JeiBookmarkQueries.results(runtime,new JeiSearchBookmark.Search(folder.query(),folder.bindings()))){
            var stack=match.getTypedIngredient().getItemStack().orElse(ItemStack.EMPTY);
            if(stack.isEmpty()||seen.add(CraftResource.exactItem(stack).wire()))result.add(match);
        }
        return result;
    }
    void changed(){markers.clear();elements.clear();}
}
