package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.RoomResult;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * One "world" with no game around it, for {@code scripts/liveroom/two-world-check.sh}: looks for a
 * room on a relay, says a line once matched, prints what it hears, and exits 0 when it has both been
 * matched and heard the other side.
 *
 * <pre>java … LiveRoomProbe &lt;host:port&gt; &lt;room&gt; &lt;name&gt; &lt;ticket | ticket relay URL&gt; [inside]
 *     [freeplay-after=&lt;ms&gt;] [alone-for=&lt;ms&gt;]</pre>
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

    private static final long GIVE_UP_MS = 20_000;
    /** After hearing the other side, keep going this long so our own line is sure to have crossed. */
    private static final long LINGER_MS = 1_000;
    /** After leaving, long enough for the result to be handed in. */
    private static final long RESULT_MS = 600;

    private LiveRoomProbe() {}

    public static void main(String[] args) throws InterruptedException {
        LiveRoomRelayAddress relay = LiveRoomRelayAddress.parse(args[0]).orElseThrow();
        String room = args[1];
        String name = args[2];
        String ticketOrUrl = args[3];
        boolean inside = false;
        long freePlayAfter = -1;
        long aloneFor = -1;
        for (int i = 4; i < args.length; i++) {
            if (args[i].equals("inside")) inside = true;
            else if (args[i].startsWith("freeplay-after=")) freePlayAfter = Long.parseLong(args[i].substring(15));
            else if (args[i].startsWith("alone-for=")) aloneFor = Long.parseLong(args[i].substring(10));
        }
        long startedAt = System.currentTimeMillis();
        long freePlayAt = freePlayAfter < 0 ? Long.MAX_VALUE : startedAt + freePlayAfter;
        boolean[] matched = {false};
        boolean[] heard = {false};
        boolean[] said = {false};
        LiveRoomConnection connection = new LiveRoomConnection(relay);
        ConcurrentLinkedQueue<Runnable> server = new ConcurrentLinkedQueue<>();
        LiveRoomListener listener = new LiveRoomListener() {
            @Override public void onLookup(LiveRoomLookup changed) {
                String why = changed.reason().isEmpty() ? "" : " (" + changed.reason() + ")";
                System.out.println(name + " STATE " + changed.state() + why);
                if (changed.state().matched()) {
                    matched[0] = true;
                    System.out.println(name + " PEERS " + changed.session().peers().stream()
                        .map(peer -> peer.name()).toList());
                }
            }

            @Override public void onPeerEvent(LiveRoomSession session, LiveRoomEvent event, int number) {
                if (event instanceof LiveRoomEvent.Chat chat) {
                    System.out.println(name + " HEARD " + chat.text());
                    heard[0] = true;
                }
            }
        };
        // This world's rules: Ranked, until the moment it is told to turn Free Play.
        LiveRoomGatedLookup gated = new LiveRoomGatedLookup(room, () -> System.currentTimeMillis() >= freePlayAt
            ? LiveRoomGates.Verdict.FREE_PLAY : LiveRoomGates.Verdict.ALLOWED, listener);
        LiveRoomTicketedLookup.Link link = new LiveRoomTicketedLookup.Link() {
            @Override public LiveRoomLookup open(String ticket, LiveRoomListener to) {
                return connection.lookup(new LiveRoomRequest(room, "probe-build", LiveRoomStrength.carriage(1),
                    List.of(UUID.randomUUID()), ticket, gated::allowed), to);
            }

            @Override public void renew(LiveRoomLookup open, String ticket) { connection.renew(open, ticket); }

            @Override public boolean ticketRanOut(LiveRoomLookup ended) { return connection.ticketRanOut(ended); }
        };
        LiveRoomTicketedLookup[] ticketed = {null};
        LiveRoomLookup lookup = gated;
        if (ticketOrUrl.startsWith("http://") || ticketOrUrl.startsWith("https://")) {
            LiveRoomTicketFetcher fetcher = LiveRoomTicketFetcher.overHttp();
            UUID player = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
            gated.start((allowed, to) -> ticketed[0] = new LiveRoomTicketedLookup(room,
                wanted -> fetcher.fetch(ticketOrUrl, player, name, refused -> CompletableFuture.completedFuture("probe-proof"), wanted),
                gated::refusal, link, server::add, System::currentTimeMillis, to).start());
        } else {
            String ticket = LiveRoomTicket.usable(ticketOrUrl).orElseThrow(() -> new IllegalArgumentException("not a ticket"));
            gated.start((allowed, to) -> link.open(ticket, to));
        }
        lookup.inside(inside);
        long end = aloneFor < 0 ? System.currentTimeMillis() + GIVE_UP_MS : startedAt + aloneFor;
        long heardAt = 0;
        LiveRoomSession session = null;
        while (System.currentTimeMillis() < end) {
            Runnable work;
            while ((work = server.poll()) != null) work.run();
            connection.drain();
            gated.tick();
            if (ticketed[0] != null && !ticketed[0].over()) ticketed[0].tick();
            if (lookup.state() == LiveRoomLookup.State.SOLO) break;
            if (lookup.state().matched() && !said[0]) {
                session = lookup.session();
                said[0] = session.sendEvent(new LiveRoomEvent.Chat(0, "hello from " + name));
            }
            if (heard[0] && heardAt == 0) heardAt = System.currentTimeMillis();
            if (heardAt != 0 && System.currentTimeMillis() - heardAt > LINGER_MS) break;
            Thread.sleep(10);
        }
        if (session != null) {
            session.leave();
            session.sendResult(new RoomResult(1, 0, 0, RoomResult.NOBODY, RoomResult.NOBODY, 1, 0, 0));
            Thread.sleep(RESULT_MS);
        }
        System.out.println(name + " LINK " + connection.status());
        connection.close();
        boolean ok = aloneFor < 0 ? heard[0] && said[0]
            : !matched[0] && !heard[0] && (freePlayAfter < 0 || lookup.state() == LiveRoomLookup.State.GATE_CLOSED);
        System.out.println(name + (ok ? " OK" : " FAILED"));
        System.exit(ok ? 0 : 1);
    }
}
