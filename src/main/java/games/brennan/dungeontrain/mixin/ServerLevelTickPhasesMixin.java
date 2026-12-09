package games.brennan.dungeontrain.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.perf.EntityTickSplit;
import games.brennan.dungeontrain.perf.TickPhaseClock;
import games.brennan.dungeontrain.perf.TickPhaseClock.Phase;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

/**
 * Phase markers for {@link TickPhaseClock} inside {@code ServerLevel.tick}: the {@code [mspt]}
 * fields {@code entMs=}, {@code beMs=}, {@code chunkMs=} and the {@code [mspt.phases]} split.
 *
 * <p>Pure observation. Each probe sits at a profiler label vanilla already has
 * ({@code tickPending}, {@code raid}, {@code chunkSource}, {@code blockEvents}, {@code entities},
 * {@code entityManagement}) or at the {@code tickBlockEntities} call, and only tells the clock which
 * phase starts there; nothing is cancelled or changed. The one wrap, around
 * {@code guardEntityTick} in the entity loop's lambda, always calls the original and hands
 * {@link EntityTickSplit} what that entity cost.</p>
 *
 * <p>{@code require = 0} throughout: a probe another mod displaces leaves its time in the
 * neighbouring phase instead of stopping the game from starting. This is diagnostics, never worth
 * a crash. All targets bytecode-verified against NeoForge 21.1.228.</p>
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelTickPhasesMixin {

    private static final String PUSH = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V";

    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private void dungeonTrain$phaseWorld(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.WORLD);
    }

    @Inject(method = "tick", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=tickPending"))
    private void dungeonTrain$phasePending(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.PENDING);
    }

    @Inject(method = "tick", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=raid"))
    private void dungeonTrain$phaseRaid(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.WORLD);
    }

    @Inject(method = "tick", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=chunkSource"))
    private void dungeonTrain$phaseChunks(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.CHUNK_TICKETS);
    }

    @Inject(method = "tick", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=blockEvents"))
    private void dungeonTrain$phaseBlockEvents(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.BLOCK_EVENTS);
    }

    @Inject(method = "tick", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V", args = "ldc=entities"))
    private void dungeonTrain$phaseEntities(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.ENTITIES);
        ServerLevel self = (ServerLevel) (Object) this;
        EntityTickSplit.begin(self, self.getGameTime());
    }

    @Inject(method = "tick", require = 0,
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;tickBlockEntities()V"))
    private void dungeonTrain$phaseBlockEntities(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.BLOCK_ENTITIES);
    }

    @Inject(method = "tick", require = 0,
        at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V", args = "ldc=entityManagement"))
    private void dungeonTrain$phaseEntityManagement(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.ENTITY_MGMT);
    }

    @Inject(method = "tick", at = @At("RETURN"), require = 0)
    private void dungeonTrain$phaseAfterLevel(CallbackInfo ci) {
        TickPhaseClock.mark(Phase.EV_POST);
    }

    /** The entity loop's lambda ({@code lambda$tick$2}); matched by wildcard so a renumbering cannot break it. */
    @WrapOperation(method = "*", require = 0,
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;guardEntityTick(Ljava/util/function/Consumer;Lnet/minecraft/world/entity/Entity;)V"))
    private void dungeonTrain$timeEntityTick(ServerLevel level, Consumer<Entity> ticker, Entity entity,
                                             Operation<Void> original) {
        if (!TickPhaseClock.ENABLED) {
            original.call(level, ticker, entity);
            return;
        }
        long before = TickPhaseClock.entityNanosNow();
        original.call(level, ticker, entity);
        EntityTickSplit.record(entity.getType(), entity instanceof Player,
            entity.getX(), entity.getY(), entity.getZ(), TickPhaseClock.entityNanosNow() - before);
    }
}
