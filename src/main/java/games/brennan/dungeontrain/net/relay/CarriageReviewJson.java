package games.brennan.dungeontrain.net.relay;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import games.brennan.dungeontrain.builder.relay.ReviewTally;
import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.editor.review.ReviewVote;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the relay's Review Builds answers. Its own class because {@link SharedCarriageClient} holds the
 * calls and is long enough, and so the parsing can be tested without a server.
 *
 * <p>Tolerant field by field, like every other listing: a row missing a field reads as the field's quiet
 * default, and only a row with no id is dropped.</p>
 */
final class CarriageReviewJson {


    private CarriageReviewJson() {}

    /** The rows of a {@code review-queue} answer, or null when it holds no list at all. */
    static List<ReviewRow> rows(JsonObject o) {
        if (o == null || !o.has("carriages") || !o.get("carriages").isJsonArray()) return null;
        List<ReviewRow> out = new ArrayList<>();
        for (JsonElement el : o.getAsJsonArray("carriages")) {
            if (!el.isJsonObject()) continue;
            JsonObject r = el.getAsJsonObject();
            int id = integer(r, "id");
            if (id > 0) out.add(row(id, r));
        }
        return List.copyOf(out);
    }

    private static ReviewRow row(int id, JsonObject r) {
        return new ReviewRow(id, string(r, "kind"), string(r, "subKind"), plain(string(r, "buildName")),
            plain(string(r, "ownerName")), string(r, "stage"),
            integer(r, "l"), integer(r, "h"), integer(r, "w"), number(r, "updatedTs"),
            integer(r, "up"), integer(r, "down"), integer(r, "stars"),
            ReviewVote.of(string(r, "myVote")), bool(r, "myVoteStale"),
            string(r, "myComment"), string(r, "myCommentState"), true);
    }

    /** What reviewers said about one of the player's own builds, off a {@code /carriages/mine} row. */
    static ReviewTally tally(JsonObject r) {
        int up = integer(r, "reviewUp");
        int down = integer(r, "reviewDown");
        int stars = integer(r, "reviewStars");
        return new ReviewTally(up, down, stars, comments(r));
    }

    private static List<ReviewTally.Comment> comments(JsonObject r) {
        if (r == null || !r.has("reviewComments") || !r.get("reviewComments").isJsonArray()) return List.of();
        JsonArray arr = r.getAsJsonArray("reviewComments");
        List<ReviewTally.Comment> out = new ArrayList<>(Math.min(arr.size(), ReviewTally.MAX_COMMENTS));
        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            JsonObject c = el.getAsJsonObject();
            String text = plain(string(c, "text"));
            if (!text.isEmpty()) out.add(new ReviewTally.Comment(plain(string(c, "name")), text, number(c, "ts")));
        }
        return out;
    }

    /** Free of formatting codes and control characters, which would otherwise be drawn as such. */
    private static String plain(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        raw.chars().filter(ch -> ch != '\u00a7' && ch >= ' ' && ch != '\u007f').forEach(ch -> sb.append((char) ch));
        return sb.toString().trim();
    }

    static String string(JsonObject o, String key) {
        return primitive(o, key) ? o.get(key).getAsString() : "";
    }

    static int integer(JsonObject o, String key) {
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, number(o, key)));
    }

    private static long number(JsonObject o, String key) {
        try {
            return primitive(o, key) ? o.get(key).getAsLong() : 0L;
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static boolean bool(JsonObject o, String key) {
        return primitive(o, key) && o.get(key).getAsJsonPrimitive().isBoolean() && o.get(key).getAsBoolean();
    }

    private static boolean primitive(JsonObject o, String key) {
        return o != null && o.has(key) && o.get(key).isJsonPrimitive();
    }
}
