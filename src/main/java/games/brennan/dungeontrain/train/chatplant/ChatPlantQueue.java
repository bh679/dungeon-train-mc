package games.brennan.dungeontrain.train.chatplant;

import games.brennan.dungeontrain.chat.ChatSpawn;
import games.brennan.dungeontrain.net.LiveChatPlantsPacket;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/** One streamer's chat plants: each sender has one, waiting for a spot or standing until the streamer has passed it. */
final class ChatPlantQueue {

    /** Senders with a plant at once; more are ignored until one is passed. */
    static final int MAX = LiveChatPlantsPacket.MAX_WAITING;

    /** What {@code sender} asked for, and where it went. */
    record Entry(String sender, String name, ChatSpawn spawn, @Nullable Standing standing) {}

    /**
     * @param dir   the way the streamer was travelling, +1 or -1
     * @param alive an animal, which may wander off
     */
    record Standing(UUID train, int anchor, int dir, BlockPos pos, boolean alive) {

        /** Whether a streamer at plot x {@code x} in the group {@code anchor} of {@code train} has gone by, or left. */
        boolean passedBy(UUID train, int anchor, double x) {
            if (!this.train.equals(train)) return true;
            if (anchor != this.anchor) return dir * (anchor - this.anchor) > 0;
            return dir * (x - (pos.getX() + 0.5)) > 1.0;
        }
    }

    private final Map<String, Entry> bySender = new LinkedHashMap<>();

    /** Whether it was taken; ignored while the sender's last one is waiting or not passed yet. */
    boolean offer(String sender, String name, ChatSpawn spawn) {
        if (sender.isBlank() || bySender.size() >= MAX || bySender.containsKey(sender)) return false;
        bySender.put(sender, new Entry(sender, name, spawn, null));
        return true;
    }

    /** Longest waiting first. */
    List<Entry> waiting() {
        return bySender.values().stream().filter(e -> e.standing() == null).toList();
    }

    /** Everyone who may not send another yet. */
    List<String> senders() {
        return List.copyOf(bySender.keySet());
    }

    void planted(Entry entry, Standing at) {
        bySender.put(entry.sender(), new Entry(entry.sender(), entry.name(), entry.spawn(), at));
    }

    /** Let the senders of every standing plant that is {@code over} send again. Returns whether there were any. */
    boolean release(Predicate<Standing> over) {
        return bySender.values().removeIf(e -> e.standing() != null && over.test(e.standing()));
    }

    boolean isEmpty() {
        return bySender.isEmpty();
    }
}
