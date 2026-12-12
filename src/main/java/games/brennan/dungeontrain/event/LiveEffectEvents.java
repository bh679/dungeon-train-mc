package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.LiveStage;
import games.brennan.dungeontrain.player.LiveStreamers;
import games.brennan.dungeontrain.registry.ModMobEffects;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps one of the Live Eye's three markers on a player for exactly as long as they are streaming — a
 * channel the relay granted ({@link LiveStreamers#isStreamer}), not merely the Eye worn while it is still
 * claiming. Which one follows the relay's takeover stages ({@link LiveStage}): "Live", then "Live: Vote",
 * then "Live: Open". The stage deadlines arrive with the claim result ({@link #setStages}); a streamer
 * with none (an old client) counts the relay's defaults from the moment this server first sees them live.
 * Indefinite while live, removed on the first poll after the stream ends.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class LiveEffectEvents {

    static final int CHECK_INTERVAL_TICKS = 10;

    /** Wall-clock deadlines {@code [voteAtMs, openAtMs]} per streamer; dropped once they are off air. */
    private static final Map<UUID, long[]> DEADLINES = new ConcurrentHashMap<>();

    private LiveEffectEvents() {}

    /** A LIVE claim result: when this player's stream reaches Live: Vote and Live: Open. */
    public static void setStages(UUID player, LiveStage.Times stages) {
        long now = System.currentTimeMillis();
        DEADLINES.put(player, new long[] {
            LiveStage.Times.deadline(now, stages.voteInMs()),
            LiveStage.Times.deadline(now, stages.openInMs())
        });
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        Player p = event.getEntity();
        if (p.level().isClientSide() || !(p instanceof ServerPlayer player)) return;
        if (player.tickCount % CHECK_INTERVAL_TICKS != 0) return;
        boolean live = !player.isDeadOrDying() && LiveStreamers.isStreamer(player.server, player.getUUID());
        Holder<MobEffect> wanted = live ? effectFor(stageOf(player.getUUID())) : null;
        if (!live) DEADLINES.remove(player.getUUID());
        for (Holder<MobEffect> effect : all()) {
            if (effect == wanted) continue;
            if (player.hasEffect(effect)) player.removeEffect(effect);
        }
        if (wanted == null) return;
        MobEffectInstance current = player.getEffect(wanted);
        if (current == null || !current.isInfiniteDuration()) {
            player.addEffect(new MobEffectInstance(
                wanted,
                MobEffectInstance.INFINITE_DURATION,
                0,
                true,   // ambient — quieter HUD swirls
                true    // showIcon
            ));
        }
    }

    private static LiveStage.Stage stageOf(UUID player) {
        long now = System.currentTimeMillis();
        long[] at = DEADLINES.computeIfAbsent(player, id -> new long[] {
            LiveStage.Times.deadline(now, LiveStage.Times.DEFAULTS.voteInMs()),
            LiveStage.Times.deadline(now, LiveStage.Times.DEFAULTS.openInMs())
        });
        return LiveStage.at(now, at[0], at[1]);
    }

    private static Holder<MobEffect> effectFor(LiveStage.Stage stage) {
        return switch (stage) {
            case SAFE -> ModMobEffects.LIVE;
            case VOTE -> ModMobEffects.LIVE_VOTE;
            case OPEN -> ModMobEffects.LIVE_OPEN;
        };
    }

    private static List<Holder<MobEffect>> all() {
        return List.of(ModMobEffects.LIVE, ModMobEffects.LIVE_VOTE, ModMobEffects.LIVE_OPEN);
    }
}
