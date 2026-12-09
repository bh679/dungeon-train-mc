package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.perf.TickPhaseClock;
import games.brennan.dungeontrain.perf.TickPhaseClock.Phase;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/**
 * Starts and stops {@link TickPhaseClock} around each server tick and marks the server-side phases:
 * the level tick events of every mod ({@code evMs=}), connections, the player list and the autosave.
 *
 * <p>The clock runs from the head of {@code tickServer} to the {@code tallying} label, the same span
 * vanilla's tick-time ring measures, so the phases can be summed against {@code tickMs=}. The two
 * wraps around NeoForge's {@code fireLevelTickPre}/{@code fireLevelTickPost} say which level the
 * time between them belongs to and always call the original.</p>
 *
 * <p>Pure observation, {@code require = 0}; targets bytecode-verified against NeoForge 21.1.228.</p>
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerTickPhasesMixin {

    private static final String PUSH = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V";

    @Inject(method = "tickServer", at = @At("HEAD"), require = 0)
    private void dungeonTrain$tickStart(CallbackInfo ci) {
        TickPhaseClock.tickStart();
    }

    @Inject(method = "tickServer", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V", args = "ldc=save"))
    private void dungeonTrain$phaseSave(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.SAVE);
    }

    @Inject(method = "tickServer", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V", args = "ldc=tallying"))
    private void dungeonTrain$tickEnd(CallbackInfo ci) {
        TickPhaseClock.tickEnd();
    }

    @WrapOperation(method = "tickChildren", require = 0,
        at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/event/EventHooks;fireLevelTickPre(Lnet/minecraft/world/level/Level;Ljava/util/function/BooleanSupplier;)V"))
    private void dungeonTrain$enterLevel(Level level, BooleanSupplier hasTimeLeft, Operation<Void> original) {
        TickPhaseClock.enterLevel(level);
        original.call(level, hasTimeLeft);
    }

    @WrapOperation(method = "tickChildren", require = 0,
        at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/event/EventHooks;fireLevelTickPost(Lnet/minecraft/world/level/Level;Ljava/util/function/BooleanSupplier;)V"))
    private void dungeonTrain$exitLevel(Level level, BooleanSupplier hasTimeLeft, Operation<Void> original) {
        original.call(level, hasTimeLeft);
        TickPhaseClock.exitLevel();
    }

    @Inject(method = "tickChildren", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=connection"))
    private void dungeonTrain$phaseConnection(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.CONN);
    }

    @Inject(method = "tickChildren", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=players"))
    private void dungeonTrain$phasePlayers(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.PLAYERS);
    }

    @Inject(method = "tickChildren", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=server gui refresh"))
    private void dungeonTrain$phaseServerTail(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.SRV_OTHER);
    }
}
