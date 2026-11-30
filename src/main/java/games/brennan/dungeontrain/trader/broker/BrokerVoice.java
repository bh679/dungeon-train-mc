package games.brennan.dungeontrain.trader.broker;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;

/** What a broker says, as a chat line to one player: "Name: line". */
public final class BrokerVoice {

    /** Lang keys, {@code dungeontrain.broker.line.<line>}. */
    public enum Line {
        GREET_1, GREET_2, GREET_3,
        NEWS,
        VISIT_END,
        SALE,
        NO_BUSINESS,
        HIT;

        public String key() {
            return "dungeontrain.broker.line." + name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private BrokerVoice() {}

    public static void say(ServerPlayer player, BrokerEntity broker, Line line) {
        player.sendSystemMessage(Component.literal(broker.brokerName() + ": ").withStyle(ChatFormatting.GOLD)
            .append(Component.translatable(line.key()).withStyle(ChatFormatting.WHITE)));
    }

    public static Line greeting(RandomSource random) {
        return switch (random.nextInt(3)) {
            case 0 -> Line.GREET_1;
            case 1 -> Line.GREET_2;
            default -> Line.GREET_3;
        };
    }
}
