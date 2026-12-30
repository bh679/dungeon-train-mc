package games.brennan.dungeontrain.client.archivebot;

/** A row of small squares, one for each level: filled while it is kept, an outline once it goes. */
final class ArchivePips {

    private ArchivePips() {}

    static int width(int count, int size) {
        return count <= 0 ? 0 : count * (size + 1) - 1;
    }

    static void draw(ArchiveCanvas c, int x, int y, int size, int count, int filled, int colour) {
        for (int i = 0; i < count; i++) {
            int px = x + i * (size + 1);
            if (i < filled) c.fill(px, y, size, size, colour);
            else c.box(px, y, size, size, colour);
        }
    }
}
