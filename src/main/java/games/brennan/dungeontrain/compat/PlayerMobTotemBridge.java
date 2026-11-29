package games.brennan.dungeontrain.compat;

import games.brennan.dungeontotems.api.DungeonTotemsApi;
import games.brennan.dungeontrain.event.PlayerJoinEvents;
import games.brennan.dungeontrain.portal.PortalCarriageSelection;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import games.brennan.playermob.compat.PlayerMobTotemHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * Player mobs use Dungeon Totems. Dungeon Totems saves and curses a player mob that holds one
 * ({@code #dungeontotems:uses_totems}); this tells PlayerMob which totem to hold
 * ({@link PlayerMobTotemTiers}, through {@link PlayerMobTotemHooks}), when it may hold the Totem of
 * Breathlessness, and passes the mob's gifts, opened chests and meals to Dungeon Totems' rules. A
 * Void Totem lands a player mob on the train's nearest front pad, as it does a player.
 *
 * <p>A mob keeps the rule of the totem it holds (or the curse it was left with): on the Melon Diet it
 * eats only melon, under Restraint it leaves chests alone, under the Vow of Peace it drops its target
 * and takes no new one. Rage and Lonely's timers it can't plan for.</p>
 *
 * <p>Breathlessness drains air even on land while held, so a mob holds it only while it has air: once
 * the bar runs out it puts it away, and takes it up again only at full air.</p>
 *
 * <p>Hard references to both mods live here; the caller ({@code DungeonTrain.commonSetup}) gates on
 * both being loaded and catches {@link Throwable}, so an older build of either degrades to "player mobs
 * only use the Totem of Undying".</p>
 */
public final class PlayerMobTotemBridge {

    private PlayerMobTotemBridge() {}

    public static void install() {
        PlayerMobTotemHooks.installRank(PlayerMobTotemBridge::rank);
        PlayerMobTotemHooks.installHoldRule(PlayerMobTotemBridge::mayHold);
        PlayerMobTotemHooks.installObserver(new PlayerMobTotemHooks.TotemObserver() {
            @Override
            public void onGave(LivingEntity mob, LivingEntity recipient) {
                DungeonTotemsApi.gave(mob);
            }

            @Override
            public void onOpenedContainer(LivingEntity mob, BlockPos pos) {
                DungeonTotemsApi.openedContainer(mob);
            }

            @Override
            public void onAte(LivingEntity mob, ItemStack food) {
                DungeonTotemsApi.ate(mob, food);
            }
        });
        PlayerMobTotemHooks.installRuleKeeper(new PlayerMobTotemHooks.RuleKeeper() {
            @Override
            public boolean mayEat(LivingEntity mob, ItemStack food) {
                return !DungeonTotemsApi.forbidsEating(mob, food);
            }

            @Override
            public boolean mayOpenContainers(LivingEntity mob) {
                return !DungeonTotemsApi.forbidsOpeningContainers(mob);
            }

            @Override
            public boolean mayHurt(LivingEntity mob) {
                return !DungeonTotemsApi.forbidsHurting(mob);
            }
        });
        DungeonTotemsApi.setMobRescueTarget(PlayerMobTotemBridge::deckSpot);
    }

    static int rank(ItemStack stack) {
        return PlayerMobTotemTiers.tierOf(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
    }

    static boolean mayHold(LivingEntity mob, ItemStack totem, boolean held) {
        if (!PlayerMobTotemTiers.BREATHLESSNESS.equals(BuiltInRegistries.ITEM.getKey(totem.getItem()).toString())) {
            return true;
        }
        return breathlessMayHold(mob.getAirSupply(), mob.getMaxAirSupply(), held);
    }

    /** Held: keep it while there is air left. Not held: take it up only at full air. */
    static boolean breathlessMayHold(int air, int maxAir, boolean held) {
        return held ? air > 0 : air >= maxAir;
    }

    /** The front pad nearest the mob, as {@code DungeonTotemsBridge} lands a player; empty off the train. */
    private static Optional<Vec3> deckSpot(LivingEntity mob) {
        if (!(mob.level() instanceof ServerLevel level)) return Optional.empty();
        DungeonTrainWorldData data = DungeonTrainWorldData.get(level.getServer().overworld());
        PlayerJoinEvents.FlatbedTarget deck = PlayerJoinEvents.findNearestFrontPadTarget(
            level, data, mob.getX(), pIdx -> PortalCarriageSelection.isPortalGroup(level, pIdx));
        return deck == null ? Optional.empty() : Optional.of(new Vec3(deck.x(), deck.y(), deck.z()));
    }
}
