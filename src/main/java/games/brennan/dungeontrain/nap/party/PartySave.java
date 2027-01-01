package games.brennan.dungeontrain.nap.party;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.cheat.ProtectionHolds;
import games.brennan.dungeontrain.mixin.ServerPlayerSpawnProtectionAccessor;
import games.brennan.dungeontrain.nap.NapEligibility;
import games.brennan.dungeontrain.nap.NapGuests;
import games.brennan.dungeontrain.nap.NapService;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.party.LeftBehindPacket;
import games.brennan.dungeontrain.net.party.PartyActionPacket;
import games.brennan.dungeontrain.net.party.PartyPromptPacket;
import games.brennan.dungeontrain.net.party.PartyRequestPacket;
import games.brennan.dungeontrain.net.party.PartyRequestPacket.Kind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The host's bed save while friends are on: who is ready, who has been asked, and the save itself.
 *
 * <p>{@link PartyVote} holds the rules. Everything is decided here, again, when the host presses: a list a
 * moment old saves nobody. Once it goes ahead, those left behind die first, then every guest's run goes to
 * their own game ({@link GuestHandOver}), then the host is saved and the world closes as it does alone.
 * Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PartySave {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Left on a train whose host saved without them. Skips totems: the world they would live on in is closing. */
    public static final ResourceKey<DamageType> LEFT_BEHIND = ResourceKey.create(Registries.DAMAGE_TYPE,
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "left_behind"));

    /** Keeps the host from harm while the guests' games answer; renewed every tick. */
    private static final int HOLD_TICKS = 40;

    /** The host's main button. */
    public enum Button {
        REQUEST_SLEEP, LEAVE_BEHIND, CANCEL, SAVE_ALL,
        /** Too late to press anything: the runs are being saved. */
        SAVING
    }

    private record Session(int id, UUID host, BlockPos spot, boolean night, PartyVote vote, boolean saving) {
        Session with(PartyVote next) {
            return new Session(id, host, spot, night, next, saving);
        }

        Session asSaving() {
            return new Session(id, host, spot, night, vote, true);
        }
    }

    /** The host's run is saved and this world is on its way out: whatever happens in it now is lost. */
    private static boolean closed;
    /** When the players left behind are sent off, long enough after for their death to be counted; 0 for never. */
    private static int farewellAt;
    private static final int FAREWELL_TICKS = 60;
    private static int lastSession;
    @Nullable private static Session session;
    @Nullable private static PartyPromptPacket lastSent;
    /** What each guest was last told, so a line goes out once. */
    private static final Map<UUID, PartyRequestPacket> TOLD = new HashMap<>();

    private PartySave() {}

    /** The host's run has left this world: nobody else may join it, or start a life in it. */
    public static void closeWorld() {
        closed = true;
    }

    /** See {@link #closeWorld}. */
    public static boolean worldClosed() {
        return closed;
    }

    /** What someone is told who is still in this world, or wants in, after the host's run left it. */
    public static Component closedReason() {
        return Component.translatable("disconnect.dungeontrain.party.closed", hostName());
    }

    /** Whether the host has the list open (or is saving). */
    public static boolean active() {
        return session != null;
    }

    /** The host used a bed with others on. */
    public static void open(ServerPlayer host, BlockPos spot, boolean night) {
        if (session != null) return;
        PartyReadiness.used(host, spot);
        session = new Session(++lastSession, host.getUUID(), spot.immutable(), night, PartyVote.start(), false);
        lastSent = null;
        TOLD.clear();
        LOGGER.info("[DungeonTrain] Party save: {} is at a bed with {} player(s) on", name(host), host.server.getPlayerCount());
        send(host, rows(host.server, session));
    }

    /** {@code guest} used a working bed: they are safe there. Whether the host is asking, so no prompt of their own opens. */
    public static boolean guestRests(ServerPlayer guest, BlockPos spot) {
        PartyReadiness.used(guest, spot);
        return session != null;
    }

    // ------------------------------------------------------------------ presses

    public static void onAction(ServerPlayer player, PartyActionPacket.Action action) {
        Session now = session;
        if (now == null || now.saving() || !now.host().equals(player.getUUID())) return;
        MinecraftServer server = player.server;
        Map<UUID, Boolean> ready = ready(rows(server, now));
        Button button = now.vote().button(ready);
        switch (action) {
            case STAY_AWAKE -> close(player, Kind.STAYED_AWAKE);
            case REQUEST_SLEEP -> {
                if (button != Button.REQUEST_SLEEP) return;
                session = now.with(now.vote().requestSleep(ready));
                for (ServerPlayer guest : guests(server, PartyVote.notReady(ready))) tell(guest, Kind.SLEEP, 0);
            }
            case LEAVE_BEHIND -> {
                if (button != Button.LEAVE_BEHIND) return;
                TOLD.clear();
                session = now.with(now.vote().askAll(ready, server.getTickCount()));
            }
            case CANCEL -> {
                if (button != Button.CANCEL) return;
                session = now.with(now.vote().cancel());
                endRequest(server, Kind.CANCELLED, null);
            }
            case SAVE_ALL -> {
                if (button == Button.SAVE_ALL) goAhead(player, Set.of());
            }
        }
        if (session != null && !session.saving()) refresh(server);
    }

    /** A guest's answer to being left behind. */
    public static void onAnswer(ServerPlayer guest, boolean yes) {
        Session now = session;
        if (now == null || now.saving()) return;
        PartyVote next = now.vote().answer(guest.getUUID(), yes);
        if (next == now.vote()) return;
        session = now.with(next);
        LOGGER.info("[DungeonTrain] Party save: {} said {}", name(guest), yes ? "yes" : "no");
        if (yes) {
            tell(guest, Kind.SAID_YES, now.vote().secondsLeft(guest.getUUID(), guest.server.getTickCount()));
        } else {
            tell(guest, Kind.SAID_NO, 0);
            endRequest(guest.server, Kind.SOMEONE_SAID_NO, guest);
            ServerPlayer host = host(guest.server, now);
            if (host != null) send(host, rows(guest.server, session), Component.translatable(
                "gui.dungeontrain.party.note.said_no", name(guest)));
        }
    }

    // ------------------------------------------------------------------ tick

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.isDedicatedServer()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) PartyReadiness.track(player);
        if (closed && farewellAt > 0 && server.getTickCount() >= farewellAt) sendOff(server);
        Session now = session;
        if (now == null) return;
        ServerPlayer host = host(server, now);
        if (host == null || !host.isAlive()) {
            endRequest(server, Kind.CANCELLED, null);
            session = null;
            return;
        }
        if (now.saving()) {
            ProtectionHolds.hold(host, ProtectionHolds.Reason.PLACEMENT, HOLD_TICKS);
            if (!GuestHandOver.waiting()) finish(host, now);
            return;
        }
        if (now.vote().phase() == PartyVote.Phase.WAITING && NapEligibility.restBlocked(host, now.spot())) {
            session = now.with(now.vote().cancel());
            endRequest(server, Kind.CANCELLED, null);
            send(host, rows(server, session), Component.translatable("gui.dungeontrain.party.note.mobs_at_bed"));
            return;
        }
        refresh(server);
    }

    /** Step the vote with everyone as they are now, then tell the host and guests what changed. */
    private static void refresh(MinecraftServer server) {
        Session now = session;
        ServerPlayer host = host(server, now);
        if (host == null) return;
        Map<UUID, Boolean> ready = ready(rows(server, now));
        PartyVote before = now.vote();
        PartyVote vote = before.tick(ready, server.getTickCount());
        session = now.with(vote);
        if (vote.phase() == PartyVote.Phase.WAITING) {
            if (vote.goesAhead(ready)) {
                goAhead(host, leftBehind(server, PartyVote.notReady(ready)));
                return;
            }
            tellWaiting(server, vote, ready);
        } else {
            tellSleepRequest(server, vote, ready);
        }
        send(host, rows(server, session));
    }

    /** Those of {@code notReady} who die: nobody dies for a jump or fall that has only just begun. */
    private static Set<UUID> leftBehind(MinecraftServer server, Set<UUID> notReady) {
        return notReady.stream().filter(id -> {
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            return player == null || !PartyReadiness.savedAtTheEnd(player);
        }).collect(Collectors.toUnmodifiableSet());
    }

    private static void tellWaiting(MinecraftServer server, PartyVote vote, Map<UUID, Boolean> ready) {
        for (ServerPlayer guest : guests(server, ready.keySet())) {
            UUID id = guest.getUUID();
            if (ready.get(id)) {
                if (wasAsked(id)) tell(guest, Kind.NOW_SAFE, 0);
            } else if (vote.answerOf(id) == PartyRow.Answer.ASKED) {
                tell(guest, Kind.ASK, vote.secondsLeft(id, server.getTickCount()));
            }
        }
    }

    /** A guest asked to get to a bed is told once they are safe. */
    private static void tellSleepRequest(MinecraftServer server, PartyVote vote, Map<UUID, Boolean> ready) {
        if (vote.phase() != PartyVote.Phase.SLEEP_REQUESTED) return;
        for (ServerPlayer guest : guests(server, ready.keySet())) {
            PartyRequestPacket told = TOLD.get(guest.getUUID());
            if (ready.get(guest.getUUID()) && told != null && told.kind() == Kind.SLEEP) tell(guest, Kind.NOW_SAFE, 0);
        }
    }

    private static boolean wasAsked(UUID guest) {
        PartyRequestPacket told = TOLD.get(guest);
        return told != null && (told.kind() == Kind.ASK || told.kind() == Kind.SAID_YES || told.kind() == Kind.SLEEP);
    }

    // ------------------------------------------------------------------ the save

    private static void goAhead(ServerPlayer host, Set<UUID> leftBehind) {
        MinecraftServer server = host.server;
        session = session.asSaving();
        LOGGER.info("[DungeonTrain] Party save: going ahead, {} left behind", leftBehind.size());
        send(host, rows(server, session));
        for (ServerPlayer guest : guests(server, leftBehind)) kill(guest, name(host));
        for (ServerPlayer guest : List.copyOf(server.getPlayerList().getPlayers())) {
            if (guest == host || PartyReadiness.of(guest) == PartyRow.State.DEAD) continue;
            String failure = GuestHandOver.begin(guest, PartyReadiness.spotOf(guest), false);
            if (failure != null) {
                LOGGER.warn("[DungeonTrain] Party save: {} could not be saved: {}; nobody else leaves", name(guest), failure);
                session = null;
                endRequest(server, Kind.CANCELLED, null);
                NapService.refuse(host, "a guest could not be saved");
                DungeonTrainNet.sendTo(host, PartyPromptPacket.closed(lastSession));
                return;
            }
        }
    }

    private static void finish(ServerPlayer host, Session done) {
        session = null;
        TOLD.clear();
        farewellAt = host.server.getTickCount() + FAREWELL_TICKS;
        if (!NapService.saveParty(host, done.spot())) DungeonTrainNet.sendTo(host, PartyPromptPacket.closed(lastSession));
    }

    /** The host's farewell pages can stay open for long; those left behind don't wait for them. */
    private static void sendOff(MinecraftServer server) {
        farewellAt = 0;
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            if (!server.isSingleplayerOwner(player.getGameProfile())) player.connection.disconnect(closedReason());
        }
    }

    /** No new life in a world whose host's run has left. */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!closed || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (!player.server.isSingleplayerOwner(player.getGameProfile())) player.connection.disconnect(closedReason());
    }

    /** A real death, by every rule a death has; nothing DT or vanilla holds over them stands in its way. */
    private static void kill(ServerPlayer guest, String hostName) {
        DungeonTrainNet.sendTo(guest, new LeftBehindPacket(hostName));
        ProtectionHolds.releaseAll(guest);
        ((ServerPlayerSpawnProtectionAccessor) guest).dungeontrain$setSpawnInvulnerableTime(0);
        Holder<DamageType> type = guest.serverLevel().registryAccess()
            .registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(LEFT_BEHIND);
        guest.hurt(new DamageSource(type), Float.MAX_VALUE);
        LOGGER.info("[DungeonTrain] Party save: {} was left behind ({})", name(guest), guest.isAlive() ? "still alive" : "died");
    }

    // ------------------------------------------------------------------ telling people

    private static void close(ServerPlayer host, Kind why) {
        endRequest(host.server, why, null);
        boolean night = session != null && session.night();
        session = null;
        TOLD.clear();
        if (night && host.isSleeping()) host.stopSleepInBed(true, true);
    }

    /** Whatever guests were asked is over; {@code except} has been told already. */
    private static void endRequest(MinecraftServer server, Kind why, @Nullable ServerPlayer except) {
        for (ServerPlayer guest : server.getPlayerList().getPlayers()) {
            PartyRequestPacket told = TOLD.get(guest.getUUID());
            if (guest == except || told == null) continue;
            DungeonTrainNet.sendTo(guest, new PartyRequestPacket(why, hostName(), told.place(), 0,
                except == null ? "" : name(except)));
        }
        if (except == null) TOLD.clear();
        else TOLD.keySet().retainAll(Set.of(except.getUUID()));
    }

    /** Tell {@code guest}, unless it is what they were last told (their own game counts the seconds down). */
    private static void tell(ServerPlayer guest, Kind kind, int seconds) {
        PartyRow.Place place = PartyReadiness.placeOf(guest);
        PartyRequestPacket told = TOLD.get(guest.getUUID());
        // A yes already given is not asked again, and a player already told keeps their own clock.
        if (told != null && told.kind() == kind && told.place() == place) return;
        PartyRequestPacket packet = new PartyRequestPacket(kind, hostName(), place, seconds, "");
        TOLD.put(guest.getUUID(), packet);
        DungeonTrainNet.sendTo(guest, packet);
    }

    private static void send(ServerPlayer host, List<PartyRow> rows) {
        send(host, rows, null);
    }

    /** The list, when anything on it changed or there is a {@code note}. */
    private static void send(ServerPlayer host, List<PartyRow> rows, @Nullable Component note) {
        Session now = session;
        if (now == null) return;
        PartyPromptPacket packet = new PartyPromptPacket(now.id(), true, now.night(),
            now.saving() ? Button.SAVING : now.vote().button(ready(rows)), rows,
            java.util.Optional.ofNullable(note));
        if (note == null && packet.equals(lastSent)) return;
        lastSent = new PartyPromptPacket(now.id(), true, now.night(), packet.button(), rows, java.util.Optional.empty());
        DungeonTrainNet.sendTo(host, packet);
    }

    // ------------------------------------------------------------------ who is on

    private static List<PartyRow> rows(MinecraftServer server, Session now) {
        List<PartyRow> rows = new ArrayList<>();
        int tick = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            boolean self = id.equals(now.host());
            rows.add(new PartyRow(id, name(player), self, self ? PartyRow.State.AT_SPOT : PartyReadiness.of(player),
                PartyReadiness.placeOf(player), now.vote().answerOf(id), now.vote().secondsLeft(id, tick)));
        }
        rows.sort((a, b) -> Boolean.compare(b.self(), a.self()));
        int joining = NapGuests.joining(server);
        for (int i = 0; i < joining; i++) {
            UUID id = new UUID(0L, i + 1L);
            rows.add(new PartyRow(id, "", false, PartyRow.State.JOINING, PartyRow.Place.BED,
                now.vote().answerOf(id), now.vote().secondsLeft(id, tick)));
        }
        return List.copyOf(rows);
    }

    private static Map<UUID, Boolean> ready(List<PartyRow> rows) {
        Map<UUID, Boolean> ready = new LinkedHashMap<>();
        for (PartyRow row : rows) ready.put(row.id(), row.state().ready());
        return ready;
    }

    private static List<ServerPlayer> guests(MinecraftServer server, Set<UUID> ids) {
        return server.getPlayerList().getPlayers().stream()
            .filter(p -> ids.contains(p.getUUID()) && !server.isSingleplayerOwner(p.getGameProfile())).toList();
    }

    @Nullable
    private static ServerPlayer host(MinecraftServer server, Session now) {
        return server.getPlayerList().getPlayer(now.host());
    }

    private static String hostName() {
        LanRun run = LanRun.current();
        return run == null ? "" : run.hostName();
    }

    private static String name(ServerPlayer player) {
        return player.getGameProfile().getName();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        UUID id = event.getEntity().getUUID();
        PartyReadiness.forget(id);
        TOLD.remove(id);
        if (session != null && session.host().equals(id)) session = null;
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        session = null;
        lastSent = null;
        closed = false;
        farewellAt = 0;
        TOLD.clear();
        PartyReadiness.clear();
    }
}
