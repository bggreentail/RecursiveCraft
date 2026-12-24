package dev.recursivecraft.worldgen;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.*;
public final class InfectedCaveVines {
    private InfectedCaveVines() {}
    public static final class Head extends CaveVinesBlock {
        public static final MapCodec<CaveVinesBlock> CODEC=simpleCodec(Head::new);
        public Head(Properties p){super(p);}
        @Override public MapCodec<CaveVinesBlock> codec(){return CODEC;}
        @Override protected Block getBodyBlock(){return InfectedIsland.VINES_BODY.get();}
    }
    public static final class Body extends CaveVinesPlantBlock {
        public static final MapCodec<CaveVinesPlantBlock> CODEC=simpleCodec(Body::new);
        public Body(Properties p){super(p);}
        @Override public MapCodec<CaveVinesPlantBlock> codec(){return CODEC;}
        @Override protected GrowingPlantHeadBlock getHeadBlock(){return InfectedIsland.VINES.get();}
    }
}
