package games.brennan.dungeontrain.hack;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** The chat line answering a hack report: thanks and the policy link, or "try again later" when it wasn't taken. */
public final class HackReportReply {

    public static final String SENT_KEY = "chat.dungeontrain.hack_report.sent";
    /** A report of several items: "%s items". */
    public static final String SENT_MANY_KEY = "chat.dungeontrain.hack_report.sent_many";
    /** Added when some were found hacked inside a container: "%s of them inside". */
    public static final String SENT_INSIDE_KEY = "chat.dungeontrain.hack_report.sent_inside";
    public static final String BUSY_KEY = "chat.dungeontrain.hack_report.busy";
    /** A report with no comment (an older or modified client): say how you got it. */
    public static final String NEED_COMMENT_KEY = "chat.dungeontrain.hack_report.need_comment";
    /** At most one "try again" line a player per this long, so a flood of reports is not a flood of replies. */
    static final long BUSY_EVERY_MS = 60_000L;

    private static final Map<UUID, Long> LAST_BUSY = new ConcurrentHashMap<>();

    private HackReportReply() {}

    public static void send(ServerPlayer player) {
        send(player, null);
    }

    /** The thanks line for {@code outcome}: counts when it carried more than one item or found any inside. */
    public static void send(ServerPlayer player, HackReports.Outcome outcome) {
        if (player == null) return;
        boolean many = outcome != null && (outcome.items() > 1 || outcome.inside() > 0);
        var line = (many ? Component.translatable(SENT_MANY_KEY, outcome.items())
            : Component.translatable(SENT_KEY)).withStyle(ChatFormatting.GREEN);
        if (many && outcome.inside() > 0) {
            line.append(" ").append(Component.translatable(SENT_INSIDE_KEY, outcome.inside()));
        }
        // The policy page goes up with the relay's hack reports; until the relay answers, no dead link.
        if (HackReports.relayLive()) line.append(" ").append(HackPolicyLink.link());
        player.sendSystemMessage(line);
    }

    /** A report was not taken (over the limits): say so, at most once a minute per player. */
    public static void sendBusy(ServerPlayer player) {
        if (player == null || !busyDue(player.getUUID(), System.currentTimeMillis())) return;
        player.sendSystemMessage(Component.translatable(BUSY_KEY).withStyle(ChatFormatting.GRAY));
    }

    /** A report came without the comment every report needs: tell the player, nothing was sent. */
    public static void sendNeedComment(ServerPlayer player) {
        if (player == null) return;
        player.sendSystemMessage(Component.translatable(NEED_COMMENT_KEY).withStyle(ChatFormatting.RED));
    }

    /** True (and remembered) when {@code player} may be sent the busy line at {@code nowMs}. */
    static boolean busyDue(UUID player, long nowMs) {
        if (player == null) return false;
        boolean[] due = {false};
        LAST_BUSY.compute(player, (u, last) -> {
            if (last == null || nowMs - last >= BUSY_EVERY_MS || nowMs < last) {
                due[0] = true;
                return nowMs;
            }
            return last;
        });
        if (LAST_BUSY.size() > 1024) LAST_BUSY.entrySet().removeIf(e -> nowMs - e.getValue() >= BUSY_EVERY_MS);
        return due[0];
    }
}
