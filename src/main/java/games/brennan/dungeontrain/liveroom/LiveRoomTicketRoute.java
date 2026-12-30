package games.brennan.dungeontrain.liveroom;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.Optional;
import java.util.UUID;

/**
 * The website relay's room ticket call, as text in and text out: what is asked, and what each answer
 * means. {@code POST <base>/live-room/ticket} with {@code { uuid, name, serverId }}, where
 * {@code serverId} is the player's proof, as on every other proven call.
 *
 * <p>Plain Java with no network: {@link LiveRoomTicketFetcher} does the asking.</p>
 */
public final class LiveRoomTicketRoute {

    public static final String PATH = "/live-room/ticket";

    /** The relay hands a player one ticket per 20 s; used when a busy answer does not say how long. */
    static final int DEFAULT_BUSY_SECONDS = 20;
    /** Never wait longer than this on the relay's word. */
    static final int MOST_BUSY_SECONDS = 30;
    /** A ticket is good for 5 minutes; one dated further ahead than the live relay accepts is not ours. */
    static final long MOST_LIFE_MS = 15 * 60_000L;
    /** Ask for the next ticket this long before the one in use runs out. */
    static final long RENEW_EARLY_MS = 60_000L;
    /** Never renew sooner than this after a ticket arrived, whatever the two clocks say. */
    static final long LEAST_RENEW_MS = 30_000L;

    /** What the relay said. */
    public sealed interface Answer permits Issued, NotAllowed, Closed, Busy, TryLater, Refused {}

    /** A ticket, and when it stops working (the relay's clock, unix ms). */
    public record Issued(String ticket, long expiresAtMs) implements Answer {
        /** Without the ticket: it must never reach a log. */
        @Override public String toString() {
            return "Issued[expiresAtMs=" + expiresAtMs + "]";
        }
    }

    /** 403: the relay does not take this player's proof. */
    public record NotAllowed() implements Answer {}

    /** 404 or 405: live rooms are not open on this relay (or it is too old to know them). */
    public record Closed() implements Answer {}

    /** 429: asked too soon. Ask again after {@code waitSeconds}. */
    public record Busy(int waitSeconds) implements Answer {}

    /** No answer, a timeout, or a 5xx: the relay may answer if asked again. */
    public record TryLater(int status) implements Answer {}

    /** Anything else, a version this build is too old or too new for included: asking again will not help. */
    public record Refused(int status, String error) implements Answer {}

    private LiveRoomTicketRoute() {}

    /** The request body. Uuids go bare, as every relay call sends them. */
    public static String body(UUID uuid, String name, String proof) {
        JsonObject body = new JsonObject();
        body.addProperty("uuid", uuid.toString().replace("-", ""));
        body.addProperty("name", name);
        body.addProperty("serverId", proof);
        return body.toString();
    }

    /**
     * Read one answer.
     *
     * @param status     the HTTP status, or 0 when nothing came back
     * @param body       the answer's text, may be null
     * @param retryAfter the {@code Retry-After} header, may be null
     */
    public static Answer read(int status, String body, String retryAfter) {
        if (status == 0 || status / 100 == 5) return new TryLater(status);
        if (status == 403) return new NotAllowed();
        if (status == 404 || status == 405) return new Closed();
        if (status == 429) return new Busy(busySeconds(retryAfter));
        JsonObject json = object(body);
        if (status / 100 != 2) return new Refused(status, text(json, "error"));
        if (json == null || !flag(json, "ok")) return new Refused(status, "not an ok answer");
        Optional<String> ticket = LiveRoomTicket.usable(text(json, "ticket"));
        long expiresAt = number(json, "expiresAt");
        if (ticket.isEmpty() || expiresAt <= 0) return new Refused(status, "no usable ticket in the answer");
        return new Issued(ticket.get(), expiresAt);
    }

    /**
     * How long after a ticket arrives to ask for the next one: a minute before it runs out, by the
     * relay's own date, but never under 30 s (two clocks that disagree must not make a loop).
     */
    public static long renewAfterMs(long nowMs, long expiresAtMs) {
        long life = Math.min(MOST_LIFE_MS, expiresAtMs - nowMs);
        return Math.max(LEAST_RENEW_MS, life - RENEW_EARLY_MS);
    }

    private static int busySeconds(String retryAfter) {
        int seconds = DEFAULT_BUSY_SECONDS;
        if (retryAfter != null) {
            try {
                seconds = Integer.parseInt(retryAfter.trim());
            } catch (NumberFormatException notSeconds) {
                // A date, or nothing readable: the default stands.
            }
        }
        return Math.max(1, Math.min(MOST_BUSY_SECONDS, seconds));
    }

    private static JsonObject object(String body) {
        if (body == null || body.isEmpty()) return null;
        try {
            JsonElement root = JsonParser.parseString(body);
            return root.isJsonObject() ? root.getAsJsonObject() : null;
        } catch (RuntimeException notJson) {
            return null;
        }
    }

    private static boolean flag(JsonObject json, String key) {
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
    }

    private static String text(JsonObject json, String key) {
        if (json == null) return "";
        JsonElement value = json.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : "";
    }

    private static long number(JsonObject json, String key) {
        JsonElement value = json.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return 0;
        try {
            return value.getAsLong();
        } catch (RuntimeException notWhole) {
            return 0;
        }
    }
}
