package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.ship.sable.TracksideColliderFilter;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Uploads the world blocks that touch the train's sides to Rapier as empty cells — see
 * {@link TracksideColliderFilter} for why and for what still sees those blocks.
 *
 * <p>Hooks the native boundary itself, the only two ways a world block's collider is written:
 * {@code Rapier3D.addChunk} (a whole section, from {@code handleChunkSectionAddition}) and
 * {@code Rapier3D.changeBlock} (one cell, from {@code handleBlockChange}: the six neighbours in a loop,
 * then the changed cell).</p>
 *
 * <p>String target + {@code remap = false}: {@code RapierPhysicsPipeline} ships in Sable's jar-in-jar,
 * as with {@link RapierPipelineFreezeMixin}. Bytecode-verified against
 * {@code sable_rapier-1.21.1-2.0.6}: one {@code addChunk(JIII[IZI)V} call, whose {@code Z} is true for
 * world sections and false for plots, and two {@code changeBlock(JIIII)V} calls. <b>Re-verify on any
 * {@code sable_version} bump.</b></p>
 */
@Mixin(targets = "dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline", remap = false)
public abstract class RapierPipelineTracksideFilterMixin {

    @Shadow
    @Final
    private ServerLevel level;

    @ModifyArg(
            method = "handleChunkSectionAddition",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/physics/impl/rapier/Rapier3D;addChunk(JIII[IZI)V"
            ),
            index = 4,
            require = 1
    )
    private int[] dungeontrain$emptyTracksideSection(long scene, int x, int y, int z, int[] cells,
                                                     boolean global, int bodyId) {
        return global ? TracksideColliderFilter.filterSection(level, y, z, cells) : cells;
    }

    @ModifyArg(
            method = "handleBlockChange",
            at = @At(
                    value = "INVOKE",
                    target = "Ldev/ryanhcode/sable/physics/impl/rapier/Rapier3D;changeBlock(JIIII)V"
            ),
            index = 4,
            require = 2
    )
    private int dungeontrain$emptyTracksideCell(long scene, int x, int y, int z, int packed) {
        return TracksideColliderFilter.filterCell(level, y, z, packed);
    }
}
