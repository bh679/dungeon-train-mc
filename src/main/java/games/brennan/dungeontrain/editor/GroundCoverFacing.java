package games.brennan.dungeontrain.editor;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Set;

/**
 * Flat ground cover whose facing is rolled when its variant entry is on
 * {@link VariantRotation.Mode#RANDOM}: leaf litter, pink petals, wildflowers.
 *
 * <p>For every other block the default RANDOM keeps the captured facing
 * ({@link RotationApplier}); tens of thousands of shipped entries rely on that.
 * Ground cover has no "right way round", so a patch that all faces one way
 * reads as a repeated tile.</p>
 *
 * <p>Named by registry id: leaf litter and wildflowers come from VanillaBackport,
 * which registers them under {@code minecraft:}.</p>
 */
public final class GroundCoverFacing {

    private static final Set<ResourceLocation> IDS = Set.of(
        ResourceLocation.withDefaultNamespace("leaf_litter"),
        ResourceLocation.withDefaultNamespace("pink_petals"),
        ResourceLocation.withDefaultNamespace("wildflowers"));

    private GroundCoverFacing() {}

    /** True when {@code state} is ground cover whose facing a default RANDOM rotation rolls. */
    public static boolean rollsOnRandom(BlockState state) {
        return state != null && IDS.contains(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }
}
