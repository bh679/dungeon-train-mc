package games.brennan.dungeontrain.train.visits;

import games.brennan.dungeontrain.block.engine.EngineMenu;
import net.minecraft.network.RegistryFriendlyByteBuf;

import java.util.ArrayList;
import java.util.List;

/**
 * One line of the Logbook as the engine screen gets it: who, when, the coal they added and what they are
 * remembered for. Uuids stay on the server; the reader is only told which line is their own.
 *
 * @param name "" for a player who has not agreed to be named to other worlds
 */
public record LogbookEntry(long ts, String name, boolean mine, int fuel, VisitSentence sentence) {

    private static final int MAX_ID_LENGTH = 64;

    /** {@code lines} as they go to their reader. A name another world sent is checked like the placer's. */
    public static List<LogbookEntry> all(List<VisitLog.Line> lines) {
        return lines.stream().map(l -> new LogbookEntry(l.visit().ts(), EngineMenu.clampName(l.visit().name()), l.mine(),
                l.visit().fuel(), VisitSentence.of(l.visit()))).toList();
    }

    public static void writeAll(RegistryFriendlyByteBuf buf, List<LogbookEntry> entries) {
        // The newest, should there ever be more than the screen's packet is sized for.
        List<LogbookEntry> sent = entries.subList(Math.max(0, entries.size() - VisitRecord.MAX_VISITS), entries.size());
        buf.writeVarInt(sent.size());
        for (LogbookEntry e : sent) {
            buf.writeLong(e.ts());
            buf.writeUtf(e.name(), EngineMenu.MAX_NAME_LENGTH);
            buf.writeBoolean(e.mine());
            buf.writeVarInt(e.fuel());
            buf.writeEnum(e.sentence().kind());
            buf.writeUtf(e.sentence().subject(), MAX_ID_LENGTH);
        }
    }

    public static List<LogbookEntry> readAll(RegistryFriendlyByteBuf buf) {
        int count = Math.min(buf.readVarInt(), VisitRecord.MAX_VISITS);
        List<LogbookEntry> out = new ArrayList<>(Math.max(0, count));
        for (int i = 0; i < count; i++) {
            out.add(new LogbookEntry(buf.readLong(), buf.readUtf(EngineMenu.MAX_NAME_LENGTH), buf.readBoolean(), buf.readVarInt(),
                    new VisitSentence(buf.readEnum(VisitSentence.Kind.class), buf.readUtf(MAX_ID_LENGTH))));
        }
        return List.copyOf(out);
    }
}
