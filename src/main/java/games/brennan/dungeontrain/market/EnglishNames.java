package games.brennan.dungeontrain.market;

import com.mojang.logging.LogUtils;
import net.minecraft.locale.Language;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforgespi.language.IModFileInfo;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * The English ({@code en_us}) text of a translation key, whatever language this game runs in.
 *
 * <p>The market stores item names in English so the relay searches one language. A dedicated server
 * already runs in English, but a singleplayer world shares the client's {@link Language}, so this
 * reads the en_us files itself: vanilla's from the classpath, then every mod's
 * {@code assets/<namespace>/lang/en_us.json}. Common code only: no client classes. Loaded once, on
 * first use; a file that can't be read is skipped and logged.</p>
 */
public final class EnglishNames {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String VANILLA = "assets/minecraft/lang/en_us.json";

    private static volatile Map<String, String> table;
    /** A dedicated server's own language is already en_us, mods' files included: no second copy. Tests turn it off. */
    static boolean gameLanguageIsEnglish = FMLEnvironment.dist == Dist.DEDICATED_SERVER;

    private EnglishNames() {}

    /** The English text of {@code key}, or empty when no en_us file has it. */
    public static Optional<String> of(String key) {
        if (key == null || key.isEmpty()) return Optional.empty();
        if (gameLanguageIsEnglish) {
            Language lang = Language.getInstance();
            return lang.has(key) ? Optional.of(lang.getOrDefault(key)) : Optional.empty();
        }
        return Optional.ofNullable(table().get(key));
    }

    private static Map<String, String> table() {
        Map<String, String> t = table;
        if (t != null) return t;
        synchronized (EnglishNames.class) {
            if (table == null) {
                long start = System.nanoTime();
                table = Map.copyOf(load());
                LOGGER.info("[DungeonTrain] Market: loaded {} English names in {} ms", table.size(),
                    (System.nanoTime() - start) / 1_000_000);
            }
            return table;
        }
    }

    private static Map<String, String> load() {
        Map<String, String> out = new HashMap<>(8192);
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        try (InputStream in = loader == null ? null : loader.getResourceAsStream(VANILLA)) {
            if (in != null) Language.loadFromJson(in, out::put);
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Market: couldn't read vanilla en_us names", e);
        }
        ModList mods = ModList.get();
        if (mods == null) return out;
        for (IModFileInfo info : mods.getModFiles()) {
            try {
                readModFile(info.getFile().findResource("assets"), out);
            } catch (RuntimeException e) {
                LOGGER.warn("[DungeonTrain] Market: couldn't read en_us names from {}", info.getFile().getFileName(), e);
            }
        }
        return out;
    }

    private static void readModFile(Path assets, Map<String, String> out) {
        if (assets == null || !Files.isDirectory(assets)) return;
        try (DirectoryStream<Path> namespaces = Files.newDirectoryStream(assets)) {
            for (Path ns : namespaces) {
                Path lang = ns.resolve("lang").resolve("en_us.json");
                if (!Files.isRegularFile(lang)) continue;
                try (InputStream in = Files.newInputStream(lang)) {
                    Language.loadFromJson(in, out::put);
                } catch (IOException | RuntimeException e) {
                    LOGGER.warn("[DungeonTrain] Market: skipped {}", lang, e);
                }
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Market: couldn't list {}", assets, e);
        }
    }
}
