package dev.recursivecraft.runtime;

import appeng.recipes.transform.TransformRecipe;
import java.util.Collection;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.phys.AABB;

/** Fluid conditions belong to native recipes, never to a pack or a list of output names. */
public final class WorldFluidInteraction {
    // RecipeHolder equality is ID-based: two reload generations with the same ID
    // must not share a cached signature. TransformRecipe has object identity equality.
    private static final java.util.Map<TransformRecipe,String> SIGNATURES=new java.util.WeakHashMap<>();
    private static final ThreadLocal<RecipeHolder<TransformRecipe>> SELECTED = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> SCOPED = new ThreadLocal<>();

    static String signature(RecipeHolder<?> holder,net.minecraft.server.level.ServerLevel level){
        return SIGNATURES.computeIfAbsent((TransformRecipe)holder.value(),key->{
            var ops=level.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
            var json=net.minecraft.world.item.crafting.Recipe.CODEC.encodeStart(ops,key).getOrThrow();
            return dev.recursivecraft.planner.RecipeContentHash.hash(dev.recursivecraft.planner.RecipeContentHash.canonical(json));
        });
    }

    static BlockPos findSite(ServerPlayer player, RecipeHolder<?> holder) {
        for (var pos : BlockPos.withinManhattan(player.blockPosition(), 8, 4, 8)) {
            if (validSite(player, pos, holder) && emptySite(player, pos)) return pos.immutable();
        }
        return null;
    }

    static boolean validSite(ServerPlayer player, BlockPos pos, RecipeHolder<?> holder) {
        var level = player.serverLevel();
        if (!(holder.value() instanceof TransformRecipe recipe) || !recipe.getCircumstance().isFluid()
                || !level.hasChunksAt(pos.offset(-3,-2,-3),pos.offset(3,2,3))
                || !level.mayInteract(player,pos)) return false;
        var center = pos.getCenter();
        return recipe.getCircumstance().isFluid(level.getFluidState(pos))
                && level.noCollision(new AABB(center.x-.125,center.y-.125,center.z-.125,
                        center.x+.125,center.y+.125,center.z+.125));
    }

    static boolean emptySite(ServerPlayer player, BlockPos pos) {
        return player.serverLevel().getEntitiesOfClass(ItemEntity.class,new AABB(pos).inflate(3,2,3)).isEmpty();
    }

    /** Invoked by the native engine mixin, only while our paid fluid operation is active. */
    public static Collection<RecipeHolder<TransformRecipe>> recipes(Collection<RecipeHolder<TransformRecipe>> original) {
        var selected = SELECTED.get();
        if (selected == null) return original;
        SCOPED.set(true);
        return List.of(selected);
    }

    static boolean transform(RecipeHolder<TransformRecipe> holder, BooleanSupplier nativeCall) {
        if (SELECTED.get()!=null) throw new IllegalStateException("Nested fluid transformation");
        SELECTED.set(holder);
        SCOPED.set(false);
        try {
            boolean result=nativeCall.getAsBoolean();
            if (!Boolean.TRUE.equals(SCOPED.get())) throw new IllegalStateException("Native recipe scope not applied");
            return result;
        } finally {
            SELECTED.remove();
            SCOPED.remove();
        }
    }
}
