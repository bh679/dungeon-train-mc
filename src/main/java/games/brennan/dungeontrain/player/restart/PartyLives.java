package games.brennan.dungeontrain.player.restart;

import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.nap.NapGuests;
import games.brennan.dungeontrain.nap.party.NapParty;
import games.brennan.dungeontrain.nap.party.PartyRunData;
import games.brennan.dungeontrain.player.leave.LeftBodies;
import games.brennan.dungeontrain.player.restart.PartyLife.Seen;
import games.brennan.dungeontrain.player.restart.PartyLife.State;
import games.brennan.dungeontrain.player.spectate.DeadSpectators;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Whose run in this world is not over, apart from the host's. Server thread. */
public final class PartyLives {

    private static final Logger LOGGER = LogUtils.getLogger();

    private PartyLives() {}

    /** Everyone but {@code host} with a run still going here, those alive now first. */
    public static List<PartyLife> others(MinecraftServer server, UUID host) {
        NapParty.Host run = PartyRunData.get(server).host();
        Set<UUID> everyone = new LinkedHashSet<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) everyone.add(player.getUUID());
        everyone.addAll(run.held().keySet());
        everyone.addAll(run.away());
        Path playerdata = server.getWorldPath(LevelResource.PLAYER_DATA_DIR);
        try {
            everyone.addAll(NapGuests.savedPlayers(playerdata));
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Party: could not list the players saved here", e);
        }
        everyone.remove(host);
        List<PartyLife> out = new ArrayList<>();
        for (UUID id : everyone) {
            State state = PartyLife.of(seen(server, run, playerdata, id));
            if (state != null) out.add(new PartyLife(id, nameOf(server, id), state));
        }
        out.sort(Comparator.comparing(PartyLife::state));
        return List.copyOf(out);
    }

    private static Seen seen(MinecraftServer server, NapParty.Host run, Path playerdata, UUID id) {
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        if (online != null) return new Seen(true, DeadSpectators.isLiving(online), false, false, false, false);
        LeftBodies.Entry body = LeftBodies.get(server).get(id);
        boolean standing = body != null && body.state() == LeftBodies.State.STANDING && loaded(server, body.bodyId());
        boolean killed = body != null && body.state() == LeftBodies.State.KILLED;
        boolean kept = run.held().containsKey(id) || run.away().contains(id);
        return new Seen(false, false, standing, killed, kept, savedAlive(playerdata.resolve(id + ".dat")));
    }

    private static boolean loaded(MinecraftServer server, UUID bodyId) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity body = level.getEntity(bodyId);
            if (body != null && body.isAlive()) return true;
        }
        return false;
    }

    /** A file that can't be read counts as a life: a world is never thrown away on a guess. */
    private static boolean savedAlive(Path file) {
        if (!Files.isRegularFile(file)) return false;
        try {
            return savedAlive(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Party: could not read {}", file.getFileName(), e);
            return true;
        }
    }

    /** Pure: health left, and not in spectator, which is how a dead player waits for the party. */
    static boolean savedAlive(@Nullable CompoundTag player) {
        return player != null && player.getFloat("Health") > 0.0F
            && player.getInt("playerGameType") != GameType.SPECTATOR.getId();
    }

    /** Empty when this computer has never met them. */
    static String nameOf(MinecraftServer server, UUID id) {
        ServerPlayer online = server.getPlayerList().getPlayer(id);
        if (online != null) return online.getGameProfile().getName();
        var cache = server.getProfileCache();
        return cache == null ? "" : cache.get(id).map(GameProfile::getName).orElse("");
    }
}
