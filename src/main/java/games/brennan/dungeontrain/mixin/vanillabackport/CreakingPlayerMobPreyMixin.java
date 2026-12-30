package games.brennan.dungeontrain.mixin.vanillabackport;

import com.blackgear.vanillabackport.client.registries.ModSoundEvents;
import com.blackgear.vanillabackport.common.level.entities.mob.monster.creaking.Creaking;
import com.blackgear.vanillabackport.core.util.WorldUtilities;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import games.brennan.dungeontrain.compat.CreakingPrey;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.NearestVisibleLivingEntities;
import net.minecraft.world.level.gameevent.GameEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/**
 * Creakings hunt PlayerMobs as they hunt players. {@code Creaking.checkCanMove} only ever reads the
 * nearest <em>players</em>: with none around it switches the Creaking off each tick, and only a
 * player's look wakes it. Here a PlayerMob counts too ({@link CreakingPrey} decides):
 * <ul>
 *   <li>it stays awake while a PlayerMob it may attack is around (the two {@code deactivate()} calls);</li>
 *   <li>asleep, a PlayerMob looking at it from within 12 blocks wakes it, as a player's look does;</li>
 *   <li>awake with no target, it goes after the nearest PlayerMob it can see.</li>
 * </ul>
 * The chase and the hit are the Creaking's own: its fight activity works on any living target.
 *
 * <p>Not here: freezing an awake Creaking that a PlayerMob watches.</p>
 */
@Mixin(value = Creaking.class, remap = false)
public abstract class CreakingPlayerMobPreyMixin {

    @WrapOperation(method = "checkCanMove", at = @At(value = "INVOKE",
            target = "Lcom/blackgear/vanillabackport/common/level/entities/mob/monster/creaking/Creaking;deactivate()V"))
    private void dungeontrain$stayAwakeForPlayerMobs(Creaking creaking, Operation<Void> original) {
        List<PlayerMobEntity> mobs = dungeontrain$playerMobsNear(creaking);
        if (CreakingPrey.keepsAwake(dungeontrain$candidates(creaking, mobs))) return;
        original.call(creaking);
    }

    @Inject(method = "checkCanMove", at = @At("RETURN"), cancellable = true)
    private void dungeontrain$huntPlayerMobs(CallbackInfoReturnable<Boolean> cir) {
        Creaking creaking = (Creaking) (Object) this;
        List<PlayerMobEntity> mobs = dungeontrain$playerMobsNear(creaking);
        if (mobs.isEmpty()) return;
        List<CreakingPrey.Candidate> candidates = dungeontrain$candidates(creaking, mobs);
        Brain<Creaking> brain = creaking.getBrain();
        if (!creaking.isActive()) {
            int waker = CreakingPrey.wakes(candidates);
            // Asked whatever the answer so far: another check may already have said "stay still"
            // for this same look, and a Creaking a player just woke is no longer asleep.
            if (waker == CreakingPrey.NONE) return;
            // What Creaking.activate(Player) does, for a mob.
            brain.setMemory(MemoryModuleType.ATTACK_TARGET, mobs.get(waker));
            creaking.gameEvent(GameEvent.ENTITY_ACTION);
            creaking.playSound(ModSoundEvents.CREAKING_ACTIVATE.get());
            creaking.setIsActive(true);
            cir.setReturnValue(false);
            return;
        }
        if (brain.getMemory(MemoryModuleType.ATTACK_TARGET).isEmpty()) {
            int target = CreakingPrey.target(candidates);
            if (target != CreakingPrey.NONE) {
                brain.setMemory(MemoryModuleType.ATTACK_TARGET, mobs.get(target));
            }
        }
    }

    /** Living PlayerMobs the Creaking's own senses hold, nearest first. */
    @Unique
    private static List<PlayerMobEntity> dungeontrain$playerMobsNear(Creaking creaking) {
        List<LivingEntity> near = creaking.getBrain().getMemory(MemoryModuleType.NEAREST_LIVING_ENTITIES).orElse(List.of());
        List<PlayerMobEntity> mobs = new ArrayList<>();
        for (LivingEntity e : near) {
            if (e instanceof PlayerMobEntity mob && mob.isAlive()) mobs.add(mob);
        }
        return mobs;
    }

    @Unique
    private static List<CreakingPrey.Candidate> dungeontrain$candidates(Creaking creaking, List<PlayerMobEntity> mobs) {
        if (mobs.isEmpty()) return List.of();
        NearestVisibleLivingEntities visible = creaking.getBrain()
            .getMemory(MemoryModuleType.NEAREST_VISIBLE_LIVING_ENTITIES).orElse(NearestVisibleLivingEntities.empty());
        boolean asleep = !creaking.isActive();
        List<CreakingPrey.Candidate> out = new ArrayList<>(mobs.size());
        for (PlayerMobEntity mob : mobs) {
            boolean attackable = creaking.canAttack(mob) && !creaking.isAlliedTo(mob);
            double distSqr = mob.distanceToSqr(creaking);
            // The sight-line trace is only needed to wake it, and only from close enough to.
            boolean looking = asleep && attackable && distSqr < CreakingPrey.WAKE_RANGE_SQR
                && dungeontrain$looksAt(mob, creaking);
            out.add(new CreakingPrey.Candidate(attackable, looking, visible.contains(mob), distSqr));
        }
        return out;
    }

    /** The Creaking's own "is it looking at me" test, with the numbers it uses for players. */
    @Unique
    private static boolean dungeontrain$looksAt(LivingEntity looker, Creaking creaking) {
        // The watched one goes first, the watcher second.
        return WorldUtilities.EntityUtils.isLookingAtMe(creaking, looker, 0.5, false, true,
            creaking.getEyeY(), creaking.getY() + 0.5 * creaking.getScale(), (creaking.getEyeY() + creaking.getY()) / 2.0);
    }
}
