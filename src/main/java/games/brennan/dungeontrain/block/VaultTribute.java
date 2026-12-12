package games.brennan.dungeontrain.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import org.joml.Vector3f;

/**
 * The tribute vault: a fourth vault type, which pays out of the opener's own Tribute Chest
 * ({@code tribute.TributeVaultPayout}) rather than a loot pool. It is the vanilla vault with one more
 * block-state property, {@link #TRIBUTE}, added by {@code mixin.VaultBlockMixin} beside
 * {@link VaultGreen#GREEN}; its look comes from DT's override of vanilla's vault blockstate.
 *
 * <p>Read through {@link #isTribute} / {@link #withTribute}, which leave a state without the property
 * alone: unit tests run vanilla blocks unmixed.</p>
 */
public final class VaultTribute {

    public static final BooleanProperty TRIBUTE = BooleanProperty.create("tribute");

    /** The tribute vault's flame: gold. */
    public static final ParticleOptions FLAME = new DustParticleOptions(new Vector3f(0.95f, 0.75f, 0.2f), 1.0f);

    private VaultTribute() {}

    public static boolean isTribute(BlockState state) {
        return state.hasProperty(TRIBUTE) && state.getValue(TRIBUTE);
    }

    public static boolean isTributeAt(BlockGetter level, BlockPos pos) {
        return isTribute(level.getBlockState(pos));
    }

    /** {@code state} with {@link #TRIBUTE} set to {@code tribute}, or unchanged when it has no such property. */
    public static BlockState withTribute(BlockState state, boolean tribute) {
        return state.hasProperty(TRIBUTE) ? state.setValue(TRIBUTE, tribute) : state;
    }
}
