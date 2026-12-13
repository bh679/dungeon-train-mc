package games.brennan.dungeontrain.perks;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Keeps the {@link ModMobEffects#PERKS} effect on a player exactly while they hold a perk whose hover
 * panel has something to show (and are alive, not spectating), and each perk's own effect ({@link ModMobEffects#PERK_EFFECTS}) at
 * its rank. Both kinds are always kept; the client shows the kind its player picked. Checked once a second, like
 * {@link games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects}, and straight away when a rank
 * changes or the player is a fresh entity, so milk or {@code /effect clear} hides it for a second at most.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PerksStatusEffect {

    static final int CHECK_INTERVAL_TICKS = 20;
    /** Highest level an effect shows: its amplifier travels as a byte. */
    static final int MAX_LEVEL = 128;

    /** Re-checks on a rank change and on a fresh player entity. */
    public static final PerkEffect HOOK = new PerkEffect() {
        @Override
        public void onRankChanged(ServerPlayer player, String perkId, int oldRank, int newRank) {
            sync(player);
        }

        @Override
        public void onPlayerReady(ServerPlayer player) {
            sync(player);
        }
    };

    /** What a sync does to the effect. */
    enum Action { NONE, ADD, REMOVE }

    private PerksStatusEffect() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount % CHECK_INTERVAL_TICKS != 0) return;
        sync(player);
    }

    /** Puts the effects on or takes them off to match the player's perks. */
    public static void sync(ServerPlayer player) {
        boolean alive = player.isAlive() && !player.isSpectator();
        PerkState state = Perks.state(player);
        apply(player, ModMobEffects.PERKS, alive && showsAny(PerkTreeLoader.get(), state, PerkStats::of) ? 1 : 0);
        for (Map.Entry<String, ? extends Holder<MobEffect>> e : ModMobEffects.PERK_EFFECTS.entrySet()) {
            apply(player, e.getValue(), alive ? state.rank(e.getKey()) : 0);
        }
    }

    /** Shows {@code effect} at {@code rank} (amplifier rank - 1, untimed), or takes it off at rank 0. */
    private static void apply(ServerPlayer player, Holder<MobEffect> effect, int rank) {
        MobEffectInstance current = player.getEffect(effect);
        Action action = decide(current != null, current != null && current.isInfiniteDuration(),
            current == null ? -1 : current.getAmplifier(), rank);
        switch (action) {
            case ADD -> {
                player.removeEffect(effect);
                player.addEffect(new MobEffectInstance(effect, MobEffectInstance.INFINITE_DURATION,
                    amplifier(rank), true, false, true));
            }
            case REMOVE -> player.removeEffect(effect);
            case NONE -> { }
        }
    }

    /** The amplifier a rank shows as, capped where the effect packet's level byte would wrap. */
    static int amplifier(int rank) {
        return Math.min(Math.max(rank, 1), MAX_LEVEL) - 1;
    }

    /**
     * Whether the Perks effect's panel would list anything: a held perk in the tree, not the root, with a
     * stat that has a value at its rank (what {@code PerksEffectClient} draws as a chip row).
     */
    static boolean showsAny(PerkTree tree, PerkState state, Function<String, List<PerkStats.Stat>> stats) {
        for (PerksEffectLines.Line line : PerksEffectLines.of(tree, state, Integer.MAX_VALUE).lines()) {
            for (PerkStats.Stat s : stats.apply(line.perk().id())) {
                if (s.valueAt(line.rank()) != null) return true;
            }
        }
        return false;
    }

    /**
     * @param has whether the player has the effect now
     * @param infinite whether the held effect is untimed (a timed copy from {@code /effect give} is replaced)
     * @param heldAmplifier the held effect's amplifier, -1 for none
     * @param rank the rank it should show, 0 for none
     */
    static Action decide(boolean has, boolean infinite, int heldAmplifier, int rank) {
        if (rank <= 0) return has ? Action.REMOVE : Action.NONE;
        return has && infinite && heldAmplifier == amplifier(rank) ? Action.NONE : Action.ADD;
    }
}
