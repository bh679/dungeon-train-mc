package games.brennan.dungeontrain.hack;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** The chat line answering a hack report: thanks, and the policy link. */
public final class HackReportReply {

    public static final String SENT_KEY = "chat.dungeontrain.hack_report.sent";

    private HackReportReply() {}

    public static void send(ServerPlayer player) {
        if (player == null) return;
        player.sendSystemMessage(Component.translatable(SENT_KEY).withStyle(ChatFormatting.GREEN)
            .append(" ").append(HackPolicyLink.link()));
    }
}
