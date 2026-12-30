package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import java.util.List;
import java.util.UUID;

/**
 * One "world" with no game around it, for {@code scripts/liveroom/two-world-check.sh}: looks for a
 * room on a relay, says a line once matched, prints what it hears, and exits 0 when it has both been
 * matched and heard the other side.
 *
 * <pre>java … LiveRoomProbe &lt;host:port&gt; &lt;room&gt; &lt;name&gt;</pre>
 */
public final class LiveRoomProbe {

    private static final long GIVE_UP_MS = 20_000;
    /** After hearing the other side, keep going this long so our own line is sure to have crossed. */
    private static final long LINGER_MS = 1_000;

    private LiveRoomProbe() {}

    public static void main(String[] args) throws InterruptedException {
        LiveRoomRelayAddress relay = LiveRoomRelayAddress.parse(args[0]).orElseThrow();
        String room = args[1];
        String name = args[2];
        boolean[] heard = {false};
        boolean[] said = {false};
        LiveRoomConnection connection = new LiveRoomConnection(relay);
        LiveRoomLookup lookup = connection.lookup(
            new LiveRoomRequest(room, "probe-build", false, 1, List.of(UUID.randomUUID())),
            new LiveRoomListener() {
                @Override public void onLookup(LiveRoomLookup changed) {
                    System.out.println(name + " STATE " + changed.state());
                }

                @Override public void onPeerEvent(LiveRoomSession session, LiveRoomEvent event, int number) {
                    if (event instanceof LiveRoomEvent.Chat chat) {
                        System.out.println(name + " HEARD " + chat.text());
                        heard[0] = true;
                    }
                }
            });
        long end = System.currentTimeMillis() + GIVE_UP_MS;
        long heardAt = 0;
        while (System.currentTimeMillis() < end) {
            connection.drain();
            if (lookup.state().matched() && !said[0]) {
                said[0] = lookup.session().sendEvent(new LiveRoomEvent.Chat(0, "hello from " + name));
            }
            if (heard[0] && heardAt == 0) heardAt = System.currentTimeMillis();
            if (heardAt != 0 && System.currentTimeMillis() - heardAt > LINGER_MS) break;
            Thread.sleep(10);
        }
        connection.close();
        boolean ok = heard[0] && said[0];
        System.out.println(name + (ok ? " OK" : " FAILED"));
        System.exit(ok ? 0 : 1);
    }
}
