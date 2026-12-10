package games.brennan.dungeontrain.perks.cooldown;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.Perks;
import games.brennan.dungeontrain.perks.effects.lover.LoverPerkIds;
import games.brennan.dungeontrain.perks.effects.lover.SaveAllyEffects;
import games.brennan.dungeontrain.perks.effects.tank.TankPerks;
import games.brennan.dungeontrain.perks.effects.tank.TankTotemPerk;
import games.brennan.dungeontrain.perks.effects.warlock.ConvertMobEvents;
import games.brennan.dungeontrain.perks.effects.warlock.TeleportCalls;
import games.brennan.dungeontrain.perks.effects.warlock.WarlockPerks;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.List;
import java.util.function.ToLongFunction;

/**
 * Shows each perk cooldown as a {@link games.brennan.dungeontrain.registry.effect.PerkCooldownEffect}
 * whose time left is the perk's own. The perk's saved ready time stays the only truth: once a second
 * (and straight after a cooldown starts, via {@link #sync}) the effect is put back, corrected or taken
 * off to match it, so milk, a totem pop or {@code /effect clear} can hide it for a second at most.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PerkCooldownEffects {

    static final int CHECK_INTERVAL_TICKS = 20;
    /** How far the effect's time may drift from the perk's before it is re-set. */
    static final int TOLERANCE_TICKS = 20;

    /** What a sync does to one effect. */
    enum Action { NONE, ADD, REPLACE, REMOVE }

    private record Entry(Holder<MobEffect> effect, String perkId, ToLongFunction<ServerPlayer> ticksLeft) {}

    private static final List<Entry> ENTRIES = List.of(
        new Entry(ModMobEffects.TOTEM_COOLDOWN, TankPerks.TOTEM, TankTotemPerk::ticksLeft),
        new Entry(ModMobEffects.SAVE_ALLY_COOLDOWN, LoverPerkIds.SAVE_ALLY, SaveAllyEffects::ticksLeft),
        new Entry(ModMobEffects.TELEPORT_COOLDOWN, WarlockPerks.TELEPORT_PLAYER, TeleportCalls::cooldownLeft),
        new Entry(ModMobEffects.CONVERT_COOLDOWN, WarlockPerks.CONVERT_MOB, ConvertMobEvents::cooldownLeft));

    private PerkCooldownEffects() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % CHECK_INTERVAL_TICKS != 0) return;
        sync(player);
    }

    /** Brings every cooldown effect on {@code player} in line with its perk's time left. */
    public static void sync(ServerPlayer player) {
        boolean alive = player.isAlive() && !player.isSpectator();
        for (Entry e : ENTRIES) {
            long left = alive && Perks.rank(player, e.perkId()) > 0 ? e.ticksLeft().applyAsLong(player) : 0;
            MobEffectInstance current = player.getEffect(e.effect());
            switch (decide(current == null ? -1 : current.getDuration(), left)) {
                case ADD -> player.addEffect(instance(e.effect(), left));
                case REPLACE -> {
                    // addEffect never shortens a running effect, so take it off first
                    player.removeEffect(e.effect());
                    player.addEffect(instance(e.effect(), left));
                }
                case REMOVE -> player.removeEffect(e.effect());
                case NONE -> { }
            }
        }
    }

    /**
     * @param currentDuration the effect's ticks left, or -1 when the player doesn't have it
     * @param left the perk's cooldown ticks left, 0 or less when ready
     */
    static Action decide(int currentDuration, long left) {
        boolean has = currentDuration >= 0;
        if (left <= 0) return has ? Action.REMOVE : Action.NONE;
        if (!has) return Action.ADD;
        return Math.abs(currentDuration - left) > TOLERANCE_TICKS ? Action.REPLACE : Action.NONE;
    }

    private static MobEffectInstance instance(Holder<MobEffect> effect, long left) {
        int duration = (int) Math.min(Integer.MAX_VALUE - 1, left);
        return new MobEffectInstance(effect, duration, 0, false, false, true);
    }
}
