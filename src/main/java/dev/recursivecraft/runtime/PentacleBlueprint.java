package dev.recursivecraft.runtime;

import com.klikli_dev.modonomicon.api.ModonomiconAPI;
import com.klikli_dev.modonomicon.api.multiblock.Multiblock;
import com.klikli_dev.modonomicon.api.multiblock.StateMatcher;
import com.klikli_dev.modonomicon.multiblock.matcher.AnyMatcher;
import com.klikli_dev.modonomicon.multiblock.matcher.DisplayOnlyMatcher;
import com.klikli_dev.occultism.common.item.tool.ChalkItem;
import com.klikli_dev.occultism.registry.OccultismBlocks;
import dev.recursivecraft.content.PentaclePackageRecipe;
import dev.recursivecraft.planner.RecipeSpec;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Uses the same matchers and coordinates as Occultism's native pentacle preview. */
public record PentacleBlueprint(Multiblock multiblock, List<Group> groups, List<Cell> cells) {
    private static final Map<Multiblock, Map<Integer, PentacleBlueprint>> CACHE = new WeakHashMap<>();
    public record Choice(Item item, BlockState state) {}
    public record Group(List<Choice> choices, int count, boolean chalk) {
        public List<CraftResource> alternatives() {
            return choices.stream().map(c -> CraftResource.item(c.item().getDefaultInstance())).distinct().toList();
        }
        public Choice choice(Item item) { return choices.stream().filter(c -> c.item() == item).findFirst().orElse(null); }
    }
    public record Cell(BlockPos offset, int group) {}
    public static synchronized PentacleBlueprint get(PentaclePackageRecipe recipe) {
        var multi = ModonomiconAPI.get().getMultiblock(recipe.pentacle());
        if (multi == null) throw new IllegalArgumentException("Unknown pentacle " + recipe.pentacle());
        return CACHE.computeIfAbsent(multi, ignored -> new HashMap<>())
                .computeIfAbsent(recipe.bowls(), ignored -> build(multi, recipe.bowls()));
    }
    private static PentacleBlueprint build(Multiblock multi, int bowls) {
        var cells = new ArrayList<Cell>();
        var groups = new ArrayList<Group>();
        var matchers = new LinkedHashMap<StateMatcher, List<BlockPos>>();
        var reserved = new HashSet<BlockPos>();
        // DenseMultiblock.simulate does not access the level; it enumerates native matchers.
        for (var entry : multi.simulate(null, BlockPos.ZERO, Rotation.NONE, false, false).getSecond()) {
            var matcher = entry.getStateMatcher();
            if (!matcher.getType().equals(AnyMatcher.TYPE)) reserved.add(entry.getWorldPosition());
            if (matcher.getType().equals(AnyMatcher.TYPE) || matcher.getType().equals(DisplayOnlyMatcher.TYPE)) continue;
            if (matcher.getDisplayedState(0).isAir()) continue;
            matchers.computeIfAbsent(matcher, ignored -> new ArrayList<>()).add(entry.getWorldPosition());
        }
        for (var entry : matchers.entrySet()) {
            var matcher = entry.getKey();
            BlockState display = matcher.getDisplayedState(0);
            var choices = new ArrayList<Choice>();
            for (var item : BuiltInRegistries.ITEM) {
                if (item instanceof ChalkItem chalk) {
                    var state = chalk.getGlyphBlock().withPropertiesOf(display);
                    if (matcher.getStatePredicate().test(multi, entry.getValue().getFirst(), state)) choices.add(new Choice(item, state));
                }
            }
            boolean chalk = !choices.isEmpty();
            if (!chalk) for (var block : BuiltInRegistries.BLOCK) {
                if (block.asItem() == Items.AIR) continue;
                var state = block.withPropertiesOf(display);
                if (matcher.getStatePredicate().test(multi, entry.getValue().getFirst(), state)) choices.add(new Choice(block.asItem(), state));
            }
            choices.sort(Comparator.comparingInt((Choice c) -> c.state().getBlock() == display.getBlock() ? 0 : 1)
                    .thenComparing(c -> BuiltInRegistries.ITEM.getKey(c.item()).toString()));
            if (choices.isEmpty()) throw new IllegalArgumentException("Unsupported pentacle material " + display);
            int index = groups.size();
            int amount = chalk ? 1 : entry.getValue().size() * units(choices.getFirst().state());
            groups.add(new Group(List.copyOf(choices), amount, chalk));
            entry.getValue().forEach(pos -> cells.add(new Cell(pos.immutable(), index)));
        }
        int radius = Math.min(8, Math.max(multi.getSize().getX(), multi.getSize().getZ()) / 2 + 1);
        var free = PentacleBowlLayout.positions(reserved, radius, bowls);
        if (bowls > 0) {
            int index = groups.size();
            groups.add(new Group(List.of(new Choice(OccultismBlocks.SACRIFICIAL_BOWL.asItem(),
                    OccultismBlocks.SACRIFICIAL_BOWL.get().defaultBlockState())), bowls, false));
            free.stream().limit(bowls).forEach(pos -> cells.add(new Cell(pos, index)));
        }
        return new PentacleBlueprint(multi, List.copyOf(groups), List.copyOf(cells));
    }
    public static int units(BlockState state) {
        return state.hasProperty(BlockStateProperties.CANDLES) ? state.getValue(BlockStateProperties.CANDLES) : 1;
    }
    public RecipeSpec<CraftResource> spec(String recipeId, ItemStack output) {
        return new RecipeSpec<>(recipeId, CraftResource.item(output), 1, groups.stream()
                .map(group -> new RecipeSpec.IngredientSpec<>(group.alternatives(), group.count(),
                        group.chalk() ? Long.MAX_VALUE : 1)).toList());
    }
    public static boolean isChalk(CraftResource resource) {
        return resource.kind() == CraftResource.Kind.ITEM && BuiltInRegistries.ITEM.get(resource.id()) instanceof ChalkItem;
    }
}
