package dev.recursivecraft.runtime;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

/** Canonical, persisted item component identity. Quantity and current tool wear are not recipe identity. */
final class ItemComponentIdentity {
    static final String PREFIX = "components@";
    private static final java.util.Map<DataComponentPatch,String> ENCODED=new java.util.LinkedHashMap<>(128,.75f,true){
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<DataComponentPatch,String> e){return size()>4096;}
    };
    private ItemComponentIdentity() {}

    @SuppressWarnings("unchecked")
    static DataComponentPatch patch(ItemStack stack) {
        var builder=DataComponentPatch.builder();
        for(var e:stack.getComponentsPatch().entrySet()) {
            // Runtime-only display/cache data has no persisted recipe identity.
            if(e.getKey()==DataComponents.DAMAGE || e.getKey().isTransient())continue;
            var type=(DataComponentType<Object>)e.getKey();
            if(e.getValue().isPresent())builder.set(type,e.getValue().get());else builder.remove(type);
        }
        return builder.build();
    }

    static synchronized String encode(DataComponentPatch patch) {
        if(patch.isEmpty())return "";
        String cached=ENCODED.get(patch);if(cached!=null)return cached;
        var registries=registries();
        var ops=registries==null?NbtOps.INSTANCE:RegistryOps.create(NbtOps.INSTANCE,registries);
        var encoded=DataComponentPatch.CODEC.encodeStart(ops,patch);
        if(encoded.result().isEmpty()&&registries!=null)
            encoded=DataComponentPatch.CODEC.encodeStart(new IsolatedRegistryOps(registries),patch);
        Tag tag=encoded.getOrThrow();
        String result=tag instanceof CompoundTag compound && compound.isEmpty()?"":PREFIX+canonical(tag);
        ENCODED.put(patch,result);return result;
    }

    /** NeoForge holders compare by key across worlds. A prior foreign-holder failure may be
     * cached by vanilla's component EncoderCache under an equal value and the correct ops.
     * Retry with a fresh cache identity, while retaining all original registry validation. */
    private static final class IsolatedRegistryOps extends RegistryOps<Tag> {
        IsolatedRegistryOps(HolderLookup.Provider registries){
            super(NbtOps.INSTANCE,new RegistryOps.HolderLookupAdapter(registries));
        }
        @Override public boolean equals(Object other){return this==other;}
        @Override public int hashCode(){return System.identityHashCode(this);}
    }

    static ItemStack apply(ItemStack stack,String variant,HolderLookup.Provider registries) {
        try {
            var tag=parseComponents(variant.substring(PREFIX.length()));
            var ops=registries==null?NbtOps.INSTANCE:RegistryOps.create(NbtOps.INSTANCE,registries);
            stack.applyComponents(DataComponentPatch.CODEC.parse(ops,tag).getOrThrow());
            return stack;
        } catch(Exception invalid) {
            // An unreadable specialized stack must never become its ordinary, empty counterpart.
            return ItemStack.EMPTY;
        }
    }

    /** NbtOps may encode codec discriminators as an empty compound key. Binary NBT
     * permits it, but vanilla's SNBT parser rejects it. Preserve it through parsing. */
    static CompoundTag parseComponents(String text) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String marker="__recursivecraft_empty_key__";
        while(text.contains(marker))marker+="_";
        var reader=new com.mojang.brigadier.StringReader(text);
        var escaped=new StringBuilder();
        while(reader.canRead()) {
            char c=reader.peek();
            if(c=='\"' || c=='\'') {
                int start=reader.getCursor();
                String value=reader.readString();
                int end=reader.getCursor();
                int next=end;
                while(next<text.length() && Character.isWhitespace(text.charAt(next)))next++;
                if(value.isEmpty() && next<text.length() && text.charAt(next)==':')
                    escaped.append(StringTag.quoteAndEscape(marker));
                else escaped.append(text,start,end);
            } else escaped.append(reader.read());
        }
        CompoundTag result=TagParser.parseTag(escaped.toString());
        restoreEmptyKeys(result,marker);
        return result;
    }
    private static void restoreEmptyKeys(Tag tag,String marker) {
        if(tag instanceof CompoundTag compound) {
            for(String key:java.util.List.copyOf(compound.getAllKeys())) {
                Tag value=compound.get(key);
                restoreEmptyKeys(value,marker);
                if(key.equals(marker)) {compound.remove(key);compound.put("",value);}
            }
        } else if(tag instanceof ListTag list)for(Tag value:list)restoreEmptyKeys(value,marker);
    }

    static HolderLookup.Provider registries() {
        // Integrated-server registries own different Holder references than JEI's client stacks.
        if(net.neoforged.fml.loading.FMLEnvironment.dist==net.neoforged.api.distmarker.Dist.CLIENT){
            var client=dev.recursivecraft.client.ClientResourceRegistries.currentThread();
            if(client!=null)return client;
        }
        var server=net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if(server!=null)return server.registryAccess();
        return null;
    }

    private static String canonical(Tag tag) {
        if(tag instanceof CompoundTag compound)return compound.getAllKeys().stream().sorted()
                .map(k->StringTag.quoteAndEscape(k)+":"+canonical(compound.get(k)))
                .collect(java.util.stream.Collectors.joining(",","{","}"));
        if(tag instanceof ListTag list)return list.stream().map(ItemComponentIdentity::canonical)
                .collect(java.util.stream.Collectors.joining(",","[","]"));
        return tag.toString();
    }
}
