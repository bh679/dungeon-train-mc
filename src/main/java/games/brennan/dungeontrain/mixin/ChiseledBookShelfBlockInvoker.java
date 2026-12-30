package games.brennan.dungeontrain.mixin;

import net.minecraft.world.level.block.ChiseledBookShelfBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.OptionalInt;

/** Which slot of a chiseled bookshelf a hit lands on. */
@Mixin(ChiseledBookShelfBlock.class)
public interface ChiseledBookShelfBlockInvoker {

    @Invoker("getHitSlot")
    OptionalInt dungeontrain$hitSlot(BlockHitResult hit, BlockState state);
}
