package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.echo.EchoMending;
import games.brennan.dungeontrain.echo.LocalEchoDrops;
import games.brennan.playermob.compat.ReincarnationRecord;
import games.brennan.playermob.entity.PlayerMobEntity;
import games.brennan.playermob.player.GlobalLifeStore;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Marks echoes with who they are and the Mending gear they came back with ({@link EchoMending}),
 * and a local one with what counts towards its shrinking drops ({@link LocalEchoDrops}).
 *
 * <p>PlayerMob tells us about the echo itself, but not about the friend it may bring back beside it.
 * That friend is added to the world straight after, in the same tick and before the echo, wearing its
 * own saved gear, so it is recognised here by the name PlayerMob gives it.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class EchoMendingEvents {

    private static final String FRIEND_NAME_PREFIX = "Echo of ";
    private static final String UNNAMED_FRIEND = "a friend";

    /** The echo spawning right now and what its friends would be called. */
    private record Spawning(UUID leader, String key, boolean remote, Set<String> friendNames, long gameTime) {}

    private static Spawning spawning;

    private EchoMendingEvents() {}

    /** PlayerMob turned {@code mob} into the life {@code record}, local or from the relay. */
    static void onEchoSpawned(PlayerMobEntity mob, ReincarnationRecord record, boolean remote) {
        String key = EchoMending.echoKey(record.playerId(), record.snapshot());
        EchoMending.mark(mob, mob.getInventory().getItems(), key, remote);
        if (!remote) LocalEchoDrops.mark(mob, mob.getInventory().getItems());
        Set<String> names = record.friendSnapshots().stream()
            .map(EchoMendingEvents::friendName).collect(Collectors.toUnmodifiableSet());
        spawning = names.isEmpty() ? null : new Spawning(mob.getUUID(), key, remote, names, mob.level().getGameTime());
    }

    /** A note's echo wears {@code gear}, what {@code author} died with; every note of that death shares the key, and notes travel. */
    public static void onNoteEchoGeared(PlayerMobEntity mob, UUID author, CompoundTag gear) {
        EchoMending.mark(mob, mob.getInventory().getItems(), EchoMending.echoKey(author, gear), true);
    }

    private static String friendName(CompoundTag friend) {
        String label = friend.getString(GlobalLifeStore.FRIEND_LABEL_KEY);
        return FRIEND_NAME_PREFIX + (label.isBlank() ? UNNAMED_FRIEND : label);
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof PlayerMobEntity mob)) return;
        markFriend(mob);
        LocalEchoDrops.onEnterWorld(mob, mob.getInventory().getItems());
    }

    private static void markFriend(PlayerMobEntity mob) {
        Spawning now = spawning;
        if (now == null) return;
        if (mob.getUUID().equals(now.leader()) || mob.level().getGameTime() != now.gameTime()) {
            spawning = null;
            return;
        }
        if (mob.getCustomName() == null || EchoMending.keyOf(mob).isPresent()) return;
        String name = mob.getCustomName().getString();
        if (now.friendNames().contains(name)) {
            EchoMending.mark(mob, mob.getInventory().getItems(), EchoMending.friendKey(now.key(), name),
                now.remote());
            if (!now.remote()) LocalEchoDrops.mark(mob, mob.getInventory().getItems());
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        spawning = null;
    }
}
