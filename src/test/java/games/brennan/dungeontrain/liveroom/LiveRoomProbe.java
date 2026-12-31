package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.RoomResult;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * One "world" with no game around it, for {@code scripts/liveroom/two-world-check.sh}: looks for a
 * room on a relay, says a line once matched, prints what it hears, hands in its account of the room,
 * and exits 0 when all of that happened.
 *
 * <pre>java … LiveRoomProbe &lt;host:port&gt; &lt;room&gt; &lt;name&gt; &lt;ticket | ticket relay URL&gt; [inside] [stay]
 *     [freeplay-after=&lt;ms&gt;] [alone-for=&lt;ms&gt;]</pre>
 *
 * <p>Without {@code stay} it leaves a second after hearing the other side. With {@code stay} it waits
 * for the other side to leave (the relay must say "left", which it only does for a LEAVE that carried
 * the right side key), then looks again as a player still inside would, and must be told "nobody yet".
 * Either way its result must be acked by the relay.</p>
 *
 * <p>{@code freeplay-after}: this world turns Free Play that long after it starts, as a rider's run
 * would mid-look. {@code alone-for}: this world expects no match; it exits 0 when it was never matched
 * (and, with {@code freeplay-after}, was told the gate closed) by then.</p>
 *
 * <p>Every lookup is gated as the game's are ({@link LiveRoomGatedLookup}), ticked each pass of the loop.</p>
 *
 * <p>Handed a ticket, it looks with it. Handed an {@code http://…} address instead, it fetches its own
 * from there first, with the same code the game uses ({@link LiveRoomTicketedLookup}).</p>
 */
public final class LiveRoomProbe {

    private static final long GIVE_UP_MS = 25_000;
    /** After hearing the other side, keep going this long so our own line is sure to have crossed. */
    private static final long LINGER_MS = 1_000;
    /** The link offers a result for 3 s; a little longer than that. */
    private static final long RESULT_MS = 3_500;
    /** Every probe world is the shipped carriage size with the same made-up block list. */
    private static final LiveRoomFit FIT = new LiveRoomFit(9, 7, 7, 1);

    private final LiveRoomConnection connection;
    private final String room;
    private final String name;
    private final String ticketOrUrl;
    private final long freePlayAt;
    private final ConcurrentLinkedQueue<Runnable> server = new ConcurrentLinkedQueue<>();
    private final List<LiveRoomGatedLookup> gates = new ArrayList<>();
    private final List<LiveRoomTicketedLookup> ticketed = new ArrayList<>();
    private boolean matched;
    private boolean heard;
    private int nobodyYet;
    private String goneWhy;

    private final LiveRoomListener listener = new LiveRoomListener() {
        @Override public void onLookup(LiveRoomLookup changed) {
            String why = changed.reason().isEmpty() ? "" : " (" + changed.reason() + ")";
            System.out.println(name + " STATE " + changed.state() + why);
            if (changed.state() == LiveRoomLookup.State.NOBODY_YET) nobodyYet++;
            if (changed.state() == LiveRoomLookup.State.PEER_GONE) goneWhy = changed.reason();
            if (changed.state().matched()) {
                matched = true;
                System.out.println(name + " PEERS " + changed.session().peers().stream()
                    .map(peer -> peer.name()).toList());
            }
        }

        @Override public void onPeerEvent(LiveRoomSession session, LiveRoomEvent event, int number) {
            if (event instanceof LiveRoomEvent.Chat chat) {
                System.out.println(name + " HEARD " + chat.text());
                heard = true;
            }
        }
    };

    private LiveRoomProbe(LiveRoomRelayAddress relay, String room, String name, String ticketOrUrl, long freePlayAt) {
        this.connection = new LiveRoomConnection(relay);
        this.room = room;
        this.name = name;
        this.ticketOrUrl = ticketOrUrl;
        this.freePlayAt = freePlayAt;
    }

    /** Open a lookup the way the game does: gated, fetching its own ticket unless handed one. */
    private LiveRoomLookup open(boolean inside) {
        LiveRoomGatedLookup[] self = {null};
        // This world's rules: Ranked, until the moment it is told to turn Free Play.
        LiveRoomGatedLookup gated = new LiveRoomGatedLookup(room, () -> System.currentTimeMillis() >= freePlayAt
            ? LiveRoomGates.Verdict.FREE_PLAY : LiveRoomGates.Verdict.ALLOWED, listener, () -> open(true));
        self[0] = gated;
        gated.inside(inside);
        gates.add(gated);
        LiveRoomTicketedLookup.Link link = new LiveRoomTicketedLookup.Link() {
            @Override public LiveRoomLookup open(String ticket, LiveRoomListener to) {
                return connection.lookup(new LiveRoomRequest(room, "probe-build", FIT, LiveRoomStrength.carriage(1),
                    List.of(UUID.randomUUID()), ticket, self[0].isInside(), gated::allowed), to);
            }

            @Override public void renew(LiveRoomLookup open, String ticket) { connection.renew(open, ticket); }

            @Override public boolean ticketRanOut(LiveRoomLookup ended) { return connection.ticketRanOut(ended); }
        };
        if (ticketOrUrl.startsWith("http://") || ticketOrUrl.startsWith("https://")) {
            LiveRoomTicketFetcher fetcher = LiveRoomTicketFetcher.overHttp();
            UUID player = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
            return gated.start((allowed, to) -> {
                LiveRoomTicketedLookup fetching = new LiveRoomTicketedLookup(room,
                    wanted -> fetcher.fetch(ticketOrUrl, player, name, refused -> CompletableFuture.completedFuture("probe-proof"), wanted),
                    gated::refusal, link, server::add, System::currentTimeMillis, to);
                ticketed.add(fetching);
                return fetching.start();
            });
        }
        String ticket = LiveRoomTicket.usable(ticketOrUrl).orElseThrow(() -> new IllegalArgumentException("not a ticket"));
        return gated.start((allowed, to) -> link.open(ticket, to));
    }

    /** One pass of the "server thread": results, the gate, ticket renewal. */
    private void tick() throws InterruptedException {
        Runnable work;
        while ((work = server.poll()) != null) work.run();
        connection.drain();
        List.copyOf(gates).forEach(LiveRoomGatedLookup::tick);
        for (LiveRoomTicketedLookup fetching : List.copyOf(ticketed)) {
            if (!fetching.over()) fetching.tick();
        }
        Thread.sleep(10);
    }

    /** Tick until {@code done} or {@code ms} have passed. */
    private boolean until(java.util.function.BooleanSupplier done, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            tick();
            if (done.getAsBoolean()) return true;
        }
        return done.getAsBoolean();
    }

    public static void main(String[] args) throws InterruptedException {
        LiveRoomRelayAddress relay = LiveRoomRelayAddress.parse(args[0]).orElseThrow();
        String name = args[2];
        boolean inside = false;
        boolean stay = false;
        long freePlayAfter = -1;
        long aloneFor = -1;
        for (int i = 4; i < args.length; i++) {
            if (args[i].equals("inside")) inside = true;
            else if (args[i].equals("stay")) stay = true;
            else if (args[i].startsWith("freeplay-after=")) freePlayAfter = Long.parseLong(args[i].substring(15));
            else if (args[i].startsWith("alone-for=")) aloneFor = Long.parseLong(args[i].substring(10));
        }
        long startedAt = System.currentTimeMillis();
        LiveRoomProbe world = new LiveRoomProbe(relay, args[1], name, args[3],
            freePlayAfter < 0 ? Long.MAX_VALUE : startedAt + freePlayAfter);
        boolean ok = aloneFor >= 0 ? world.alone(inside, aloneFor, freePlayAfter >= 0) : world.meet(inside, stay);
        System.out.println(name + " LINK " + world.connection.status());
        world.connection.close();
        System.out.println(name + (ok ? " OK" : " FAILED"));
        System.exit(ok ? 0 : 1);
    }

    /** Expect no match for {@code ms}. */
    private boolean alone(boolean inside, long ms, boolean turnsFreePlay) throws InterruptedException {
        LiveRoomLookup lookup = open(inside);
        until(() -> lookup.state() == LiveRoomLookup.State.SOLO, ms);
        return !matched && !heard && (!turnsFreePlay || lookup.state() == LiveRoomLookup.State.GATE_CLOSED);
    }

    /** Meet another world, trade a line, end the room, hand in the result; with {@code stay}, look again. */
    private boolean meet(boolean inside, boolean stay) throws InterruptedException {
        LiveRoomLookup lookup = open(inside);
        if (!until(() -> lookup.state().matched() || lookup.state() == LiveRoomLookup.State.SOLO, GIVE_UP_MS)
            || !lookup.state().matched()) {
            return false;
        }
        LiveRoomSession session = lookup.session();
        boolean said = session.sendEvent(new LiveRoomEvent.Chat(0, "hello from " + name));
        if (!until(() -> heard, GIVE_UP_MS)) return false;
        if (stay) {
            // The other side leaves first. "Left" (not "went silent") means the relay took its LEAVE.
            if (!until(() -> goneWhy != null, GIVE_UP_MS)) return false;
        } else {
            until(() -> false, LINGER_MS);
            session.leave();
        }
        session.sendResult(new RoomResult(1, 0, 0, RoomResult.NOBODY, RoomResult.NOBODY, 1, 0, 0, false, false));
        boolean taken = until(() -> connection.status().contains("results taken 1"), RESULT_MS);
        System.out.println(name + (taken ? " RESULT taken" : " RESULT not taken"));
        if (!stay) return said && taken;

        int before = nobodyYet;
        LiveRoomLookup again = lookup.again();
        boolean waiting = again != lookup && until(() -> nobodyYet > before, GIVE_UP_MS);
        System.out.println(name + (waiting ? " AGAIN waiting to be joined" : " AGAIN failed"));
        again.cancel();
        until(() -> false, 300);
        return said && taken && waiting && "the other side left".equals(goneWhy);
    }
}
