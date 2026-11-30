package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import dev.leo.sableplayerragdoll.mob.api.MobRagdollStartEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Mobs never leave a ragdoll corpse. Sable: Ragdolls 0.8.x turns every mob a player kills (and every
 * mob hit with a ragdolling item) into a physics ragdoll that lies where it died. Each of those
 * launches goes through {@code MobRagdollAssembly.requestLaunch}, which first posts Ragdolls' own
 * cancellable {@link MobRagdollStartEvent} on the game bus. Cancelling it makes the launch return
 * null, which both of Ragdolls' callers already handle, so the mob dies as in vanilla.
 *
 * <p>Player ragdolls ({@code RagdollAPI.launch}, {@code spawnPlayerless}) never post this event, so
 * DT's death body ({@code ship.sable.DeathBodyRagdoll}) is untouched.</p>
 *
 * <p>The hard reference to the event lives only here. The caller ({@code DungeonTrain.commonSetup})
 * gates on {@code ModList.isLoaded} and catches {@link Throwable}, so a Ragdolls build without the
 * event class only logs.</p>
 */
public final class RagdollMobCorpseBlocker {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final AtomicBoolean LOGGED_FIRST_BLOCK = new AtomicBoolean();

    private RagdollMobCorpseBlocker() {}

    /** Register the listener on the game bus. */
    public static void install() {
        NeoForge.EVENT_BUS.addListener(RagdollMobCorpseBlocker::onMobRagdollStart);
        LOGGER.info("[DungeonTrain] Sable: Ragdolls mob ragdolls switched off (no mob corpses)");
    }

    static void onMobRagdollStart(MobRagdollStartEvent event) {
        event.setCanceled(true);
        LOGGER.debug("[DungeonTrain] Blocked Sable: Ragdolls mob ragdoll for {}", event.entity());
        if (LOGGED_FIRST_BLOCK.compareAndSet(false, true)) {
            LOGGER.info("[DungeonTrain] Blocked a Sable: Ragdolls mob ragdoll (first this session; no further logs)");
        }
    }
}
