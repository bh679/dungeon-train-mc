package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tells someone building past the edge of their tribute room that it won't be saved. What they place still
 * goes down; the line shows above the hotbar, at most once every two minutes for each player.
 */
public final class TributeRoomEdgeNotice {

    static final long EVERY_MS = 2 * 60_000L;

    private static final Map<UUID, Long> LAST_MS = new ConcurrentHashMap<>();

    private TributeRoomEdgeNotice() {}

    /** Whether it may show again: never shown yet ({@code last} null), or two minutes ago or more. Pure. */
    static boolean due(@Nullable Long last, long now) {
        return last == null || now - last >= EVERY_MS;
    }

    public static void say(ServerPlayer player) {
        long now = Util.getMillis();
        if (!due(LAST_MS.get(player.getUUID()), now)) return;
        LAST_MS.put(player.getUUID(), now);
        player.displayClientMessage(Component.translatable("chat.dungeontrain.tribute_room.room_ends")
            .withStyle(ChatFormatting.GRAY), true);
    }

    public static void clear() {
        LAST_MS.clear();
    }
}
