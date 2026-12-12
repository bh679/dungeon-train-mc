package games.brennan.dungeontrain.perks;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.Map;

/**
 * Keeps the {@link ModMobEffects#PERKS} effect on a player exactly while they hold a perk at rank 1 or
 * more (and are alive, not spectating). Checked once a second, like
 * {@link games.brennan.dungeontrain.perks.cooldown.PerkCooldownEffects}, and straight away when a rank
 * changes or the player is a fresh entity, so milk or {@code /effect clear} hides it for a second at most.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PerksStatusEffect {

    static final int CHECK_INTERVAL_TICKS = 20;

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

    /** Puts the effect on or takes it off to match the player's perks. */
    public static void sync(ServerPlayer player) {
        boolean shown = player.isAlive() && !player.isSpectator() && holdsAny(Perks.state(player));
        MobEffectInstance current = player.getEffect(ModMobEffects.PERKS);
        Action action = decide(current != null, current != null && current.isInfiniteDuration(), shown);
        switch (action) {
            case ADD -> {
                player.removeEffect(ModMobEffects.PERKS);
                player.addEffect(new MobEffectInstance(ModMobEffects.PERKS, MobEffectInstance.INFINITE_DURATION,
                    0, true, false, true));
            }
            case REMOVE -> player.removeEffect(ModMobEffects.PERKS);
            case NONE -> { }
        }
    }

    /** Whether any perk is at rank 1 or more. */
    static boolean holdsAny(PerkState state) {
        for (Map.Entry<String, Integer> e : state.active().entrySet()) {
            if (e.getValue() > 0 && state.rank(e.getKey()) > 0) return true;
        }
        return false;
    }

    /**
     * @param has whether the player has the effect now
     * @param infinite whether the held effect is untimed (a timed copy from {@code /effect give} is replaced)
     * @param shown whether it should show
     */
    static Action decide(boolean has, boolean infinite, boolean shown) {
        if (!shown) return has ? Action.REMOVE : Action.NONE;
        return has && infinite ? Action.NONE : Action.ADD;
    }
}
