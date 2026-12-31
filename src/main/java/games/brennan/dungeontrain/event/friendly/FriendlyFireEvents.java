package games.brennan.dungeontrain.event.friendly;

import games.brennan.dungeonperks.perks.Perks;
import games.brennan.dungeonperks.perks.effects.warlock.ConvertMobEvents;
import games.brennan.dungeonperks.perks.effects.warlock.WarlockPerks;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ThrownEnderpearl;
import net.minecraft.world.entity.projectile.ThrownPotion;
import net.minecraft.world.phys.EntityHitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/**
 * Where {@link FriendlyFire} is applied. Everything runs first in line ({@code HIGHEST}), so a blocked
 * hit never reaches a perk, a kill credit or a pacifist check, here or in Dungeon Perks.
 *
 * <p>Refusing the damage is not enough on its own: vanilla pushes, burns and slows apart from it. So a
 * swing never starts, an arrow or a throw flies on past, a blast leaves friends out, and a harmful
 * potion doesn't take. Sword sweeps, {@code canHarmPlayer} and a ravager's roar are mixins
 * ({@code PlayerSweepFriendMixin}, {@code ServerPlayerFriendlyFireMixin}, {@code RavagerRoarFriendMixin}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class FriendlyFireEvents {

    private static final String KEY_WONT_TURN = "gui.dungeontrain.warlock.convert.immune";

    private FriendlyFireEvents() {}

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onAttack(AttackEntityEvent event) {
        if (FriendlyFire.isBlocked(event.getEntity(), event.getTarget())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        Entity attacker = event.getSource().getEntity();
        if (attacker == null) attacker = event.getSource().getDirectEntity();
        if (FriendlyFire.isBlocked(attacker, event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onProjectile(ProjectileImpactEvent event) {
        if (!(event.getRayTraceResult() instanceof EntityHitResult hit) || mayTouchFriends(event.getProjectile())) return;
        if (FriendlyFire.isBlocked(event.getProjectile(), hit.getEntity())) event.setCanceled(true);
    }

    /** Potions can heal, a pearl does no harm, and a fishing rod can save a friend who is falling. */
    private static boolean mayTouchFriends(Projectile projectile) {
        return projectile instanceof ThrownPotion || projectile instanceof ThrownEnderpearl || projectile instanceof FishingHook;
    }

    /** Left out of the blast altogether: its push and its wither come apart from its damage. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onExplosion(ExplosionEvent.Detonate event) {
        Entity source = event.getExplosion().getDirectSourceEntity();
        if (source == null) return;
        event.getAffectedEntities().removeIf(reached -> FriendlyFire.isBlocked(source, reached));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEffect(MobEffectEvent.Applicable event) {
        if (event.getEffectInstance().getEffect().value().getCategory() != MobEffectCategory.HARMFUL) return;
        if (FriendlyFire.isBlocked(event.getEffectSource(), event.getEntity())) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onChangeTarget(LivingChangeTargetEvent event) {
        if (FriendlyFire.isBlocked(event.getEntity(), event.getNewAboutToBeSetTarget())) event.setCanceled(true);
    }

    /** A friend's converted mob can't be converted again: Convert Mob is a sneaking, empty-handed click. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onConvertAttempt(PlayerInteractEvent.EntityInteract event) {
        Player player = event.getEntity();
        Entity target = event.getTarget();
        if (event.getHand() != InteractionHand.MAIN_HAND || !player.isShiftKeyDown() || !player.getMainHandItem().isEmpty()) return;
        if (!ConvertMobEvents.isConverted(target) || !FriendlyFire.isBlocked(player, target)) return;
        if (Perks.rank(player, WarlockPerks.CONVERT_MOB) <= 0) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        player.displayClientMessage(Component.translatable(KEY_WONT_TURN, target.getDisplayName()), true);
    }
}
