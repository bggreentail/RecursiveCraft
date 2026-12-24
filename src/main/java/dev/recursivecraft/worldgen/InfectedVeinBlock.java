package dev.recursivecraft.worldgen;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.MultifaceSpreader;
import net.minecraft.world.level.block.state.BlockBehaviour;
/** Decorative attachment only; no sculk catalyst, XP conversion or autonomous infection. */
public final class InfectedVeinBlock extends MultifaceBlock {
    public static final MapCodec<InfectedVeinBlock> CODEC=simpleCodec(InfectedVeinBlock::new);
    private final MultifaceSpreader spreader=new MultifaceSpreader(this);
    public InfectedVeinBlock(BlockBehaviour.Properties properties){super(properties);}
    @Override protected MapCodec<InfectedVeinBlock> codec(){return CODEC;}
    @Override public MultifaceSpreader getSpreader(){return spreader;}
}
