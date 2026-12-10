package games.brennan.dungeontrain.perks.cooldown;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.RunIntegrity;
import games.brennan.dungeontrain.perks.effects.hoarder.ChestSense;
import games.brennan.dungeontrain.perks.effects.hoarder.ChestSenseEvents;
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
 * Shows each perk with a cooldown as a {@link games.brennan.dungeontrain.registry.effect.PerkCooldownEffect}:
 * while it recharges, a timed effect (amplifier {@link #COOLING}) whose time left is the perk's own;
 * once ready, an untimed one (amplifier {@link #READY}) drawn in colour. The perk's saved ready time
 * stays the only truth: once a second (and straight after a cooldown starts, via {@link #sync}) the
 * effect is put back, switched or taken off to match it, so milk, a totem pop or {@code /effect clear}
 * can hide it for a second at most. A perk that can't fire in Free Play shows no Ready there, and
 * Chest Sense, which pulses by itself, has no Ready at all: only its wait for the next pulse.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PerkCooldownEffects {

    static final int CHECK_INTERVAL_TICKS = 20;
    /** How far the effect's time may drift from the perk's before it is re-set. */
    static final int TOLERANCE_TICKS = 20;
    /** Amplifier of the timed, greyed effect while the perk recharges. */
    public static final int COOLING = 0;
    /** Amplifier of the untimed, coloured effect while the perk is ready. */
    public static final int READY = 1;

    /** What a sync does to one effect. */
    enum Action { NONE, SET_COOLING, SET_READY, REMOVE }

    /** How a perk's Ready effect shows: never (a perk that fires by itself), always, or outside Free Play. */
    private enum ReadyShows { NEVER, ALWAYS, OUTSIDE_FREE_PLAY }

    private record Entry(Holder<MobEffect> effect, String perkId, ToLongFunction<ServerPlayer> ticksLeft,
                         ReadyShows ready) {}

    private static final List<Entry> ENTRIES = List.of(
        new Entry(ModMobEffects.TOTEM_COOLDOWN, TankPerks.TOTEM, TankTotemPerk::ticksLeft, ReadyShows.OUTSIDE_FREE_PLAY),
        new Entry(ModMobEffects.SAVE_ALLY_COOLDOWN, LoverPerkIds.SAVE_ALLY, SaveAllyEffects::ticksLeft, ReadyShows.OUTSIDE_FREE_PLAY),
        new Entry(ModMobEffects.TELEPORT_COOLDOWN, WarlockPerks.TELEPORT_PLAYER, TeleportCalls::cooldownLeft, ReadyShows.ALWAYS),
        new Entry(ModMobEffects.CONVERT_COOLDOWN, WarlockPerks.CONVERT_MOB, ConvertMobEvents::cooldownLeft, ReadyShows.ALWAYS),
        // Chest Sense pulses by itself; while it glows the Chest Sense effect shows instead
        new Entry(ModMobEffects.CHEST_SENSE_COOLDOWN, ChestSense.ID, ChestSenseEvents::cooldownLeft, ReadyShows.NEVER));

    private PerkCooldownEffects() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % CHECK_INTERVAL_TICKS != 0) return;
        sync(player);
    }

    /** Brings every cooldown effect on {@code player} in line with its perk. */
    public static void sync(ServerPlayer player) {
        boolean alive = player.isAlive() && !player.isSpectator();
        boolean freePlay = RunIntegrity.isCheated(player);
        for (Entry e : ENTRIES) {
            boolean shown = alive && Perks.rank(player, e.perkId()) > 0;
            long left = shown ? e.ticksLeft().applyAsLong(player) : 0;
            boolean readyShown = shown && switch (e.ready()) {
                case NEVER -> false;
                case ALWAYS -> true;
                case OUTSIDE_FREE_PLAY -> !freePlay;
            };
            MobEffectInstance current = player.getEffect(e.effect());
            Action action = current == null
                ? decide(false, 0, 0, shown, readyShown, left)
                : decide(true, current.getAmplifier(), current.getDuration(), shown, readyShown, left);
            switch (action) {
                case SET_COOLING -> replace(player, e.effect(), new MobEffectInstance(e.effect(), (int) Math.min(Integer.MAX_VALUE - 1, left), COOLING, false, false, true));
                case SET_READY -> replace(player, e.effect(), new MobEffectInstance(e.effect(), MobEffectInstance.INFINITE_DURATION, READY, false, false, true));
                case REMOVE -> player.removeEffect(e.effect());
                case NONE -> { }
            }
        }
    }

    /**
     * @param has whether the player has the effect now, with {@code amplifier} and {@code duration}
     * @param shown whether the player has the perk (and is alive)
     * @param readyShown whether a ready perk shows its Ready effect
     * @param left the perk's cooldown ticks left, 0 or less when ready
     */
    static Action decide(boolean has, int amplifier, int duration, boolean shown, boolean readyShown, long left) {
        if (!shown) return has ? Action.REMOVE : Action.NONE;
        if (left > 0) {
            if (!has || amplifier != COOLING) return Action.SET_COOLING;
            return Math.abs(duration - left) > TOLERANCE_TICKS ? Action.SET_COOLING : Action.NONE;
        }
        if (!readyShown) return has ? Action.REMOVE : Action.NONE;
        return has && amplifier == READY && duration == MobEffectInstance.INFINITE_DURATION ? Action.NONE : Action.SET_READY;
    }

    /** addEffect never shortens a running effect or lowers its amplifier, so take it off first. */
    private static void replace(ServerPlayer player, Holder<MobEffect> effect, MobEffectInstance instance) {
        player.removeEffect(effect);
        player.addEffect(instance);
    }
}
