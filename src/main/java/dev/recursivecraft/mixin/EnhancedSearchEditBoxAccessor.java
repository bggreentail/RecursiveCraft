package dev.recursivecraft.mixin;

import java.util.function.BiFunction;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Preserve the host formatter while decorating only enhanced search operators. */
@Mixin(EditBox.class)
public interface EnhancedSearchEditBoxAccessor {
    @Accessor("formatter") BiFunction<String,Integer,FormattedCharSequence> recursivecraft$searchFormatter();
}
