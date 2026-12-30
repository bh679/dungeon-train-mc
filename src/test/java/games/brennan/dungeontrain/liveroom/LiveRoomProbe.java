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
 * <pre>java … LiveRoomProbe &lt;host:port&gt; &lt;room&gt; &lt;name&gt; &lt;ticket | ticket relay URL&gt; [inside]</pre>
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
        boolean inside = args.length > 4 && args[4].equals("inside");
        boolean[] heard = {false};
        boolean[] said = {false};
        LiveRoomConnection connection = new LiveRoomConnection(relay);
        ConcurrentLinkedQueue<Runnable> server = new ConcurrentLinkedQueue<>();
        LiveRoomListener listener = new LiveRoomListener() {
            @Override public void onLookup(LiveRoomLookup changed) {
                String why = changed.reason().isEmpty() ? "" : " (" + changed.reason() + ")";
                System.out.println(name + " STATE " + changed.state() + why);
                if (changed.state().matched()) {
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
        LiveRoomTicketedLookup.Link link = new LiveRoomTicketedLookup.Link() {
            @Override public LiveRoomLookup open(String ticket, LiveRoomListener to) {
                return connection.lookup(new LiveRoomRequest(room, "probe-build", false, 1, List.of(UUID.randomUUID()), ticket), to);
            }

            @Override public void renew(LiveRoomLookup open, String ticket) { connection.renew(open, ticket); }

            @Override public boolean ticketRanOut(LiveRoomLookup ended) { return connection.ticketRanOut(ended); }
        };
        LiveRoomTicketedLookup ticketed = null;
        LiveRoomLookup lookup;
        if (ticketOrUrl.startsWith("http://") || ticketOrUrl.startsWith("https://")) {
            LiveRoomTicketFetcher fetcher = LiveRoomTicketFetcher.overHttp();
            UUID player = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
            ticketed = new LiveRoomTicketedLookup(room,
                wanted -> fetcher.fetch(ticketOrUrl, player, name, refused -> CompletableFuture.completedFuture("probe-proof"), wanted),
                () -> null, link, server::add, System::currentTimeMillis, listener).start();
            lookup = ticketed;
        } else {
            lookup = link.open(LiveRoomTicket.usable(ticketOrUrl).orElseThrow(() -> new IllegalArgumentException("not a ticket")), listener);
        }
        lookup.inside(inside);
        long end = System.currentTimeMillis() + GIVE_UP_MS;
        long heardAt = 0;
        LiveRoomSession session = null;
        while (System.currentTimeMillis() < end) {
            Runnable work;
            while ((work = server.poll()) != null) work.run();
            if (ticketed != null) ticketed.tick();
            connection.drain();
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
        boolean ok = heard[0] && said[0];
        System.out.println(name + (ok ? " OK" : " FAILED"));
        System.exit(ok ? 0 : 1);
    }
}
