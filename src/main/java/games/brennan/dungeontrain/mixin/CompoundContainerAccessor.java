package games.brennan.dungeontrain.mixin;

import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The two halves of a double chest ({@code world/ScreenBlocks}). */
@Mixin(CompoundContainer.class)
public interface CompoundContainerAccessor {

    @Accessor("container1")
    Container dungeontrain$first();

    @Accessor("container2")
    Container dungeontrain$second();
}
