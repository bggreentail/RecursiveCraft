package dev.recursivecraft.client.integration.jei;

import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

/** The native JEI bookmark codec persists the query, rather than a snapshot of its matches. */
public final class JeiSearchBookmark {
    private static final String ROOT = "recursivecraft_search_bookmark";
    public record Search(String text, Map<String, String> bindings) {
        public Search { bindings = Map.copyOf(bindings); }
    }
    private JeiSearchBookmark() { }
    public static ItemStack create(String text, Map<String, String> bindings) {
        if (text == null || text.isBlank() || text.length() > 2048) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(Items.BOOK);
        CompoundTag search = new CompoundTag(); search.putString("version", "1"); search.putString("text", text);
        ListTag ids = new ListTag();
        new TreeMap<>(bindings).entrySet().stream().limit(256).forEach(entry -> {
            CompoundTag value = new CompoundTag(); value.putString("term", entry.getKey());
            value.putString("id", entry.getValue()); ids.add(value);
        });
        search.put("bindings", ids);
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.put(ROOT, search));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("收藏夹 · " + text));
        stack.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("搜索条件：" + text),
            Component.literal("单击打开搜索 · 右键管理收藏夹"))));
        return stack;
    }
    public static Optional<Search> read(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return Optional.empty();
        var data = stack.get(DataComponents.CUSTOM_DATA); if (data == null) return Optional.empty();
        var tag = data.copyTag(); if (!tag.contains(ROOT, Tag.TAG_COMPOUND)) return Optional.empty();
        var search = tag.getCompound(ROOT); String text = search.getString("text");
        if (!search.getString("version").equals("1") || text.isBlank() || text.length() > 2048) return Optional.empty();
        Map<String, String> bindings = new LinkedHashMap<>(); var ids = search.getList("bindings", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(ids.size(), 256); i++) {
            var value = ids.getCompound(i); String term = value.getString("term"), id = value.getString("id");
            if (!term.isBlank() && !id.isBlank()) bindings.put(term, id);
        }
        return Optional.of(new Search(text, bindings));
    }
}
