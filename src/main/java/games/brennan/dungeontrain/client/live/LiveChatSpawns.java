package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.chat.ChatSpawn;
import games.brennan.dungeontrain.client.chat.emoji.EmojiIndex;
import games.brennan.dungeontrain.net.LiveChatSpawnPacket;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.ChatLine;
import games.brennan.dungeontrain.net.relay.LiveFeedClient.Source;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/** An emoji in the streamer's Live chat that turns up on their train: what their client tells the server. */
final class LiveChatSpawns {

    private LiveChatSpawns() {}

    /** What {@code line} asks for, or null when it asks for nothing. */
    @Nullable
    static LiveChatSpawnPacket of(ChatLine line) {
        ChatSpawn spawn = ChatSpawn.firstIn(line.content(), EmojiIndex.get()::shortcode);
        return spawn == null ? null : new LiveChatSpawnPacket(senderKey(line), name(line), spawn);
    }

    /** One person: their Minecraft account, or their name on the platform they wrote from. */
    static String senderKey(ChatLine line) {
        if (line.uuid() != null && !line.uuid().isBlank()) return LiveChatSpawnPacket.clip(line.uuid());
        String source = line.sourceId() != null ? line.sourceId() : line.source().name();
        return LiveChatSpawnPacket.clip((source + ":" + line.author()).toLowerCase(Locale.ROOT));
    }

    /** The name over it; empty for a Twitch or Kick newcomer, since those platforms are full of bots. */
    static String name(ChatLine line) {
        boolean judged = line.source() == Source.TWITCH || line.source() == Source.KICK;
        return judged && !line.known() ? "" : LiveChatSpawnPacket.clip(line.author());
    }
}
