package games.brennan.dungeontrain.player.restart;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.DeadSpectatorEvents;
import games.brennan.dungeontrain.nap.party.LanRun;
import games.brennan.dungeontrain.nap.party.PartyRow.Answer;
import games.brennan.dungeontrain.nap.party.PartySave;
import games.brennan.dungeontrain.nap.party.PartyVote;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.party.NextTrainPacket;
import games.brennan.dungeontrain.net.party.RestartActionPacket;
import games.brennan.dungeontrain.net.party.RestartAskPacket;
import games.brennan.dungeontrain.net.party.RestartPromptPacket;
import games.brennan.dungeontrain.net.party.RestartPromptPacket.Stage;
import games.brennan.dungeontrain.player.PendingInventory;
import games.brennan.dungeontrain.player.SharedDeathToll;
import games.brennan.dungeontrain.player.spectate.DeadSpectators;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitService;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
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
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Everyone on the host's world has died: the host chooses between a new train for all of them and going
 * back to this one.
 *
 * <p>{@code event/DeadSpectatorEvents} finds a party with nobody left alive and, where a host can be asked
 * ({@link #canAsk}), holds its return back while this runs. Whoever is back from their death waits as a dead
 * spectator. For a new train, anyone not done with theirs is asked first, by {@link PartyVote}'s rules: no
 * answer is a yes, and one no stops it. Then their rooms are saved, guests are told the next run's id and
 * leave, and the host's game makes that world.</p>
 *
 * <p>Server thread, except {@link #closing}.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PartyRestart {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Guests leave by themselves; whoever hasn't by then is sent off. */
    private static final int LEAVE_TICKS = 20 * 3;
    /** The host's game closes this world within moments; if it never does, the party plays on here. */
    private static final int LAUNCH_TICKS = 20 * 60;

    private enum Phase { CHOOSING, SAVING_ROOMS, GUESTS_LEAVING, LAUNCHING }

    private record Session(Phase phase, RestartClock clock, PartyVote vote, UUID nextRun, int phaseSince,
                           List<CompletableFuture<Boolean>> saves) {

        static Session open(int now) {
            return new Session(Phase.CHOOSING, RestartClock.start(now), PartyVote.start(), UUID.randomUUID(), now, List.of());
        }

        Session with(RestartClock nextClock, PartyVote nextVote) {
            return new Session(phase, nextClock, nextVote, nextRun, phaseSince, saves);
        }

        Session with(PartyVote nextVote) {
            return with(clock, nextVote);
        }

        Session to(Phase next, int now, List<CompletableFuture<Boolean>> waitingFor) {
            return new Session(next, clock, vote, nextRun, now, List.copyOf(waitingFor));
        }

        boolean asking() {
            return vote.phase() == PartyVote.Phase.WAITING;
        }
    }

    @Nullable private static volatile Session session;
    /** What each player was last sent, so a packet goes out only when something changed. */
    private static final Map<UUID, RestartPromptPacket> SENT = new HashMap<>();
    /** Who has the question in front of them, or said yes to it. */
    private static final Map<UUID, Boolean> ASKED = new HashMap<>();

    private PartyRestart() {}

    /** Can this server's party be asked at all: a run world on its host's own computer, with the host on? */
    public static boolean canAsk(MinecraftServer server) {
        return !server.isDedicatedServer() && !server.isHardcore() && LanRun.current() != null
            && !PartySave.worldClosed() && !PartySave.active() && host(server) != null;
    }

    /** This world is on its way out: nobody may join it. Any thread. */
    public static boolean closing() {
        Session now = session;
        return now != null && now.phase() != Phase.CHOOSING;
    }

    public static Component closingReason() {
        return Component.translatable("disconnect.dungeontrain.party.new_train", hostName());
    }

    // ------------------------------------------------------------------ the choice

    /**
     * Nobody is alive, and {@code waiting} are back from their deaths. Called about once a second.
     *
     * @return true while the party waits on the host; false to return it to the train now
     */
    public static boolean holds(MinecraftServer server, List<ServerPlayer> waiting) {
        if (closing()) return true;
        if (!canAsk(server)) {
            end(server);
            return false;
        }
        int now = server.getTickCount();
        Session open = session;
        if (open == null) {
            open = Session.open(now);
            LOGGER.info("[DungeonTrain] Party restart: nobody is alive, {} waiting for {}", waiting.size(), hostName());
        }
        List<RestartRow> rows = rows(server, open.vote());
        RestartClock clock = open.clock().tick(rows.get(0).ready(), open.asking(), now);
        session = open.with(clock, open.vote().tick(ready(rows), now));
        if (clock.goesBack(now)) {
            LOGGER.info("[DungeonTrain] Party restart: {} did not choose, back to this train", hostName());
            end(server);
            return false;
        }
        if (session.vote().goesAhead(ready(rows))) goAhead(server);
        else tellEveryone(server, null);
        return true;
    }

    /** Nobody waits any more: someone is alive, or whoever waited has left. Too late once the party is leaving. */
    public static void over(MinecraftServer server) {
        if (!closing()) end(server);
    }

    private static void end(MinecraftServer server) {
        if (session == null) return;
        session = null;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (SENT.containsKey(player.getUUID())) DungeonTrainNet.sendTo(player, RestartPromptPacket.closed());
        }
        endQuestions(server, RestartAskPacket.Kind.OVER);
        SENT.clear();
    }

    public static void onAction(ServerPlayer player, RestartActionPacket.Action action) {
        Session now = session;
        if (now == null || closing()) return;
        MinecraftServer server = player.server;
        boolean isHost = server.isSingleplayerOwner(player.getGameProfile());
        int tick = server.getTickCount();
        switch (action) {
            case NEW_TRAIN -> {
                if (!isHost || !DeadSpectators.is(player) || now.asking()) return;
                session = now.with(now.vote().askAll(ready(rows(server, now.vote())), tick));
                LOGGER.info("[DungeonTrain] Party restart: {} wants a new train", hostName());
                if (session.vote().goesAhead(ready(rows(server, session.vote())))) goAhead(server);
                else tellEveryone(server, null);
            }
            case CANCEL -> {
                if (!isHost || !now.asking()) return;
                session = now.with(RestartClock.start(tick).tick(true, false, tick), now.vote().cancel());
                endQuestions(server, RestartAskPacket.Kind.CANCELLED);
                tellEveryone(server, null);
            }
            case BACK_TO_TRAIN -> {
                if (!isHost && !now.clock().guestsMayGoBack(tick)) return;
                LOGGER.info("[DungeonTrain] Party restart: {} chose this train", player.getGameProfile().getName());
                end(server);
                DeadSpectatorEvents.returnWaiting(server);
            }
            case ALLOW, NOT_YET -> answer(player, now, action == RestartActionPacket.Action.ALLOW);
        }
    }

    private static void answer(ServerPlayer guest, Session now, boolean yes) {
        PartyVote next = now.vote().answer(guest.getUUID(), yes);
        if (next == now.vote()) return;
        session = now.with(next);
        String name = guest.getGameProfile().getName();
        LOGGER.info("[DungeonTrain] Party restart: {} said {}", name, yes ? "yes" : "not yet");
        if (yes) {
            if (next.goesAhead(ready(rows(guest.server, next)))) goAhead(guest.server);
            else tellEveryone(guest.server, null);
            return;
        }
        ASKED.remove(guest.getUUID());
        endQuestions(guest.server, RestartAskPacket.Kind.SOMEONE_SAID_NO);
        tellEveryone(guest.server, Component.translatable("gui.dungeontrain.party.restart.note.said_no", name));
    }

    // ------------------------------------------------------------------ leaving for the new train

    /** Everyone agreed. Whoever isn't back from their death is brought back now, their tribute room saved first. */
    private static void goAhead(MinecraftServer server) {
        ASKED.clear();
        List<CompletableFuture<Boolean>> saves = new ArrayList<>();
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            if (DeadSpectators.is(player)) continue;
            if (TributeRoomVisitSessions.isVisiting(player.getUUID())) {
                saves.add(TributeRoomVisitService.endForNewTrain(player));
                SharedDeathToll.startNextLife(player, false);
                // Their room is swept away next: they wait like everyone else until they leave.
                DeadSpectators.waitForParty(player);
            } else {
                SharedDeathToll.startNextLife(player, true);
            }
        }
        session = session.to(Phase.SAVING_ROOMS, server.getTickCount(), saves);
        LOGGER.info("[DungeonTrain] Party restart: going ahead, {} tribute room(s) to save", saves.size());
        tellEveryone(server, null);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        Session now = session;
        if (now == null || now.phase() == Phase.CHOOSING) return;
        MinecraftServer server = event.getServer();
        int waited = server.getTickCount() - now.phaseSince();
        switch (now.phase()) {
            case SAVING_ROOMS -> {
                if (now.saves().stream().allMatch(CompletableFuture::isDone)) roomsSaved(server, now);
            }
            case GUESTS_LEAVING -> {
                List<ServerPlayer> guests = guests(server);
                if (!guests.isEmpty() && waited < LEAVE_TICKS) return;
                for (ServerPlayer guest : guests) guest.connection.disconnect(closingReason());
                launch(server, now);
            }
            case LAUNCHING -> {
                if (waited < LAUNCH_TICKS) return;
                LOGGER.error("[DungeonTrain] Party restart: the new world never came; going on here");
                end(server);
            }
            default -> { }
        }
    }

    private static void roomsSaved(MinecraftServer server, Session now) {
        boolean lost = now.saves().stream().anyMatch(s -> !s.join());
        if (lost) {
            // Its record waits for their next login, and this world is where they are: stay, and say so.
            LOGGER.error("[DungeonTrain] Party restart: a tribute room did not reach disk; staying on this train");
            session = Session.open(server.getTickCount());
            tellEveryone(server, Component.translatable("gui.dungeontrain.party.restart.note.room_not_saved"));
            return;
        }
        if (server.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
            for (ServerPlayer guest : guests(server)) PendingInventory.capture(guest);
        }
        session = now.to(Phase.GUESTS_LEAVING, server.getTickCount(), List.of());
        for (ServerPlayer guest : guests(server)) {
            DungeonTrainNet.sendTo(guest, new NextTrainPacket(now.nextRun(), hostName(), LanRun.NOT_OPENING));
        }
    }

    /** The guests are on their way: the host's game does the rest. */
    private static void launch(MinecraftServer server, Session now) {
        session = now.to(Phase.LAUNCHING, server.getTickCount(), List.of());
        ServerPlayer host = host(server);
        int port = server.isPublished() ? server.getPort() : LanRun.NOT_OPENING;
        LOGGER.info("[DungeonTrain] Party restart: guests have left, next run {} on LAN port {}", now.nextRun(), port);
        if (host != null) DungeonTrainNet.sendTo(host, new NextTrainPacket(now.nextRun(), hostName(), port));
    }

    // ------------------------------------------------------------------ telling people

    private static void tellEveryone(MinecraftServer server, @Nullable Component note) {
        Session now = session;
        if (now == null) return;
        int tick = server.getTickCount();
        List<RestartRow> rows = rows(server, now.vote());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            boolean isHost = server.isSingleplayerOwner(player.getGameProfile());
            if (DeadSpectators.is(player)) {
                send(player, isHost ? forHost(now, rows, tick, note) : forGuest(now, rows, tick));
            }
            if (!isHost) question(player, now, tick);
        }
    }

    private static RestartPromptPacket forHost(Session now, List<RestartRow> rows, int tick, @Nullable Component note) {
        Stage stage = closing() ? Stage.LEAVING : now.asking() ? Stage.ASKING : Stage.CHOOSE;
        return new RestartPromptPacket(stage, hostName(), stage == Stage.CHOOSE ? now.clock().secondsLeft(tick) : 0,
            false, rows, Optional.ofNullable(note));
    }

    private static RestartPromptPacket forGuest(Session now, List<RestartRow> rows, int tick) {
        return new RestartPromptPacket(closing() ? Stage.LEAVING : Stage.WAITING_FOR_HOST, hostName(), 0,
            now.clock().guestsMayGoBack(tick), rows, Optional.empty());
    }

    private static void send(ServerPlayer player, RestartPromptPacket packet) {
        if (packet.note().isEmpty() && packet.equals(SENT.get(player.getUUID()))) return;
        SENT.put(player.getUUID(), packet);
        DungeonTrainNet.sendTo(player, packet);
    }

    /** Put the question to {@code guest} once when it is owed, and take it away once it isn't. */
    private static void question(ServerPlayer guest, Session now, int tick) {
        UUID id = guest.getUUID();
        Answer answer = now.vote().answerOf(id);
        boolean owed = now.asking() && answer == Answer.ASKED;
        if (owed && ASKED.putIfAbsent(id, Boolean.TRUE) == null) {
            SharedDeathToll.Preview loss = SharedDeathToll.preview(guest);
            DungeonTrainNet.sendTo(guest, new RestartAskPacket(RestartAskPacket.Kind.ASK, hostName(),
                TributeRoomVisitSessions.isVisiting(id), now.vote().secondsLeft(id, tick),
                loss.rule() ? loss.carried() : List.of(), loss.rule() ? loss.enderChest() : List.of()));
        } else if (!owed && answer != Answer.YES && ASKED.remove(id) != null) {
            DungeonTrainNet.sendTo(guest, RestartAskPacket.ended(RestartAskPacket.Kind.OVER, hostName()));
        }
    }

    private static void endQuestions(MinecraftServer server, RestartAskPacket.Kind why) {
        for (ServerPlayer guest : server.getPlayerList().getPlayers()) {
            if (ASKED.containsKey(guest.getUUID())) {
                DungeonTrainNet.sendTo(guest, RestartAskPacket.ended(why, hostName()));
            }
        }
        ASKED.clear();
    }

    // ------------------------------------------------------------------ who is on

    /** Everyone online, the host first. */
    private static List<RestartRow> rows(MinecraftServer server, PartyVote vote) {
        int tick = server.getTickCount();
        List<RestartRow> rows = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID id = player.getUUID();
            rows.add(new RestartRow(id, player.getGameProfile().getName(),
                server.isSingleplayerOwner(player.getGameProfile()), stateOf(player), vote.answerOf(id), vote.secondsLeft(id, tick)));
        }
        rows.sort((a, b) -> Boolean.compare(b.self(), a.self()));
        return List.copyOf(rows);
    }

    private static RestartRow.State stateOf(ServerPlayer player) {
        if (TributeRoomVisitSessions.isVisiting(player.getUUID())) return RestartRow.State.IN_ROOM;
        return player.isAlive() && DeadSpectators.is(player) ? RestartRow.State.READY : RestartRow.State.ON_DEATH_SCREEN;
    }

    private static Map<UUID, Boolean> ready(List<RestartRow> rows) {
        Map<UUID, Boolean> ready = new LinkedHashMap<>();
        for (RestartRow row : rows) ready.put(row.id(), row.ready());
        return ready;
    }

    private static List<ServerPlayer> guests(MinecraftServer server) {
        return server.getPlayerList().getPlayers().stream()
            .filter(p -> !server.isSingleplayerOwner(p.getGameProfile())).toList();
    }

    @Nullable
    private static ServerPlayer host(MinecraftServer server) {
        var owner = server.getSingleplayerProfile();
        return owner == null ? null : server.getPlayerList().getPlayer(owner.getId());
    }

    private static String hostName() {
        LanRun run = LanRun.current();
        return run == null ? "" : run.hostName();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SENT.remove(event.getEntity().getUUID());
        ASKED.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        session = null;
        SENT.clear();
        ASKED.clear();
    }
}
