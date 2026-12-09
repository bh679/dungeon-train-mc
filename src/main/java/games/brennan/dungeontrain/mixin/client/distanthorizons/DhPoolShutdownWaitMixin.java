package games.brennan.dungeontrain.mixin.client.distanthorizons;

import games.brennan.dungeontrain.client.DistantHorizonsShutdownWait;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Stops Distant Horizons freezing the game for 5 s when a world is left. Its pool shutdown waits on
 * the render thread for workers that are themselves waiting on the render thread; the wait is handed
 * to {@link DistantHorizonsShutdownWait}, which ends it once that is what it sees.
 *
 * <p>DH's types are not on DT's compile classpath, so they appear only in the target descriptor;
 * {@code PriorityTaskPicker$Executor} extends {@code AbstractExecutorService} in both the 2.x and 3.x
 * lines, hence the coerced {@link ExecutorService}. {@code require = 0}: if a DH update moves the
 * call, DH runs as shipped. {@code DistantHorizonsMixinPlugin} only applies this when DH is installed
 * and its jar has the target class, and logs when it does.</p>
 */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.core.util.threading.PriorityTaskPicker", remap = false)
public abstract class DhPoolShutdownWaitMixin {

    @Redirect(method = "shutdownNow",
        at = @At(value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/util/threading/PriorityTaskPicker$Executor;awaitTermination(JLjava/util/concurrent/TimeUnit;)Z"),
        require = 0, remap = false)
    private boolean dungeontrain$waitWhileWorkersCanFinish(@Coerce ExecutorService executor, long timeout, TimeUnit unit)
            throws InterruptedException {
        return DistantHorizonsShutdownWait.await(executor, timeout, unit);
    }
}
