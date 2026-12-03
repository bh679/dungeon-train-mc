package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.world.AutosaveStats;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Marks the periodic autosave: the one {@code saveEverything} call in {@code MinecraftServer.tickServer},
 * made when the autosave countdown runs out. The pause save ({@code IntegratedServer.tickServer}),
 * {@code /save-all} and Save and Quit call {@code saveEverything} elsewhere and are not marked, so
 * {@link AutosaveStats} reports the autosave alone.
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerAutosaveFlagMixin {

    @WrapOperation(require = 0, method = "tickServer", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/MinecraftServer;saveEverything(ZZZ)Z"))
    private boolean dungeontrain$markAutosave(MinecraftServer server, boolean suppressLog, boolean flush,
                                              boolean forced, Operation<Boolean> original) {
        AutosaveStats.setInAutosave(true);
        long start = System.nanoTime();
        try {
            return original.call(server, suppressLog, flush, forced);
        } finally {
            AutosaveStats.setInAutosave(false);
            AutosaveStats.noteAutosave((System.nanoTime() - start) / 1_000_000L);
        }
    }
}
