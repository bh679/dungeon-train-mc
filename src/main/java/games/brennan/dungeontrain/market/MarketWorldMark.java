package games.brennan.dungeontrain.market;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;

/**
 * "This world has run the market, as world {@code worldId}." Saved with the world itself (SavedData),
 * so every backup taken after the market first ran here carries it. {@link MarketLedger} reads it: a
 * marked world whose ledger file is missing is a used world, not a new one, and stays closed.
 */
public final class MarketWorldMark extends SavedData {

    static final String NAME = "dungeontrain_market_world";

    private String worldId;

    private MarketWorldMark(String worldId) {
        this.worldId = worldId;
    }

    private static final SavedData.Factory<MarketWorldMark> FACTORY = new SavedData.Factory<>(
        () -> new MarketWorldMark(""), MarketWorldMark::load, null);

    private static MarketWorldMark load(CompoundTag tag, HolderLookup.Provider registries) {
        return new MarketWorldMark(tag.getString("worldId"));
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putString("worldId", worldId);
        return tag;
    }

    private static MarketWorldMark of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NAME);
    }

    /** The marked world id, or null when this world has never run the market. */
    @Nullable
    static String read(MinecraftServer server) {
        String id = of(server).worldId;
        return id == null || id.isEmpty() ? null : id;
    }

    /** Mark this world as {@code id} and write it to disk now. Once only: an existing mark is never changed. */
    static void write(MinecraftServer server, String id) {
        MarketWorldMark mark = of(server);
        if (!mark.worldId.isEmpty()) return;
        mark.worldId = id;
        mark.setDirty();
        server.overworld().getDataStorage().save();
    }
}
