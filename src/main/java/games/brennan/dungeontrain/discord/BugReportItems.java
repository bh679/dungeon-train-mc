package games.brennan.dungeontrain.discord;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.discord.DeathField;
import games.brennan.dungeontrain.net.BugReportLogsPacket.LogBlob;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

/**
 * The items a player picked for a {@code /bug} report. They arrive ({@code BugReportItemsPacket}) just before the
 * survey answer, whose Discord post names them ({@link #withItemsField}); the logs that follow a few seconds later
 * carry their full data as {@value #FILE} ({@link #withItemsFile}).
 *
 * <p>Each step takes the items on, so they reach one answer and one upload only. An answer that brings no items
 * clears any left waiting for logs, so an earlier report's items never join a later one. Server thread only in
 * practice; synchronized so tests and stray callers stay safe.</p>
 */
public final class BugReportItems {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final String FILE = "items.txt.gz";
    /** The Discord field's name. English, as every other field of the post. */
    static final String FIELD = "Items";
    /** Discord's limit on an embed field's value. */
    static final int MAX_FIELD = 1024;
    private static final int MAX_NAME = 60;
    /** Cap on the data file before gzip: a few packed shulker boxes fit whole. */
    static final int MAX_FILE_CHARS = 512 * 1024;
    /** How long picked items wait for their answer, which is sent right behind them. */
    static final long ANSWER_WINDOW_MS = 30 * 1000L;

    private record Held(List<ItemStack> items, long atMs) {
        boolean fresh(long now, long window) {
            return now >= atMs && now - atMs <= window;
        }
    }

    private static final Map<UUID, Held> FOR_ANSWER = new HashMap<>();
    private static final Map<UUID, Held> FOR_LOGS = new HashMap<>();

    private BugReportItems() {}

    /** The items just picked by {@code player}, held for the answer behind them. */
    public static void hold(UUID player, List<ItemStack> items) {
        hold(player, items, System.currentTimeMillis());
    }

    static synchronized void hold(UUID player, List<ItemStack> items, long now) {
        if (items.isEmpty()) FOR_ANSWER.remove(player);
        else FOR_ANSWER.put(player, new Held(items.stream().map(ItemStack::copy).toList(), now));
    }

    /**
     * The items for the answer being recorded, passed on to its logs; none unless it is a bug report
     * ({@code report}: {@link SurveyAnswerReportId#sendsLogs}).
     */
    static synchronized List<ItemStack> takeForAnswer(UUID player, boolean report, long now) {
        if (!report) return List.of(); // another survey question: leave the bug report's items alone
        Held held = FOR_ANSWER.remove(player);
        if (held == null || !held.fresh(now, ANSWER_WINDOW_MS)) {
            FOR_LOGS.remove(player);
            return List.of();
        }
        FOR_LOGS.put(player, new Held(held.items(), now));
        return held.items();
    }

    static synchronized List<ItemStack> takeForLogs(UUID player, long now) {
        Held held = FOR_LOGS.remove(player);
        return held != null && held.fresh(now, BugReportIdPairing.WINDOW_MS) ? held.items() : List.of();
    }

    /** The answer's Discord {@code fields} with an "Items" line when the player picked some; a new list. */
    public static List<DeathField> withItemsField(ServerPlayer player, List<DeathField> fields) {
        try {
            List<ItemStack> items = takeForAnswer(player.getUUID(), SurveyAnswerReportId.current() != null,
                System.currentTimeMillis());
            if (items.isEmpty()) return fields;
            List<DeathField> out = new ArrayList<>(fields);
            out.add(new DeathField(FIELD, line(items.stream().map(BugReportItems::label).toList())));
            return out;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Bug report items could not be listed: {}", e.toString());
            return fields;
        }
    }

    /** {@code logs} with the picked items' data file added, or as they are when there are none. */
    public static List<LogBlob> withItemsFile(ServerPlayer player, List<LogBlob> logs) {
        try {
            List<ItemStack> items = takeForLogs(player.getUUID(), System.currentTimeMillis());
            if (items.isEmpty()) return logs;
            List<LogBlob> out = new ArrayList<>(logs == null ? List.of() : logs);
            out.add(new LogBlob(FILE, gzip(describe(items, player.registryAccess()))));
            return List.copyOf(out);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Bug report items could not be attached: {}", e.toString());
            return logs;
        }
    }

    /** "Golden Apple x3": the item's name, safe for Discord, with its count when more than one. */
    static String label(ItemStack stack) {
        return label(stack.getHoverName().getString(), stack.getCount());
    }

    static String label(String rawName, int count) {
        String name = rawName.replaceAll("\\s+", " ").trim();
        if (name.codePointCount(0, name.length()) > MAX_NAME) {
            name = name.substring(0, name.offsetByCodePoints(0, MAX_NAME)) + "…";
        }
        return DiscordMarkdown.escape(name) + (count > 1 ? " x" + count : "");
    }

    /** The labels on one line, whole ones only, ending "+N more" when Discord's limit cuts the list. Pure. */
    static String line(List<String> labels) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < labels.size(); i++) {
            String next = (i == 0 ? "" : ", ") + labels.get(i);
            String more = ", +" + (labels.size() - i) + " more";
            int tail = i == labels.size() - 1 ? 0 : more.length();
            if (sb.length() + next.length() + tail > MAX_FIELD) return sb.append(more).toString();
            sb.append(next);
        }
        return sb.toString();
    }

    /** One line per item: name, count, id, then everything on it as saved data. */
    static String describe(List<ItemStack> items, HolderLookup.Provider registries) {
        StringBuilder sb = new StringBuilder();
        for (ItemStack s : items) {
            sb.append(s.getHoverName().getString().replaceAll("\\s+", " ")).append(" x").append(s.getCount())
                .append(" (").append(BuiltInRegistries.ITEM.getKey(s.getItem())).append(")\n  ")
                .append(s.save(registries)).append("\n\n");
        }
        if (sb.length() <= MAX_FILE_CHARS) return sb.toString();
        return sb.substring(0, MAX_FILE_CHARS) + "\n(cut: too much data)\n";
    }

    private static byte[] gzip(String text) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    /** Test hook. */
    static synchronized void clear() {
        FOR_ANSWER.clear();
        FOR_LOGS.clear();
    }
}
