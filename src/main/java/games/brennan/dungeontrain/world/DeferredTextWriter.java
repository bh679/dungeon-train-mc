package games.brennan.dungeontrain.world;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.StringWriter;
import java.util.function.Consumer;

/** Holds the text written to it and hands it over, once, when closed. */
public final class DeferredTextWriter extends BufferedWriter {

    private final StringWriter text;
    private final Consumer<String> whenClosed;
    private boolean closed;

    public DeferredTextWriter(Consumer<String> whenClosed) {
        this(new StringWriter(), whenClosed);
    }

    private DeferredTextWriter(StringWriter text, Consumer<String> whenClosed) {
        super(text);
        this.text = text;
        this.whenClosed = whenClosed;
    }

    @Override
    public void close() throws IOException {
        if (closed) return;
        closed = true;
        super.close();
        whenClosed.accept(text.toString());
    }
}
