package games.brennan.dungeontrain.net.relay;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An HTTP/1.1 server on loopback. Each connection gets the next {@link Act} (the last repeats). With
 * {@code keepAlive}, an OK connection stays open for more requests, as the relay's does.
 */
final class FakeRelay implements AutoCloseable {

    /** What the relay does with each connection, in order; the last repeats. */
    enum Act { HANG_UP, OK, FAIL_500 }

    private final ServerSocket server;
    private final boolean keepAlive;
    private final Act[] acts;
    private final AtomicInteger connections = new AtomicInteger();
    private final AtomicInteger requests = new AtomicInteger();

    FakeRelay(boolean keepAlive, Act... acts) throws IOException {
        this.keepAlive = keepAlive;
        this.acts = acts;
        this.server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        Thread t = new Thread(this::accept, "fake-live-relay");
        t.setDaemon(true);
        t.start();
    }

    int port() {
        return server.getLocalPort();
    }

    int connections() {
        return connections.get();
    }

    int requests() {
        return requests.get();
    }

    private void accept() {
        while (!server.isClosed()) {
            try {
                Socket s = server.accept();
                Act act = acts[Math.min(connections.getAndIncrement(), acts.length - 1)];
                Thread t = new Thread(() -> serve(s, act), "fake-live-relay-conn");
                t.setDaemon(true);
                t.start();
            } catch (IOException e) {
                // closed by the test
            }
        }
    }

    private void serve(Socket s, Act act) {
        try (s) {
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            OutputStream o = s.getOutputStream();
            do {
                String requestLine = readRequest(in);
                if (requestLine == null) return; // the client closed the connection
                requests.incrementAndGet();
                if (act == Act.HANG_UP) return; // closed with no reply: the dead keep-alive socket
                String json = act == Act.OK ? "{\"ok\":true}" : "{\"error\":\"boom\"}";
                String status = act == Act.OK ? "200 OK" : "500 Internal Server Error";
                byte[] out = json.getBytes(StandardCharsets.UTF_8);
                o.write(("HTTP/1.1 " + status + "\r\nContent-Type: application/json\r\nContent-Length: " + out.length
                    + (keepAlive ? "" : "\r\nConnection: close") + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                o.write(out);
                o.flush();
            } while (keepAlive && act == Act.OK);
        } catch (IOException e) {
            // the client went away
        }
    }

    /** Reads one request (headers, and a body when it has a Content-Length); its request line, or null at the end. */
    private static String readRequest(BufferedReader in) throws IOException {
        String requestLine = in.readLine();
        if (requestLine == null) return null;
        int length = 0;
        String line = in.readLine();
        while (line != null && !line.isEmpty()) {
            if (line.toLowerCase().startsWith("content-length:")) length = Integer.parseInt(line.substring(15).trim());
            line = in.readLine();
        }
        char[] buf = new char[length];
        int read = 0;
        while (read < length) {
            int r = in.read(buf, read, length - read);
            if (r < 0) break;
            read += r;
        }
        return requestLine;
    }

    @Override
    public void close() throws IOException {
        server.close();
    }
}
