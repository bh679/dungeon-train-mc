package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.net.relay.LiveFeedClient.StreamerDeath;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * The word that the streamer died ({@code /live/died/mark}), held until it can say how. The server ends the stream from
 * its death event, just ahead of the packet with the death message, so the message lands a moment later. Without one
 * after {@link #MAX_WAIT_TICKS} the mark goes out alone. Render thread; pure but for the state.
 */
final class LiveDeathMark {

    static final int MAX_WAIT_TICKS = 20;

    private final Supplier<StreamerDeath> message;
    private final BiConsumer<String, StreamerDeath> send;
    @Nullable private String token;
    private int waited;

    /** {@code message} hands over the death message once it is here, else null; {@code send} gets the token and it. */
    LiveDeathMark(Supplier<StreamerDeath> message, BiConsumer<String, StreamerDeath> send) {
        this.message = message;
        this.send = send;
    }

    void begin(String token) {
        this.token = token;
        waited = 0;
        tick();
    }

    void tick() {
        if (token == null) return;
        StreamerDeath death = message.get();
        if (death == null && waited++ < MAX_WAIT_TICKS) return;
        send(death);
    }

    /** The stream is ending: say what is known now. */
    void flush() {
        if (token != null) send(message.get());
    }

    private void send(@Nullable StreamerDeath death) {
        String t = token;
        token = null;
        send.accept(t, death);
    }
}
