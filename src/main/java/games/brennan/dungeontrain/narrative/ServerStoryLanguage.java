package games.brennan.dungeontrain.narrative;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.config.MultiplayerServerConfig;
import games.brennan.dungeontrain.config.ServerPoliticalFilter;
import games.brennan.dungeontrain.discord.WorldInfoReporter;
import games.brennan.dungeontrain.event.PoliticalFilterMirror;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * The story language and political filter of a DEDICATED server. It has no host to follow, and the first
 * player in the list is no substitute: vanilla moves a player to the end of that list when they respawn,
 * so a death used to switch both for everyone.
 *
 * <p>The language is the owner's {@code storyLanguage} setting, else the language of the first player who
 * ever joined the world ({@link ServerStoryLanguageData}). The filter is the owner's
 * {@code politicalFilter} setting, else the default for that language. Nothing here looks at who is
 * online. A LAN or singleplayer world never asks this class; it follows its host ({@link WorldLanguage}).</p>
 */
public final class ServerStoryLanguage {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String ENGLISH = "en_us";

    /** What {@code storyLanguage} accepts: English and every language the bundled stories ship in. */
    public static final List<String> LANGUAGES = List.of(
        ENGLISH, "de_de", "es_es", "es_mx", "fil_ph", "fr_fr", "id_id", "it_it", "ja_jp", "ko_kr", "ms_my",
        "nl_nl", "pl_pl", "pt_br", "pt_pt", "ro_ro", "ru_ru", "th_th", "uk_ua", "vi_vn", "zh_cn", "zh_tw");

    /** The shape of a Minecraft language code. A player's own code comes from their client. */
    private static final Pattern CODE = Pattern.compile("[a-z0-9_]{2,16}");

    /** The bad setting already warned about: it is read every few seconds, the log needs it once. */
    private static final AtomicReference<String> WARNED = new AtomicReference<>("");

    private ServerStoryLanguage() {}

    /** This server's language code, or {@code ""} while it is unset and nobody has ever joined. */
    static String language(MinecraftServer server) {
        String setting = MultiplayerServerConfig.storyLanguage();
        warnIfUnknown(setting);
        return resolve(setting, ServerStoryLanguageData.get(server.overworld()).language());
    }

    /** Whether this server's lecterns leave out politically-tagged series. */
    static boolean politicalFilter(MinecraftServer server) {
        return filters(MultiplayerServerConfig.politicalFilter(), language(server));
    }

    /** Keep {@code player}'s language if nobody's has been kept for this world yet. */
    public static void rememberFirst(MinecraftServer server, ServerPlayer player) {
        if (server == null || player == null || !server.isDedicatedServer()) return;
        String code = tidy(WorldInfoReporter.clientLanguage(player));
        if (ServerStoryLanguageData.get(server.overworld()).remember(code)) {
            LOGGER.info("[DungeonTrain] First player's language '{}' kept as this world's story language. "
                + "Set storyLanguage in dungeontrain-multiplayer-server.toml to choose another.", code);
        }
    }

    /** The setting when it names a language we know, else the remembered one. */
    static String resolve(String setting, String remembered) {
        return known(setting).orElse(remembered == null ? "" : remembered);
    }

    static boolean filters(ServerPoliticalFilter setting, String language) {
        return switch (setting) {
            case ON -> true;
            case OFF -> false;
            case AUTO -> PoliticalFilterMirror.defaultForLocale(language);
        };
    }

    /** The accepted code {@code setting} stands for. Any kind of English is {@link #ENGLISH}. */
    static Optional<String> known(String setting) {
        String code = tidy(setting);
        if (code.isEmpty()) return Optional.empty();
        if (LANGUAGES.contains(code)) return Optional.of(code);
        return "en".equals(LanguageFamily.of(code)) ? Optional.of(ENGLISH) : Optional.empty();
    }

    /** {@code "zh-CN "} to {@code "zh_cn"}; {@code ""} for anything that is not shaped like a code. */
    static String tidy(String raw) {
        if (raw == null) return "";
        String code = raw.trim().toLowerCase(Locale.ROOT).replace('-', '_');
        return CODE.matcher(code).matches() ? code : "";
    }

    private static void warnIfUnknown(String setting) {
        String bad = setting == null || setting.isBlank() || known(setting).isPresent() ? "" : setting;
        if (bad.equals(WARNED.getAndSet(bad)) || bad.isEmpty()) return;
        LOGGER.warn("[DungeonTrain] storyLanguage '{}' in dungeontrain-multiplayer-server.toml is not a language "
            + "Dungeon Train has, so it is ignored and the first player's language is used. Choose one of: {}",
            bad, String.join(", ", LANGUAGES));
    }
}
