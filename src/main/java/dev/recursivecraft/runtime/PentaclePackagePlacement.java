package dev.recursivecraft.runtime;

import com.klikli_dev.occultism.common.blockentity.GoldenSacrificialBowlBlockEntity;
import com.klikli_dev.occultism.common.blockentity.SacrificialBowlBlockEntity;
import com.klikli_dev.occultism.registry.OccultismRecipes;
import dev.recursivecraft.content.ModContent;
import dev.recursivecraft.content.PentaclePackageRecipe;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

public final class PentaclePackagePlacement {
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    public static BlockPos anchor(Level level, BlockPos clicked, Direction face) {
        if (level.getBlockEntity(clicked) instanceof GoldenSacrificialBowlBlockEntity) return clicked;
        return level.getBlockState(clicked).canBeReplaced() ? clicked : clicked.relative(face);
    }
    public static Rotation rotation(Direction direction) {
        return switch (direction) {
            case EAST -> Rotation.CLOCKWISE_90;
            case SOUTH -> Rotation.CLOCKWISE_180;
            case WEST -> Rotation.COUNTERCLOCKWISE_90;
            default -> Rotation.NONE;
        };
    }
    public static PentaclePackageRecipe recipe(Level level, ResourceLocation id) {
        return level.getRecipeManager().getAllRecipesFor(ModContent.PENTACLE_PACKAGE_TYPE.get()).stream()
                .map(net.minecraft.world.item.crafting.RecipeHolder::value).filter(r -> r.pentacle().equals(id)).findFirst().orElse(null);
    }
    public static List<PentacleBlueprint.Choice> palette(PentacleBlueprint blueprint, ItemStack stack, boolean creative) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        var choices = tag.getList("choices",Tag.TAG_STRING);
        if (choices.isEmpty() && creative) return blueprint.groups().stream().map(g -> g.choices().getFirst()).toList();
        if (choices.size() != blueprint.groups().size()) return List.of();
        var result = new ArrayList<PentacleBlueprint.Choice>();
        for(int i=0;i<choices.size();i++) {
            var id = ResourceLocation.tryParse(choices.getString(i));
            var choice = id == null ? null : blueprint.groups().get(i).choice(BuiltInRegistries.ITEM.get(id));
            if (choice == null) return List.of();
            result.add(choice);
        }
        return List.copyOf(result);
    }
    public static InteractionResult place(UseOnContext context, ResourceLocation id) {
        if (!(context.getPlayer() instanceof ServerPlayer player) || !(context.getLevel() instanceof ServerLevel level)) return InteractionResult.FAIL;
        var recipe = recipe(level,id);
        if (recipe == null) return fail(player,"pentacle_invalid");
        var blueprint = PentacleBlueprint.get(recipe);
        ItemStack pack = context.getItemInHand();
        var palette = palette(blueprint,pack,player.isCreative());
        if(palette.size()!=blueprint.groups().size()) return fail(player,"pentacle_invalid");
        if(!player.isCreative()) {
            var expected = new HashMap<Item,Integer>();
            for(int i=0;i<palette.size();i++) if(!blueprint.groups().get(i).chalk()) expected.merge(palette.get(i).item(),blueprint.groups().get(i).count(),Integer::sum);
            var actual = new HashMap<Item,Integer>();
            for(var stack:pack.getOrDefault(DataComponents.CONTAINER,ItemContainerContents.EMPTY).nonEmptyItems()) {
                if (!ItemStack.isSameItemSameComponents(stack,stack.getItem().getDefaultInstance())) return fail(player,"pentacle_invalid");
                actual.merge(stack.getItem(),stack.getCount(),Integer::sum);
            }
            if(!actual.equals(expected)) return fail(player,"pentacle_invalid");
        }
        BlockPos anchor = anchor(level,context.getClickedPos(),context.getClickedFace());
        Rotation rotation = rotation(player.getDirection());
        var next = new LinkedHashMap<BlockPos,BlockState>();
        blueprint.cells().stream().sorted(Comparator.comparingInt(c -> c.offset().getY())).forEach(cell ->
                next.put(anchor.offset(cell.offset().rotate(rotation)),palette.get(cell.group()).state().rotate(rotation)));
        var old = new LinkedHashSet<BlockPos>();
        if(level.getBlockEntity(anchor) instanceof GoldenSacrificialBowlBlockEntity bowl) {
            if(bowl.ritualActive || bowl.getCurrentRitualRecipe()!=null
                    || OccultismRitualOutcomes.get(player.server).pending(net.minecraft.core.GlobalPos.of(level.dimension(),anchor))) return fail(player,"pentacle_busy");
            PentacleBlueprint previous = null; Rotation previousRotation = null;
            for(var holder:level.getRecipeManager().getAllRecipesFor(ModContent.PENTACLE_PACKAGE_TYPE.get())) {
                var candidate = PentacleBlueprint.get(holder.value());
                var facing = candidate.multiblock().validate(level,anchor);
                if(facing!=null && (previous==null || candidate.cells().size()>previous.cells().size())) { previous=candidate;previousRotation=facing; }
            }
            if(previous==null) return fail(player,"pentacle_unrecognized");
            for(var cell:previous.cells()) {
                var pos=anchor.offset(cell.offset().rotate(previousRotation));
                var state=level.getBlockState(pos);
                if(previous.groups().get(cell.group()).choices().stream().anyMatch(c -> c.state().getBlock()==state.getBlock())) old.add(pos);
            }
            var previousId=previous.multiblock().getId();
            level.getRecipeManager().getAllRecipesFor(OccultismRecipes.RITUAL_TYPE.get()).stream()
                    .filter(h->h.value().getPentacleId().equals(previousId)).findFirst().ifPresent(h ->
                            OccultismBowlScope.bowls(level,anchor,h.value()).forEach(b -> old.add(b.getBlockPos())));
        }
        var touched = new LinkedHashSet<BlockPos>(old); touched.addAll(next.keySet());
        for(var pos:touched) {
            if(!level.isLoaded(pos) || !level.isInWorldBounds(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !level.mayInteract(player,pos) || !player.mayUseItemAt(pos,context.getClickedFace(),pack)) return fail(player,"pentacle_blocked");
            var state=level.getBlockState(pos);
            if(!old.contains(pos) && !state.isAir()) return fail(player,"pentacle_obstructed");
            var entity=level.getBlockEntity(pos);
            if(entity instanceof SacrificialBowlBlockEntity bowl && !bowl.itemStackHandler.getStackInSlot(0).isEmpty()) return fail(player,"pentacle_busy");
            if(entity!=null && !(entity instanceof SacrificialBowlBlockEntity)
                    && !(entity instanceof net.minecraft.world.level.block.entity.SkullBlockEntity)
                    && !(entity instanceof net.minecraft.world.level.block.entity.BeaconBlockEntity)
                    && !(entity instanceof net.minecraft.world.level.block.entity.EnchantingTableBlockEntity)) return fail(player,"pentacle_busy");
        }
        var refunds=new ArrayList<ItemStack>();
        for(var pos:old) {
            var state=level.getBlockState(pos);
            if(state.getBlock().asItem()==net.minecraft.world.item.Items.AIR) continue; // Glyphs never refund chalk.
            // Dismantling returns the building material itself (e.g. amethyst clusters,
            // not their normal mining shards). Keep native player-head profiles.
            if (level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.SkullBlockEntity)
                refunds.addAll(Block.getDrops(state,level,pos,level.getBlockEntity(pos),player,ItemStack.EMPTY));
            else refunds.add(new ItemStack(state.getBlock().asItem(),PentacleBlueprint.units(state)));
        }
        var snapshots=new ArrayList<BlockSnapshot>();
        for(var pos:touched) snapshots.add(BlockSnapshot.create(level.dimension(),level,pos));
        boolean committed=false;
        try {
            for(var pos:old) level.setBlock(pos,Blocks.AIR.defaultBlockState(),FLAGS);
            for(var entry:next.entrySet()) if(!level.setBlock(entry.getKey(),entry.getValue(),FLAGS)) return fail(player,"pentacle_blocked");
            for(var entry:next.entrySet()) if(!entry.getValue().canSurvive(level,entry.getKey())) return fail(player,"pentacle_ground");
            if(!blueprint.multiblock().validate(level,anchor,rotation)) return fail(player,"pentacle_blocked");
            for(var snapshot:snapshots) if(EventHooks.onBlockPlace(player,snapshot,context.getClickedFace())) return fail(player,"pentacle_blocked");
            committed=true;
        } finally {
            if(!committed) for(int i=snapshots.size()-1;i>=0;i--) snapshots.get(i).restore(FLAGS);
        }
        if(!player.isCreative()) pack.shrink(1);
        for(var stack:refunds) if(!player.getInventory().add(stack)) player.drop(stack,false);
        touched.forEach(pos->level.updateNeighborsAt(pos,level.getBlockState(pos).getBlock()));
        level.playSound(null,anchor,net.minecraft.sounds.SoundEvents.ENCHANTMENT_TABLE_USE,net.minecraft.sounds.SoundSource.PLAYERS,0.8F,1.2F);
        player.displayClientMessage(Component.translatable("message.recursivecraft.pentacle_placed"),true);
        return InteractionResult.CONSUME;
    }
    private static InteractionResult fail(ServerPlayer player,String message) {
        player.displayClientMessage(Component.translatable("message.recursivecraft."+message),true);
        return InteractionResult.FAIL;
    }
}
