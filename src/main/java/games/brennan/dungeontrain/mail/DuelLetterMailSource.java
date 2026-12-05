package games.brennan.dungeontrain.mail;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.duel.DuelRelay;
import games.brennan.dungeontrain.event.DeathNoteGate;
import games.brennan.dungeontrain.narrative.DuelLetterFactory;
import games.brennan.playermob.player.GlobalLifeStore;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import org.slf4j.Logger;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Duel Note letters, served to the mailbox next to replies ({@link MailSources#addExtra}). When
 * someone fought a duel against one of this player's echoes and it settled, the relay holds it for
 * them ({@code GET /duels/landed}); this fetches those on login and respawn, under the same consent
 * gate as every Death Note call, and writes each one as a letter ({@link DuelLetterFactory}).
 *
 * <p>Once the letter is held it is marked read on the relay, and for a won duel the life it came from
 * is also taken out of this player's own PlayerMob death log, so the echo is gone locally too. That
 * life is matched by carriage among this player's own records; with more than one at that carriage
 * nothing is removed.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class DuelLetterMailSource implements MailSource {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final DuelLetterMailSource INSTANCE = new DuelLetterMailSource();
    private static final String PREFIX = "duel:";
    private static final String LETTER_TITLE = "A Duel";

    /** Player → their settled, unheld duels, oldest first. Filled from the relay. */
    private static final Map<UUID, List<DuelRelay.Landed>> CACHE = new ConcurrentHashMap<>();
    /** Duel ids held this server session, so a refresh racing the relay's read latch never re-offers one. */
    private static final Set<Integer> HELD = ConcurrentHashMap.newKeySet();

    private DuelLetterMailSource() {}

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        CACHE.clear();
        HELD.clear();
        MailSources.addExtra(INSTANCE);
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) refresh(player);
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) refresh(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        CACHE.remove(event.getEntity().getUUID());
    }

    /** Re-read this player's settled duels from the relay. Public for the dev command. */
    public static void refresh(ServerPlayer player) {
        if (!DeathNoteGate.canSync(player)) return;
        UUID uuid = player.getUUID();
        MinecraftServer server = player.getServer();
        if (server == null) return;
        DuelRelay.fetchLanded(uuid).thenAccept(list -> server.execute(() -> {
            List<DuelRelay.Landed> keep = new ArrayList<>();
            for (DuelRelay.Landed l : list) if (!HELD.contains(l.id())) keep.add(l);
            if (keep.isEmpty()) CACHE.remove(uuid);
            else CACHE.put(uuid, List.copyOf(keep));
        }));
    }

    @Override
    public boolean owns(String letterId) {
        return letterId != null && letterId.startsWith(PREFIX);
    }

    @Override
    public boolean hasUnheldMail(ServerPlayer player) {
        return !unheldMailFor(player).isEmpty();
    }

    @Override
    public List<MailLetter> unheldMailFor(ServerPlayer player) {
        List<MailLetter> out = new ArrayList<>();
        for (DuelRelay.Landed l : CACHE.getOrDefault(player.getUUID(), List.of())) {
            if (HELD.contains(l.id()) || !DuelLetterFactory.canBuild(l.outcome())) continue;
            out.add(new MailLetter(PREFIX + l.id(), LETTER_TITLE, l.authorName(), l.outcomeTs()));
        }
        return out;
    }

    @Override
    public ItemStack toBook(MailLetter letter, ServerPlayer player) {
        DuelRelay.Landed l = find(player.getUUID(), idOf(letter.letterId()));
        if (l == null) return ItemStack.EMPTY;
        return DuelLetterFactory.build(l.authorName(), l.carriage(), l.outcome(), l.encounter(), l.id())
            .orElse(ItemStack.EMPTY);
    }

    @Override
    public void markHeld(ServerPlayer player, String letterId) {
        int id = idOf(letterId);
        if (id <= 0 || !HELD.add(id)) return;
        DuelRelay.Landed l = find(player.getUUID(), id);
        CACHE.computeIfPresent(player.getUUID(), (k, v) -> {
            List<DuelRelay.Landed> rest = v.stream().filter(x -> x.id() != id).toList();
            return rest.isEmpty() ? null : rest;
        });
        if (DeathNoteGate.canSync(player)) DuelRelay.markStoryRead(id);
        if (l != null && !DuelRelay.OUTCOME_LOST.equals(l.outcome())) forgetLocalLife(player, l.carriage());
    }

    private static DuelRelay.Landed find(UUID player, int id) {
        for (DuelRelay.Landed l : CACHE.getOrDefault(player, List.of())) if (l.id() == id) return l;
        return null;
    }

    private static int idOf(String letterId) {
        if (letterId == null || !letterId.startsWith(PREFIX)) return 0;
        try {
            return Integer.parseInt(letterId.substring(PREFIX.length()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Remove the life this echo came from out of the player's own PlayerMob log. {@code forget} is
     * newer than the PlayerMob floor DT requires, so it is looked up at runtime: on an older PlayerMob
     * the local copy simply stays.
     */
    private static void forgetLocalLife(ServerPlayer player, int carriage) {
        try {
            MinecraftServer server = player.getServer();
            if (server == null) return;
            GlobalLifeStore store = GlobalLifeStore.get(server);
            List<GlobalLifeStore.DeathRecord> matches = store.recordsForPlayer(player.getUUID()).stream()
                .filter(r -> r.carriage() == carriage).toList();
            if (matches.size() != 1) {
                LOGGER.info("[DungeonTrain] Duel letter: {} local lives at carriage {}; none removed.",
                    matches.size(), carriage);
                return;
            }
            Method forget = GlobalLifeStore.class.getMethod("forget", long.class);
            Object removed = forget.invoke(store, matches.get(0).id());
            LOGGER.info("[DungeonTrain] Duel letter: local life at carriage {} removed: {}", carriage, removed);
        } catch (NoSuchMethodException e) {
            LOGGER.info("[DungeonTrain] Duel letter: this PlayerMob cannot remove a life; local copy kept.");
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Duel letter: local life removal failed: {}", t.toString());
        }
    }
}
