package games.brennan.dungeontrain.nap.party;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.nap.NapSnapshot;
import games.brennan.dungeontrain.nap.NapWake;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.party.RunWokePacket;
import games.brennan.dungeontrain.player.leave.LastTrainSpot;
import games.brennan.dungeontrain.player.leave.LeftBodies;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A guest coming back to the run they saved. During login their game hands the run over
 * ({@code net/party/RunAskTask}); it is checked here, and they are then loaded from it instead of from this
 * world ({@code mixin/PlayerListNapLoadMixin}). A run wakes once: its id goes into {@link NapParty.Host#used},
 * and only then is their game told to let go of its copy. Server thread only.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class GuestArrivals {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Runs checked and waiting for their player to finish logging in. */
    private static final Map<UUID, HeldRun> READY = new HashMap<>();
    /** Runs a guest's game still offered although they already woke: it is told so once they are in. */
    private static final Map<UUID, UUID> ALREADY_WOKE = new HashMap<>();

    private GuestArrivals() {}

    /** What became of a run a guest's game offered. */
    enum Verdict { NONE, GOOD, ALREADY_WOKE, REFUSED }

    /** Pure: may {@code offered} wake here for {@code player}? */
    static Verdict judge(NapParty.Host host, UUID player, @Nullable NapSnapshot offered) {
        if (offered == null) return Verdict.NONE;
        NapParty.Guest guest = offered.guestOf();
        if (guest == null || !guest.runId().equals(host.runId())) return Verdict.REFUSED;
        if (!RunSignature.matches(host.key(), player, offered)) return Verdict.REFUSED;
        return host.used().contains(offered.napId()) ? Verdict.ALREADY_WOKE : Verdict.GOOD;
    }

    /** Pure: the run to wake, the newer of what is kept here and what their game brought. Null for neither. */
    @Nullable
    static HeldRun choose(@Nullable HeldRun held, @Nullable NapSnapshot offered) {
        if (offered == null) return held;
        if (held != null && held.nap().savedAtEpochMs() >= offered.savedAtEpochMs()) return held;
        return HeldRun.safe(offered, "");
    }

    /** Kept in the world as well as in the host's save, so it survives a crash. */
    private static void rememberPort(MinecraftServer server, PartyRunData data) {
        int port = server.isPublished() ? Math.max(0, server.getPort()) : 0;
        if (port > 0 && data.host().port() != port) data.update(host -> host.withPort(port));
    }

    /** {@code player} is about to log in, offering {@code offered} (null for nothing). Before their player exists. */
    public static void prepare(MinecraftServer server, UUID player, @Nullable NapSnapshot offered) {
        READY.remove(player);
        ALREADY_WOKE.remove(player);
        PartyRunData data = PartyRunData.get(server);
        data.markShared();
        rememberPort(server, data);
        NapParty.Host host = data.host();
        Verdict verdict = judge(host, player, offered);
        if (verdict == Verdict.ALREADY_WOKE) ALREADY_WOKE.put(player, offered.napId());
        if (verdict == Verdict.REFUSED) {
            LOGGER.warn("[DungeonTrain] LAN run {} offered by {} is not one this world signed; not waking it",
                offered.napId(), player);
        }
        HeldRun run = choose(host.held().get(player), verdict == Verdict.GOOD ? offered : null);
        if (run == null) {
            // Their run is elsewhere: a file left behind here would be a second copy of it.
            if (host.away().contains(player)) PlayerFiles.delete(server, player);
            return;
        }
        // Their stats and advancements are read as their player is made, so they go down first.
        PlayerFiles.delete(server, player);
        NapWake.carryPreviousLife(server, player, run.nap());
        READY.put(player, run);
    }

    /** The run {@code player} wakes from in this login, once. */
    public static Optional<NapSnapshot> take(MinecraftServer server, UUID player) {
        HeldRun run = READY.remove(player);
        if (run == null) return Optional.empty();
        LeftBodies bodies = LeftBodies.get(server);
        bodies.remove(player);
        if (run.deathOwed()) {
            // On a train that is gone; only what killed the body matters for the death they still owe.
            LastTrainSpot gone = new LastTrainSpot(UUID.randomUUID(), 0, "minecraft:overworld");
            bodies.put(player, new LeftBodies.Entry(LeftBodies.State.KILLED, UUID.randomUUID(), gone, 0, 0.0f,
                run.cause(), run.killer()));
        }
        return Optional.of(run.nap());
    }

    /** {@code nap} is {@code player}'s life in this world now. Noted before they are saved here. */
    public static void woke(ServerPlayer player, NapSnapshot nap) {
        PartyRunData.get(player.getServer()).update(host -> host.woken(player.getUUID(), nap.napId()));
    }

    /** They are saved here: their own game lets go of its copy. */
    public static void letGo(ServerPlayer player, UUID napId) {
        DungeonTrainNet.sendTo(player, new RunWokePacket(napId));
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        UUID napId = ALREADY_WOKE.remove(player.getUUID());
        if (napId != null) letGo(player, napId);
    }

    /** After {@code NapWakeEvents} planned the host's own wake, which may bring the run's id with it. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStarted(ServerStartedEvent event) {
        NapWake.planFor(event.getServer());
        NextPartyRun.begin(event.getServer());
        LanRun.opened(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        LanRun.closed();
        READY.clear();
        ALREADY_WOKE.clear();
    }
}
