package games.brennan.dungeontrain.event;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.Comparator;

/**
 * Tells a player what became of the Live Eyes they just picked up or bought ({@link LiveHeadpieceLootGate}),
 * in one line per pass. The cooldown, someone being live and not being allowed one are hidden rules, so they
 * share a line that names none of them. Live Eyes that become TVs inside a container are never announced:
 * the player only ever sees the TV there.
 */
enum LiveEyeTvNotice {

    /** The new one stayed and the one they carried became a TV (one in the ender chest goes unsaid). */
    SWAPPED(LiveHeadpieceLootGate.KEY_EYE_SWAPPED),
    /** It became a TV: they are wearing theirs, or streaming. */
    WORN("chat.dungeontrain.live.tv_worn"),
    /** It became a TV: another from the same pass was kept. */
    EXTRA(LiveHeadpieceLootGate.KEY_ONE_EYE),
    /** It became a TV for a reason we don't give away. */
    NOT_NOW("chat.dungeontrain.live.tv_not_now");

    final String key;

    LiveEyeTvNotice(String key) {
        this.key = key;
    }

    /** Why one Live Eye became a TV. */
    static LiveEyeTvNotice whyTv(boolean wornOrLive, boolean keptAnother) {
        if (wornOrLive) return WORN;
        return keptAnother ? EXTRA : NOT_NOW;
    }

    /** One line for everything that happened in one pass: the most important (first declared) of {@code notices}. */
    static void tell(ServerPlayer player, Collection<LiveEyeTvNotice> notices) {
        notices.stream().min(Comparator.naturalOrder()).ifPresent(notice ->
            player.sendSystemMessage(Component.translatable(notice.key).withStyle(ChatFormatting.GRAY)));
    }
}
