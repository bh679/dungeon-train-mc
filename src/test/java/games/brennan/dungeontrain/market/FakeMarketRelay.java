package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * The relay's world rules (dp-relay {@code market.js} mutate/advanceWorld) over HTTP: a repeated key gets the
 * first answer before anything is checked, then the world's run and counter are. Counts how often each key ran.
 */
final class FakeMarketRelay implements AutoCloseable {

    private record World(long counter, boolean closed, String run) {}

    private final HttpServer http;
    private final Map<String, World> worlds = new HashMap<>();
    private final Map<String, String> answers = new HashMap<>();
    private final Map<String, Integer> ran = new HashMap<>();
    /** The next request runs, but its answer is lost. */
    volatile boolean loseNextAnswer;
    /** The next request never arrives. */
    volatile boolean loseNextRequest;
    /** What a request that runs is answered with. */
    volatile String refusal;

    FakeMarketRelay() throws IOException {
        http = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        http.createContext("/", x -> {
            JsonObject body = JsonParser.parseString(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            boolean dropped = loseNextRequest;
            loseNextRequest = false;
            String answer = dropped ? "" : handle(body);
            boolean lost = dropped || loseNextAnswer;
            loseNextAnswer = false;
            int status = lost ? 502 : answer.contains("error") ? 409 : 200;
            byte[] out = (lost ? "{}" : answer).getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(status, out.length);
            x.getResponseBody().write(out);
            x.close();
        });
        http.start();
    }

    private synchronized String handle(JsonObject b) {
        String idem = b.get("idem").getAsString();
        if (answers.containsKey(idem)) return answers.get(idem);
        if (!advance(b.getAsJsonObject("world"))) return "{\"error\":\"world_closed\"}";
        ran.merge(idem, 1, Integer::sum);
        String r = refusal;
        String answer = r == null ? "{\"ok\":true}" : "{\"error\":\"" + r + "\"}";
        answers.put(idem, answer);
        return answer;
    }

    private boolean advance(JsonObject w) {
        String id = w.get("id").getAsString();
        long counter = w.get("counter").getAsLong();
        String run = w.has("run") ? w.get("run").getAsString() : null;
        World row = worlds.get(id);
        if (row == null) {
            worlds.put(id, new World(counter, false, run));
            return true;
        }
        if (row.closed()) return false;
        if (!java.util.Objects.equals(run, row.run()) && (run == null || w.get("base").getAsLong() < row.counter())) return false;
        boolean rose = counter > row.counter();
        worlds.put(id, new World(rose ? counter : row.counter(), !rose, rose ? run : row.run()));
        return rose;
    }

    String url() {
        return "http://127.0.0.1:" + http.getAddress().getPort();
    }

    synchronized int timesRun(String idem) {
        return ran.getOrDefault(idem, 0);
    }

    @Override
    public void close() {
        http.stop(0);
    }
}
