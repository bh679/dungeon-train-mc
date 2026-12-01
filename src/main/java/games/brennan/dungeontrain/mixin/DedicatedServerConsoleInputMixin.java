package games.brennan.dungeontrain.mixin;

import games.brennan.dungeontrain.cheat.ServerCommandIntegrity;
import net.minecraft.server.dedicated.DedicatedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Marks the span in which the dedicated server runs lines typed at its console, so
 * {@link ServerCommandIntegrity#isServerSide} can tell the console apart from another mod
 * dispatching a command with the same plain server source. Server-only.
 */
@Mixin(DedicatedServer.class)
public abstract class DedicatedServerConsoleInputMixin {

    @Inject(method = "handleConsoleInputs", at = @At("HEAD"))
    private void dungeontrain$enterConsoleInput(CallbackInfo ci) {
        ServerCommandIntegrity.enterConsoleInput();
    }

    @Inject(method = "handleConsoleInputs", at = @At("RETURN"))
    private void dungeontrain$exitConsoleInput(CallbackInfo ci) {
        ServerCommandIntegrity.exitConsoleInput();
    }
}
