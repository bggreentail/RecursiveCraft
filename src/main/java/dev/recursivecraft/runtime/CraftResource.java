package dev.recursivecraft.runtime;

import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FlowingFluid;

/** Stable identity for resources that can participate in one recursive plan. */
public record CraftResource(Kind kind, ResourceLocation id, String variant)
        implements Comparable<CraftResource> {
    public CraftResource(Kind kind, ResourceLocation id) {
        this(kind, id, "");
    }

    public CraftResource {
        if (kind == null || id == null) throw new IllegalArgumentException("resource kind/id cannot be null");
        variant = variant == null ? "" : variant;
        // Older clients/saves encoded transient-only patches as an empty component object.
        if (variant.equals("components@{}")) variant = "";
        // Flowing and source variants share one AE fluid key and one bucket. Recipe
        // discovery can encounter minecraft:flowing_water first, while AE stores
        // minecraft:water. Normalize both sides to the source id so valid network
        // fluid stock cannot be reported as missing.
        if (kind == Kind.FLUID) {
            Fluid fluid = BuiltInRegistries.FLUID.get(id);
            if (fluid instanceof FlowingFluid flowing) {
                ResourceLocation source = BuiltInRegistries.FLUID.getKey(flowing.getSource());
                if (source != null) id = source;
            }
        }
    }

    public static CraftResource item(Item item) {
        return new CraftResource(Kind.ITEM, BuiltInRegistries.ITEM.getKey(item));
    }

    /** Processing requests need exact wear as well as enchantments and other stored components. */
    public static CraftResource exactItem(ItemStack stack) {
        if(stack==null||stack.isEmpty())return null;
        var builder=net.minecraft.core.component.DataComponentPatch.builder();
        for(var e:stack.getComponentsPatch().entrySet())if(!e.getKey().isTransient()){
            @SuppressWarnings("unchecked") var type=(net.minecraft.core.component.DataComponentType<Object>)e.getKey();
            if(e.getValue().isPresent())builder.set(type,e.getValue().get());else builder.remove(type);
        }
        var patch=builder.build();return new CraftResource(Kind.ITEM,BuiltInRegistries.ITEM.getKey(stack.getItem()),patch.isEmpty()?"":ItemComponentIdentity.encode(patch));
    }

    /** Preserve recipe-defining components, including modded eggs, genes and custom data. */
    public static CraftResource item(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        var patch=ItemComponentIdentity.patch(stack);
        var enchantments=stack.get(DataComponents.STORED_ENCHANTMENTS);
        if(patch.size()==1&&enchantments!=null&&!enchantments.isEmpty()){
            String variant="ench@"+enchantments.entrySet().stream().map(e->e.getKey().unwrapKey().orElseThrow().location()+"="+e.getIntValue()).sorted().collect(java.util.stream.Collectors.joining(";"));
            return new CraftResource(Kind.ITEM,BuiltInRegistries.ITEM.getKey(stack.getItem()),variant);
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        String potion = contents == null ? "" : contents.potion()
                .flatMap(holder -> holder.unwrapKey())
                .map(key -> key.location().toString()).orElse("");
        if(!patch.isEmpty() && !(patch.size()==1&&!potion.isEmpty()
                && contents.equals(new PotionContents(contents.potion().orElseThrow()))))
            return new CraftResource(Kind.ITEM,BuiltInRegistries.ITEM.getKey(stack.getItem()),ItemComponentIdentity.encode(patch));
        return new CraftResource(Kind.ITEM,
                BuiltInRegistries.ITEM.getKey(stack.getItem()), potion);
    }

    public ItemStack itemStack(HolderLookup.Provider registries) {
        if (kind != Kind.ITEM) return ItemStack.EMPTY;
        if (BeeResources.predicate(this)) return BeeResources.display(this, registries);
        Item item = BuiltInRegistries.ITEM.get(id);
        if (item == null) return ItemStack.EMPTY;
        // Potion/arrow creative defaults add WATER. A resource with no potion patch
        // means empty contents, not water; restore the item prototype before applying its key.
        ItemStack stack = item instanceof net.minecraft.world.item.PotionItem
                || item instanceof net.minecraft.world.item.TippedArrowItem
                ? new ItemStack(item) : item.getDefaultInstance();
        if(variant.startsWith(ItemComponentIdentity.PREFIX))return ItemComponentIdentity.apply(stack,variant,registries);
        if(variant.startsWith("ench@")&&registries!=null){
            for(String entry:variant.substring(5).split(";")){
                int split=entry.lastIndexOf('=');if(split<1)continue;
                var id=ResourceLocation.tryParse(entry.substring(0,split));if(id==null)continue;
                try{int level=Integer.parseInt(entry.substring(split+1));if(level<1||level>255)continue;
                    registries.lookup(Registries.ENCHANTMENT).flatMap(r->r.get(ResourceKey.create(Registries.ENCHANTMENT,id))).ifPresent(e->{
                        if(stack.is(net.minecraft.world.item.Items.ENCHANTED_BOOK)) {
                            var stored=new net.minecraft.world.item.enchantment.ItemEnchantments.Mutable(
                                    stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS,
                                            net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY));
                            stored.set(e,level);
                            stack.set(DataComponents.STORED_ENCHANTMENTS,stored.toImmutable());
                        } else stack.enchant(e,level);
                    });
                }catch(NumberFormatException ignored){}
            }
            return stack;
        }
        ResourceLocation potionId = ResourceLocation.tryParse(variant);
        if (potionId != null && registries != null) {
            registries.lookup(Registries.POTION).flatMap(registry -> registry.get(
                    ResourceKey.create(Registries.POTION, potionId))).ifPresent(holder ->
                            stack.set(DataComponents.POTION_CONTENTS, new PotionContents(holder)));
        }
        return stack;
    }

    public static CraftResource fluid(Fluid fluid) {
        return new CraftResource(Kind.FLUID, BuiltInRegistries.FLUID.getKey(fluid));
    }

    public static CraftResource chemical(ResourceLocation id) {
        return new CraftResource(Kind.CHEMICAL, id);
    }

    public String wire() {
        return kind.wire + "|" + id + (variant.isEmpty() ? "" : "|" + variant);
    }

    /** Plain ids remain item ids for compatibility with existing plans and commands. */
    public static CraftResource parse(String value) {
        if (value == null || value.isBlank()) return null;
        int separator = value.indexOf('|');
        Kind kind = separator < 0 ? Kind.ITEM : Kind.parse(value.substring(0, separator));
        int variantSeparator = separator < 0 ? -1 : value.indexOf('|', separator + 1);
        ResourceLocation id = ResourceLocation.tryParse(separator < 0 ? value
                : variantSeparator < 0 ? value.substring(separator + 1)
                        : value.substring(separator + 1, variantSeparator));
        String variant = variantSeparator < 0 ? "" : value.substring(variantSeparator + 1);
        return kind == null || id == null ? null : new CraftResource(kind, id, variant);
    }

    @Override
    public int compareTo(CraftResource other) {
        return wire().compareTo(other.wire());
    }

    public enum Kind {
        ITEM("item"),
        FLUID("fluid"),
        CHEMICAL("chemical"),
        LIGHTNING("lightning"),
        EXPERIENCE("experience");

        private final String wire;

        Kind(String wire) {
            this.wire = wire;
        }

        public String wire() {
            return wire;
        }

        static Kind parse(String value) {
            try {
                return valueOf(value.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
    }
}
