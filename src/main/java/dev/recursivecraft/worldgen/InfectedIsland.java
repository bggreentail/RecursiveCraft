package dev.recursivecraft.worldgen;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.*;

/** Worldgen uses the vanilla mushroom continentalness and terrain, with its own registry biome. */
public final class InfectedIsland {
    public static final ResourceKey<Biome> BIOME = ResourceKey.create(Registries.BIOME, id("infected_mushroom_fields"));
    public static final ResourceKey<Biome> CAVE = ResourceKey.create(Registries.BIOME, id("infected_lush_caves"));
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("recursivecraft");
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("recursivecraft");
    public static final DeferredRegister<Feature<?>> FEATURES = DeferredRegister.create(Registries.FEATURE, "recursivecraft");
    public static final DeferredRegister<net.minecraft.world.level.levelgen.structure.StructureType<?>> STRUCTURES = DeferredRegister.create(Registries.STRUCTURE_TYPE,"recursivecraft");
    public static final DeferredRegister<net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType> PIECES=DeferredRegister.create(Registries.STRUCTURE_PIECE,"recursivecraft");
    public static final java.util.function.Supplier<net.minecraft.world.level.levelgen.structure.StructureType<InfectedGeodeStructure>> GEODE_TYPE=STRUCTURES.register("infected_moss_geode",()->()->InfectedGeodeStructure.CODEC);
    public static final java.util.function.Supplier<net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType> GEODE_PIECE=PIECES.register("infected_moss_geode",()->InfectedGeodePiece::new);
    public static final java.util.function.Supplier<net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType> METEORITE_PIECE=PIECES.register("infected_meteorite",()->InfectedMeteoritePiece::new);
    public static final java.util.function.Supplier<net.minecraft.world.level.levelgen.structure.StructureType<InfectedMeteoriteStructure>> METEORITE_TYPE = STRUCTURES.register("infected_meteorite",()->()->InfectedMeteoriteStructure.CODEC);
    public static final DeferredItem<Item> SAMPLE=ITEMS.registerSimpleItem("moss_fungal_sample");
    public static final DeferredItem<Item> STEW=ITEMS.register("infected_mushroom_stew",()->new Item(new Item.Properties().stacksTo(1).food(new net.minecraft.world.food.FoodProperties.Builder().nutrition(6).saturationModifier(.6F).usingConvertsTo(net.minecraft.world.item.Items.BOWL).build())));
    public static final DeferredBlock<InfectedMossBlock> MOSS=BLOCKS.register("infected_moss_block",()->new InfectedMossBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.MOSS_BLOCK)));
    public static final DeferredBlock<Block> GEODE_SHELL=BLOCKS.register("infected_geode_shell",()->new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.SMOOTH_BASALT)));
    public static final DeferredBlock<Block> GEODE_CALCITE=BLOCKS.register("infected_geode_calcite",()->new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.CALCITE)));
    public static final DeferredBlock<Block> GEODE_LINING=BLOCKS.register("infected_geode_lining",()->new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.CALCITE)));
    public static final DeferredBlock<CarpetBlock> CARPET=BLOCKS.register("infected_moss_carpet",()->new CarpetBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.MOSS_CARPET)));
    public static final DeferredBlock<HangingRootsBlock> ROOTS=BLOCKS.register("infected_hanging_roots",()->new HangingRootsBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.HANGING_ROOTS)));
    public static final DeferredBlock<SporeBlossomBlock> BLOSSOM=BLOCKS.register("infected_spore_blossom",()->new SporeBlossomBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.SPORE_BLOSSOM).lightLevel(s->6)));
    public static final DeferredBlock<InfectedCaveVines.Head> VINES=BLOCKS.register("infected_cave_vines",()->new InfectedCaveVines.Head(BlockBehaviour.Properties.ofFullCopy(Blocks.CAVE_VINES)));
    public static final DeferredBlock<InfectedCaveVines.Body> VINES_BODY=BLOCKS.register("infected_cave_vines_plant",()->new InfectedCaveVines.Body(BlockBehaviour.Properties.ofFullCopy(Blocks.CAVE_VINES_PLANT)));
    public static final DeferredBlock<HugeMushroomBlock> GREEN = BLOCKS.register("infected_red_mushroom_block", () -> new HugeMushroomBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.RED_MUSHROOM_BLOCK)));
    public static final DeferredBlock<HugeMushroomBlock> GOLD = BLOCKS.register("infected_brown_mushroom_block", () -> new HugeMushroomBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.BROWN_MUSHROOM_BLOCK)));
    public static final DeferredBlock<HugeMushroomBlock> STEM = BLOCKS.register("infected_mushroom_stem", () -> new HugeMushroomBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.MUSHROOM_STEM)));
    public static final DeferredBlock<MyceliumBlock> SOIL = BLOCKS.register("infected_mycelium", () -> new MyceliumBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.MYCELIUM)));
    public static final DeferredBlock<MyceliumBlock> SOIL_LIGHT = BLOCKS.register("infected_mycelium_light", () -> new MyceliumBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.MYCELIUM)));
    public static final DeferredBlock<MyceliumBlock> SOIL_MEDIUM = BLOCKS.register("infected_mycelium_medium", () -> new MyceliumBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.MYCELIUM)));
    public static final DeferredBlock<MyceliumBlock> SOIL_HEAVY = BLOCKS.register("infected_mycelium_heavy", () -> new MyceliumBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.MYCELIUM)));
    public static final DeferredBlock<MushroomBlock> GREEN_SMALL = BLOCKS.register("infected_red_mushroom", () -> new MushroomBlock(featureKey("infected_green_mushroom"), BlockBehaviour.Properties.ofFullCopy(Blocks.RED_MUSHROOM)));
    public static final DeferredBlock<MushroomBlock> GOLD_SMALL = BLOCKS.register("infected_brown_mushroom", () -> new MushroomBlock(featureKey("infected_gold_mushroom"), BlockBehaviour.Properties.ofFullCopy(Blocks.BROWN_MUSHROOM)));
    public static final DeferredBlock<InfectedVeinBlock> VEIN = BLOCKS.register("infected_sculk_vein", () -> new InfectedVeinBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.SCULK_VEIN)));
    static {
        for (var block : new DeferredBlock<?>[]{GREEN,GOLD,STEM,SOIL,SOIL_LIGHT,SOIL_MEDIUM,SOIL_HEAVY,GREEN_SMALL,GOLD_SMALL,VEIN,MOSS,CARPET,ROOTS,BLOSSOM,VINES,VINES_BODY,GEODE_SHELL,GEODE_CALCITE,GEODE_LINING})
            ITEMS.register(block.getId().getPath(), () -> new BlockItem(block.get(), new Item.Properties()));
        FEATURES.register("infected_surface", InfectedSurfaceFeature::new);
        FEATURES.register("infected_green_mushroom", () -> new InfectedMushroomFeature(false));
        FEATURES.register("infected_gold_mushroom", () -> new InfectedMushroomFeature(true));
        FEATURES.register("infected_vegetation", InfectedVegetationFeature::new);
        FEATURES.register("cave_mother_rock", CaveMotherRockFeature::new);
        FEATURES.register("infected_cave_ecology", InfectedCaveEcologyFeature::new);
    }
    private InfectedIsland() {}
    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("recursivecraft", path); }
    public static ResourceKey<ConfiguredFeature<?,?>> featureKey(String path) { return ResourceKey.create(Registries.CONFIGURED_FEATURE,id(path)); }
    public static void register(IEventBus bus) {
        BLOCKS.register(bus);ITEMS.register(bus);FEATURES.register(bus);STRUCTURES.register(bus);PIECES.register(bus);
        bus.addListener((net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent e)->{
            if(e.getTabKey().equals(net.minecraft.world.item.CreativeModeTabs.NATURAL_BLOCKS))
                ITEMS.getEntries().forEach(item->e.accept(item.get()));
        });
    }

    /** Smooth, seed-dependent 24-block patches, not a chunk checkerboard. */
    public static boolean infected(long seed,int x,int z) { return patch(seed,x,z) > -0.10; }
    public static Block soil(double strength) {
        if(strength<=0) return Blocks.MYCELIUM;
        if(strength<.25) return SOIL_LIGHT.get();
        if(strength<.55) return SOIL_MEDIUM.get();
        if(strength<.85) return SOIL_HEAVY.get();
        return SOIL.get();
    }
    public static boolean isInfectedSoil(net.minecraft.world.level.block.state.BlockState state) {
        return state.is(SOIL.get())||state.is(SOIL_LIGHT.get())||state.is(SOIL_MEDIUM.get())||state.is(SOIL_HEAVY.get());
    }
    public static double patch(long seed,int x,int z) {
        int gx=Math.floorDiv(x,24),gz=Math.floorDiv(z,24);
        double u=Math.floorMod(x,24)/24.0,v=Math.floorMod(z,24)/24.0;
        u=u*u*(3-2*u);v=v*v*(3-2*v);
        return (hash(seed,gx,gz)*(1-u)+hash(seed,gx+1,gz)*u)*(1-v)
                +(hash(seed,gx,gz+1)*(1-u)+hash(seed,gx+1,gz+1)*u)*v;
    }
    private static double hash(long seed,int x,int z) {
        long n=seed^((long)x*341873128712L)^((long)z*132897987541L);
        n=(n^(n>>>30))*0xbf58476d1ce4e5b9L;n=(n^(n>>>27))*0x94d049bb133111ebL;n^=n>>>31;
        return (n>>>11)*0x1.0p-53*2-1;
    }
}
