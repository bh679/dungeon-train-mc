package games.brennan.dungeontrain.ship.sable;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Where the client last said a server player stands, held for the length of the player's own
 * server tick. See {@link SubLevelPoseFit} for why the pose is judged there.
 */
public interface PoseAnchor {

    /** The position before this tick's server-side move, or null outside the player's tick. */
    @Nullable
    Vec3 dungeontrain$confirmedPosition();
}
