package dev.recursivecraft.runtime;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;

/**
 * Access to Just Dire Things goo blocks — the "gel" whose six faces each convert the adjacent block
 * into another block over time.
 *
 * <p>Everything JDT-specific lives in the nested {@code Loaded} class so this file can be referenced
 * (and its {@link #present()} short-circuit taken) without justdirethings installed.
 */
public final class JustDireGooCompat {
    /** Canonical family id: JDT's recipe <em>type</em>, which is what RecipeFamilies.of() reports. */
    public static final String SPREAD_FAMILY = "justdirethings:goospreadrecipe";
    /** Tag flavoured goo recipes. A separate recipe type in JDT driving the same goo block. */
    public static final String SPREAD_TAG_FAMILY = "justdirethings:goospreadrecipe_tag";
    /** Number of faces a single goo block can work on at once. */
    public static final int FACES = 6;

    private JustDireGooCompat() {
    }

    /**
     * JDT spells goo conversions three different ways: the recipe serialiser id (which is the JSON
     * {@code "type"}), the recipe <em>type</em> id, and the JEI category uid. Only the recipe type is
     * what the planner indexes, so every other spelling has to be folded onto it — otherwise a JEI
     * bound goo would carry a family no recipe ever matches.
     *
     * @return the canonical family, or {@code null} when the id is not goo related
     */
    public static String canonicalFamily(String id) {
        if (id == null) return null;
        return switch (id) {
            case "justdirethings:goospread",
                 "justdirethings:goo_spread_recipe",
                 "justdirethings:ore_to_resource" -> SPREAD_FAMILY;
            case "justdirethings:goospread_tag",
                 "justdirethings:goo_spread_recipe_tag" -> SPREAD_TAG_FAMILY;
            default -> null;
        };
    }

    /** Every family a bound goo block can serve. */
    public static java.util.Set<String> families() {
        return java.util.Set.of(SPREAD_FAMILY, SPREAD_TAG_FAMILY);
    }

    public static boolean present() {
        return ModList.get().isLoaded("justdirethings");
    }

    public static boolean isGoo(BlockState state) {
        return present() && Loaded.isGoo(state);
    }

    public static boolean isGoo(ServerLevel level, BlockPos position) {
        return present() && level.isLoaded(position) && Loaded.isGoo(level.getBlockState(position));
    }

    /** Tier of the goo at that position, or 0 when it is not goo. */
    public static int tier(ServerLevel level, BlockPos position) {
        return present() ? Loaded.tier(level, position) : 0;
    }

    /** A dead goo keeps running the faces it already started but never begins a new conversion. */
    public static boolean alive(BlockState state) {
        return present() && Loaded.alive(state);
    }

    /** Remaining ticks on that face, or {@code -1} when the face has no conversion running. */
    public static int remaining(ServerLevel level, BlockPos position, Direction face) {
        return present() ? Loaded.remaining(level, position, face) : -1;
    }

    /** Total ticks the current conversion on that face takes, or {@code -1} when idle. */
    public static int duration(ServerLevel level, BlockPos position, Direction face) {
        return present() ? Loaded.duration(level, position, face) : -1;
    }

    /** Whether JDT is configured to let goo die at all. When false a goo never exhausts. */
    public static boolean canDie() {
        return present() && Loaded.canDie();
    }

    public static double deathChance() {
        return present() ? Loaded.deathChance() : 0.0D;
    }

    /** True when the stack is the revival item JDT accepts for a goo of that tier. */
    public static boolean isRevivalItem(int tier, ItemStack stack) {
        return present() && !stack.isEmpty() && Loaded.isRevivalItem(tier, stack);
    }

    /** An ingredient matching every revival item for that tier, for pulling one out of an AE network. */
    public static net.minecraft.world.item.crafting.Ingredient revivalIngredient(int tier) {
        return present() ? Loaded.revivalIngredient(tier) : net.minecraft.world.item.crafting.Ingredient.EMPTY;
    }

    /**
     * Revives a dead goo exactly the way JDT's own interaction does. The caller owns consuming the
     * revival item; JDT consumes it in {@code useItemOn} and we mirror that.
     */
    public static boolean revive(ServerLevel level, BlockPos position) {
        if (!present() || !level.isLoaded(position)) return false;
        return Loaded.revive(level, position);
    }

    private static final class Loaded {
        static boolean isGoo(BlockState state) {
            return state.getBlock() instanceof com.direwolf20.justdirethings.common.blocks.gooblocks.GooBlock_Base;
        }

        static com.direwolf20.justdirethings.common.blockentities.basebe.GooBlockBE_Base goo(
                ServerLevel level, BlockPos position) {
            return level.getBlockEntity(position)
                    instanceof com.direwolf20.justdirethings.common.blockentities.basebe.GooBlockBE_Base block
                    ? block : null;
        }

        static int tier(ServerLevel level, BlockPos position) {
            var block = goo(level, position);
            return block == null ? 0 : block.getTier();
        }

        static boolean alive(BlockState state) {
            return state.getValue(com.direwolf20.justdirethings.common.blocks.gooblocks.GooBlock_Base.ALIVE);
        }

        static int remaining(ServerLevel level, BlockPos position, Direction face) {
            var block = goo(level, position);
            return block == null ? -1 : block.getRemainingTimeFor(face);
        }

        static int duration(ServerLevel level, BlockPos position, Direction face) {
            var block = goo(level, position);
            return block == null ? -1 : block.getCraftingDuration(face);
        }

        static boolean canDie() {
            return com.direwolf20.justdirethings.setup.Config.GOO_CAN_DIE.get();
        }

        static double deathChance() {
            return com.direwolf20.justdirethings.setup.Config.GOO_DEATH_CHANCE.get();
        }

        static boolean isRevivalItem(int tier, ItemStack stack) {
            return stack.is(revivalTag(tier));
        }

        static net.minecraft.world.item.crafting.Ingredient revivalIngredient(int tier) {
            return net.minecraft.world.item.crafting.Ingredient.of(revivalTag(tier));
        }

        static net.minecraft.tags.TagKey<net.minecraft.world.item.Item> revivalTag(int tier) {
            return switch (tier) {
                case 1 -> com.direwolf20.justdirethings.datagen.JustDireItemTags.GOO_REVIVE_TIER_1;
                case 2 -> com.direwolf20.justdirethings.datagen.JustDireItemTags.GOO_REVIVE_TIER_2;
                case 3 -> com.direwolf20.justdirethings.datagen.JustDireItemTags.GOO_REVIVE_TIER_3;
                case 4 -> com.direwolf20.justdirethings.datagen.JustDireItemTags.GOO_REVIVE_TIER_4;
                default -> throw new IllegalArgumentException("unknown goo tier " + tier);
            };
        }

        static boolean revive(ServerLevel level, BlockPos position) {
            BlockState state = level.getBlockState(position);
            if (isGoo(state) && !alive(state)) {
                level.setBlock(position, state.setValue(
                        com.direwolf20.justdirethings.common.blocks.gooblocks.GooBlock_Base.ALIVE, true), 3);
                level.playSound(null, position, net.minecraft.sounds.SoundEvents.SCULK_BLOCK_SPREAD,
                        net.minecraft.sounds.SoundSource.BLOCKS, 1.0F, 0.5F);
                return true;
            }
            return false;
        }
    }
}
