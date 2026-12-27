package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.worldgen.NetherSpongeDrying;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.WetSpongeBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Wet sponges dry in the Nether band's core ({@link NetherSpongeDrying}), on the ground and on the train.
 *
 * <p>{@code onPlace} dries one the moment it appears there: placed, pushed, or just soaked. Vanilla only
 * ever checks then, because nothing rides into its Nether; a carriage does, so wet sponges also take
 * random ticks and the ones on board dry a while after the train enters.</p>
 */
@Mixin(WetSpongeBlock.class)
public abstract class WetSpongeBlockMixin extends Block {

    private WetSpongeBlockMixin(Properties properties) {
        super(properties);
    }

    @Inject(method = "onPlace", at = @At("TAIL"))
    private void dungeontrain$dryWhenPlacedInNether(BlockState state, Level level, BlockPos pos, BlockState oldState,
                                                    boolean isMoving, CallbackInfo ci) {
        if (level.dimensionType().ultraWarm()) return;   // the real Nether: vanilla has just dried it
        if (level instanceof ServerLevel server) NetherSpongeDrying.dryIfInNether(server, pos);
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return true;
    }

    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        NetherSpongeDrying.dryIfInNether(level, pos);
    }
}
