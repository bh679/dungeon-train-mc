package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.perf.ServerLoopHeartbeat;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells {@link ServerLoopHeartbeat} the server finished a pass of its main loop. {@code runServer}
 * calls {@code waitUntilNextTick} once per pass, whether the pass ticked the world or only found the
 * game paused.
 *
 * <p>Pure observation, {@code require = 0}: without it the stall watchdog falls back to the tick
 * count alone.</p>
 */
@Mixin(MinecraftServer.class)
public abstract class ServerLoopHeartbeatMixin {

    @Inject(method = "waitUntilNextTick", at = @At("RETURN"), require = 0)
    private void dungeontrain$loopEnd(CallbackInfo ci) {
        ServerLoopHeartbeat.onLoopEnd();
    }
}
