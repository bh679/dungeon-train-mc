package games.brennan.dungeontrain.nap.party;

import games.brennan.dungeontrain.data.SavedDataFile;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.nio.file.Path;
import java.util.function.UnaryOperator;

/**
 * This world's {@link NapParty.Host}: the run id its guests' saves name, and whose runs are kept here.
 * Stored at {@code <world>/data/dungeontrain_party_run.dat}, and carried to the next world by the host's
 * bed save. Singleplayer worlds only. Server thread.
 */
public final class PartyRunData extends SavedData {

    public static final String NAME = "dungeontrain_party_run";
    private static final String TAG_HOST = "host";
    private static final String TAG_SHARED = "shared";

    private NapParty.Host host;
    private boolean shared;

    private PartyRunData(NapParty.Host host, boolean shared) {
        this.host = host;
        this.shared = shared;
    }

    public static PartyRunData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(PartyRunData::fresh, (tag, registries) -> load(tag)), NAME);
    }

    private static PartyRunData fresh() {
        PartyRunData data = new PartyRunData(NapParty.Host.begin(), false);
        data.setDirty();
        return data;
    }

    static PartyRunData load(CompoundTag tag) {
        return NapParty.fromTag(tag.getCompound(TAG_HOST)) instanceof NapParty.Host read
            ? new PartyRunData(read, tag.getBoolean(TAG_SHARED)) : fresh();
    }

    /** The stored half of a world that is not open, or null when nobody ever shared it. */
    @Nullable
    public static NapParty.Host readShared(Path levelDir) {
        CompoundTag tag = SavedDataFile.read(levelDir, NAME).data();
        return tag.getBoolean(TAG_SHARED) && NapParty.fromTag(tag.getCompound(TAG_HOST)) instanceof NapParty.Host read
            ? read : null;
    }

    public NapParty.Host host() {
        return host;
    }

    /** Whether anyone but the host has ever played this run. */
    public boolean shared() {
        return shared;
    }

    /** A guest is joining. */
    public void markShared() {
        if (shared) return;
        shared = true;
        setDirty();
    }

    /**
     * The world the host napped in was this same run: go on with its id, key and kept runs. Once only: a host
     * loaded from the same nap again after a crash must not undo what guests did here since.
     */
    public void adopt(NapParty.Host carried) {
        if (host.runId().equals(carried.runId())) return;
        host = carried;
        shared = true;
        setDirty();
    }

    /** This new world is the one guests were told to look for ({@link NextPartyRun}). */
    void startAs(java.util.UUID runId) {
        host = NapParty.Host.begin(runId);
        shared = true;
        setDirty();
    }

    public void update(UnaryOperator<NapParty.Host> change) {
        host = change.apply(host);
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put(TAG_HOST, host.toTag());
        tag.putBoolean(TAG_SHARED, shared);
        return tag;
    }
}
