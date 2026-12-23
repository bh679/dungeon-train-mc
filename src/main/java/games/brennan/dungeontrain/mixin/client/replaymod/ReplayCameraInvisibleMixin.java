package games.brennan.dungeontrain.mixin.client.replaymod;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Keeps replays opening while Sable Ragdolls is installed (DT requires it).
 *
 * <p>Ragdolls asks every client-side player {@code isInvisible()} on each {@code getBoundingBox} call
 * ({@code EntityRagdollHiddenMixin.isHiddenRagdollSource}). Replay Mod's camera is a {@code LocalPlayer} whose
 * {@code isInvisible} asks the entity it is watching, and while the replay joins ({@code handleLogin} ->
 * {@code CameraEntity.resetPos}) it watches nothing yet, so it throws and the replay drops with a network
 * error. With nothing watched the camera counts as visible; once it watches someone the call runs unchanged.
 *
 * <p>{@code @Pseudo} + string target: DT neither compiles against Replay Mod nor needs it installed; gated by
 * {@link games.brennan.dungeontrain.mixin.ReplayModMixinPlugin}.
 */
@Pseudo
@Mixin(targets = "com.replaymod.replay.camera.CameraEntity", remap = false)
public abstract class ReplayCameraInvisibleMixin {

    @WrapMethod(method = "isInvisible()Z", remap = false)
    private boolean dungeontrain$visibleWhileWatchingNothing(Operation<Boolean> original) {
        try {
            return original.call();
        } catch (NullPointerException watchingNothingYet) {
            return false;
        }
    }
}
