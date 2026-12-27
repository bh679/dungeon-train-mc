package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.discordpresence.config.DiscordPresenceClientConfig;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.data.DungeonTrainBackup;
import games.brennan.dungeontrain.data.owner.ComputerMark;
import games.brennan.dungeontrain.data.owner.CopiedFolderCheck;
import net.minecraft.client.Minecraft;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.Optional;

/**
 * Runs {@link CopiedFolderCheck} once per start, from the mod constructor: NeoForge loads the settings after every
 * constructor, so another player's "yes" is gone before anything reads it. Client only.
 */
public final class CopiedFolderReset {

    private static final Logger LOGGER = LogUtils.getLogger();

    private CopiedFolderReset() {}

    public static void runAtStartup(IEventBus modBus) {
        boolean unsafe;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.getUser() == null) return; // data generation
            Path gameDir = FMLPaths.GAMEDIR.get();
            Optional<Path> outside = DungeonTrainBackup.registration().externalBackupsRoot().map(Path::getParent);
            CopiedFolderCheck.Outcome outcome = CopiedFolderCheck.run(gameDir, FMLPaths.CONFIGDIR.get(),
                ComputerMark.open(outside, gameDir), mc.getUser().getProfileId());
            if (outcome.askAgain()) LOGGER.info("[DungeonTrain] The internet question will be asked again");
            DungeonTrain.openConsentCardOnOwnChoices(outcome.ownVersion());
            unsafe = outcome.answerUnsafe();
        } catch (Throwable t) {
            LOGGER.warn("[DungeonTrain] Could not check whose game folder this is", t);
            unsafe = true;
        }
        if (unsafe) modBus.addListener(CopiedFolderReset::distrustAnswer);
    }

    /** The saved answer may be another player's and could not be cleared on disk: ask again this session. */
    private static void distrustAnswer(FMLClientSetupEvent event) {
        try {
            DiscordPresenceClientConfig.setConsent(DiscordPresenceClientConfig.Consent.UNSET);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Could not save the internet question as unanswered", e);
        }
    }
}
