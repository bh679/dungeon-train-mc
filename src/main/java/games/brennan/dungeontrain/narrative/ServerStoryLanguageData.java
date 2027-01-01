package games.brennan.dungeontrain.narrative;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The language of the first player who joined this world on a dedicated server, kept with the world so
 * deaths, logouts and restarts never change it. See {@link ServerStoryLanguage}.
 */
final class ServerStoryLanguageData extends SavedData {

    static final String NAME = "dungeontrain_story_language";
    private static final String TAG_LANGUAGE = "language";

    private String language = "";

    ServerStoryLanguageData() {}

    static ServerStoryLanguageData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(ServerStoryLanguageData::new, (tag, registries) -> load(tag)), NAME);
    }

    /** The kept code, or {@code ""} when nobody has joined yet. */
    String language() {
        return language;
    }

    /** Keep {@code code} unless one is already kept. Returns whether it was. */
    boolean remember(String code) {
        if (code == null || code.isEmpty() || !language.isEmpty()) return false;
        language = code;
        setDirty();
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString(TAG_LANGUAGE, language);
        return tag;
    }

    static ServerStoryLanguageData load(CompoundTag tag) {
        ServerStoryLanguageData data = new ServerStoryLanguageData();
        data.language = ServerStoryLanguage.tidy(tag.getString(TAG_LANGUAGE));
        return data;
    }
}
