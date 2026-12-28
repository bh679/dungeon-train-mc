package games.brennan.dungeontrain.portal;

import com.mojang.authlib.properties.PropertyMap;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.discord.DeathKind;
import games.brennan.dungeontrain.net.relay.RecentDeathsClient.Death;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.HangingSignBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Turns every sign of a {@link PortalRoomGraves#ON} room into the gravestone of a recently dead
 * player: name, when that life began and ended, and how.
 *
 * <p>Like {@link PortalRoomLibrarian}, the stamp only registers a copy here, and a pass on the portal
 * tick writes its signs once the list of deaths has been downloaded. Until then they stand blank.
 * A copy put back from {@link PortalRoomMemory} is not registered: its signs already carry their text.</p>
 *
 * <p>Month and death line are translatable, so each player reads their own language. Hanging signs are
 * left alone: a date does not fit on one.</p>
 *
 * <p>A player head in the copy is the buried player's: it wears the name and skin of its nearest sign.
 * A graveyard shows only so many of them ({@link GraveHeads}).</p>
 *
 * <p>A grave whose stone the room rolled away loses its sign too, so none hangs in the air. Server
 * thread only.</p>
 */
public final class PortalRoomGravestones {

    private static final Logger LOGGER = LogUtils.getLogger();

    private static final String LANG = "gui.dungeontrain.grave.";

    /** Signs of wood too dark for black letters: its texture is less than a third as bright as white. */
    private static final TagKey<Block> DARK_SIGNS = TagKey.create(Registries.BLOCK,
        ResourceLocation.fromNamespaceAndPath(DungeonTrain.MOD_ID, "dark_signs"));
    private static final int PALE_TEXT = 0xEDE3D0;

    /** Copies waiting for their names at once, and graveyards whose order is remembered; oldest go first. */
    private static final int MAX_PENDING = 512;
    private static final int MAX_GRAVEYARDS = 64;

    /** Copies written in one tick: two endless rooms being laid at full speed, and some to catch up. */
    private static final int COPIES_PER_TICK = 4;

    private record Copy(int pairKey, PortalRoomTiling.Tile tile, BlockPos origin) {}

    private static final Map<Copy, Vec3i> PENDING = new LinkedHashMap<>();
    private static final Map<Integer, GraveOrder<Death>> GRAVEYARDS = new LinkedHashMap<>();
    private static final Map<Integer, GraveHeads> HEADS = new LinkedHashMap<>();

    private PortalRoomGravestones() {}

    /** Note a freshly stamped copy whose signs want names. No-op for a room that marks no graves. */
    static void register(ServerLevel level, int pairKey, PortalRoomTiling.Tile tile, BlockPos origin, Vec3i size, boolean marksGraves) {
        if (!marksGraves) return;
        Copy copy = new Copy(pairKey, tile, origin.immutable());
        // Every test of a room is a new graveyard, though they all share one key.
        if (pairKey == PortalTestSession.PAIR_KEY && PortalRoomTiling.Tile.BASE.equals(tile)) {
            GRAVEYARDS.remove(pairKey);
            HEADS.remove(pairKey);
        }
        dropFloatingSigns(level, copy.origin(), size);
        limitHeads(level, copy, size);
        PENDING.remove(copy); // stamped afresh: back of the queue
        PENDING.put(copy, size);
        dropOldest(PENDING, MAX_PENDING);
        RecentDeaths.refresh();
    }

    /** Take out the signs of a freshly stamped copy with nothing holding them up: their stone rolled as empty. */
    private static void dropFloatingSigns(ServerLevel level, BlockPos origin, Vec3i size) {
        List<BlockEntity> found = signsAndHeadsIn(level, origin, size);
        if (found == null) return;
        BlockPos last = lastOf(origin, size);
        for (SignBlockEntity sign : only(found, SignBlockEntity.class)) {
            BlockPos pos = sign.getBlockPos();
            BlockState state = sign.getBlockState();
            // What holds it up may belong to a neighbouring copy that is not there yet.
            if (!inside(support(state, pos), origin, last) || state.canSurvive(level, pos)) continue;
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    /** The block that holds a sign up: the one behind a wall sign, the one under a standing sign. */
    static BlockPos support(BlockState sign, BlockPos pos) {
        return sign.hasProperty(WallSignBlock.FACING)
            ? pos.relative(sign.getValue(WallSignBlock.FACING).getOpposite()) : pos.below();
    }

    /** Take out the heads of a freshly stamped copy that are more than its graveyard may show. */
    private static void limitHeads(ServerLevel level, Copy copy, Vec3i size) {
        for (SkullBlockEntity head : headsIn(level, copy.origin(), size)) {
            if (headsOf(copy.pairKey()).keep(copy.tile(), head.getBlockPos().subtract(copy.origin()))) continue;
            level.setBlock(head.getBlockPos(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    /** Count the heads of a copy put back as a player left it, so a graveyard shows no more after a restart. */
    static void countHeads(ServerLevel level, int pairKey, PortalRoomTiling.Tile tile, BlockPos origin, Vec3i size,
                           boolean marksGraves) {
        if (!marksGraves) return;
        for (SkullBlockEntity head : headsIn(level, origin, size)) {
            headsOf(pairKey).count(tile, head.getBlockPos().subtract(origin));
        }
    }

    private static GraveHeads headsOf(int pairKey) {
        GraveHeads heads = HEADS.computeIfAbsent(pairKey, key -> new GraveHeads());
        dropOldest(HEADS, MAX_GRAVEYARDS);
        return heads;
    }

    private static List<SkullBlockEntity> headsIn(ServerLevel level, BlockPos origin, Vec3i size) {
        List<BlockEntity> found = signsAndHeadsIn(level, origin, size);
        return found == null ? List.of() : only(found, SkullBlockEntity.class);
    }

    /** Write the signs of the copies that have waited longest, once there are names to write. */
    public static void tick(ServerLevel level, List<ServerPlayer> players, Function<ServerPlayer, Integer> roomOf) {
        if (PENDING.isEmpty() || players.isEmpty()) return;
        RecentDeaths.refresh();
        List<Death> latest = RecentDeaths.current();
        int left = COPIES_PER_TICK;
        for (Iterator<Map.Entry<Copy, Vec3i>> it = PENDING.entrySet().iterator(); it.hasNext() && left > 0; ) {
            Map.Entry<Copy, Vec3i> entry = it.next();
            Copy copy = entry.getKey();
            if (!GRAVEYARDS.containsKey(copy.pairKey()) && latest.isEmpty()) continue;
            List<BlockEntity> found = signsAndHeadsIn(level, copy.origin(), entry.getValue());
            if (found == null) continue; // not loaded yet
            it.remove();
            left--;
            List<SignBlockEntity> signs = only(found, SignBlockEntity.class);
            if (!signs.isEmpty()) engrave(level, players, roomOf, copy, signs, only(found, SkullBlockEntity.class), latest);
        }
    }

    private static void engrave(ServerLevel level, List<ServerPlayer> players, Function<ServerPlayer, Integer> roomOf,
                                Copy copy, List<SignBlockEntity> signs, List<SkullBlockEntity> heads,
                                List<Death> latest) {
        GraveOrder<Death> order = GRAVEYARDS.computeIfAbsent(copy.pairKey(), key -> {
            LOGGER.info("[DungeonTrain] Graveyard {} opens with {} recent deaths", key, latest.size());
            return new GraveOrder<>(latest);
        });
        dropOldest(GRAVEYARDS, MAX_GRAVEYARDS);
        boolean kidSafe = PortalRoomParty.gather(level, players, copy.pairKey(),
            copy.origin().getX(), copy.origin().getZ(), roomOf).kidSafe();
        ZoneId zone = ZoneId.systemDefault();
        for (SignBlockEntity sign : signs) {
            BlockPos spot = sign.getBlockPos().subtract(copy.origin());
            Death death = order.at(copy.tile(), spot);
            sign.setText(text(death, zone, kidSafe, sign.getBlockState().is(DARK_SIGNS)), true);
            sign.setWaxed(true);
        }
        List<BlockPos> graves = signs.stream().map(BlockEntity::getBlockPos).toList();
        for (SkullBlockEntity head : heads) {
            BlockPos spot = nearest(head.getBlockPos(), graves).subtract(copy.origin());
            dress(level, head, order.at(copy.tile(), spot).name());
        }
    }

    /** The grave closest to {@code head}; of two just as close, the first. {@code graves} is never empty. */
    static BlockPos nearest(BlockPos head, List<BlockPos> graves) {
        return graves.stream().min(Comparator.comparingDouble(head::distSqr)).orElseThrow();
    }

    /** Only the name is known: the head looks the skin up itself, and stays plain without an answer. */
    private static void dress(ServerLevel level, SkullBlockEntity head, String name) {
        head.setOwner(new ResolvableProfile(Optional.of(name), Optional.empty(), new PropertyMap()));
        head.setChanged();
        level.sendBlockUpdated(head.getBlockPos(), head.getBlockState(), head.getBlockState(), Block.UPDATE_CLIENTS);
    }

    /**
     * The four lines of one gravestone, in pale letters on a dark sign. The colour is the letters' own
     * and not the sign's dye, because Minecraft draws a dye at under half its brightness.
     */
    static SignText text(Death death, ZoneId zone, boolean kidSafe, boolean darkSign) {
        DeathKind kind = kidSafe && death.kind() == DeathKind.MURDERED ? DeathKind.KILLED : death.kind();
        List<MutableComponent> lines = List.of(Component.literal(death.name()), date(death.start(), zone),
            date(death.end(), zone), Component.translatable(kind.langKey()));
        SignText text = new SignText();
        for (int i = 0; i < lines.size(); i++) {
            text = text.setMessage(i, darkSign ? lines.get(i).withColor(PALE_TEXT) : lines.get(i));
        }
        return text;
    }

    /** e.g. {@code 24 Dec 26 19:02}; each language orders day, month, year and time its own way. */
    static MutableComponent date(long atMs, ZoneId zone) {
        ZonedDateTime at = Instant.ofEpochMilli(atMs).atZone(zone);
        return Component.translatable(LANG + "date", String.valueOf(at.getDayOfMonth()),
            Component.translatable(LANG + "month." + at.getMonthValue()),
            String.format("%02d", at.getYear() % 100),
            String.format("%02d:%02d", at.getHour(), at.getMinute()));
    }

    /** The standing and wall signs and the heads in the box, in a fixed order; null while any of its chunks is not loaded. */
    private static List<BlockEntity> signsAndHeadsIn(ServerLevel level, BlockPos origin, Vec3i size) {
        BlockPos last = lastOf(origin, size);
        List<BlockEntity> found = new ArrayList<>();
        for (int cx = SectionPos.blockToSectionCoord(origin.getX()); cx <= SectionPos.blockToSectionCoord(last.getX()); cx++) {
            for (int cz = SectionPos.blockToSectionCoord(origin.getZ()); cz <= SectionPos.blockToSectionCoord(last.getZ()); cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) return null;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (isSignOrPlayerHead(be) && inside(be.getBlockPos(), origin, last)) found.add(be);
                }
            }
        }
        found.sort(Comparator.comparing(BlockEntity::getBlockPos));
        return found;
    }

    private static boolean isSignOrPlayerHead(BlockEntity be) {
        if (be instanceof SkullBlockEntity) {
            return be.getBlockState().is(Blocks.PLAYER_HEAD) || be.getBlockState().is(Blocks.PLAYER_WALL_HEAD);
        }
        return be instanceof SignBlockEntity && !(be instanceof HangingSignBlockEntity);
    }

    private static <T> List<T> only(List<BlockEntity> found, Class<T> type) {
        return found.stream().filter(type::isInstance).map(type::cast).toList();
    }

    private static BlockPos lastOf(BlockPos origin, Vec3i size) {
        return origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1);
    }

    static boolean inside(BlockPos pos, BlockPos first, BlockPos last) {
        return pos.getX() >= first.getX() && pos.getX() <= last.getX()
            && pos.getY() >= first.getY() && pos.getY() <= last.getY()
            && pos.getZ() >= first.getZ() && pos.getZ() <= last.getZ();
    }

    private static <K, V> void dropOldest(Map<K, V> map, int max) {
        Iterator<K> it = map.keySet().iterator();
        while (map.size() > max) {
            it.next();
            it.remove();
        }
    }

    /** A pair's structure has gone: nothing is left to write on. Its order stays, for when it is stamped again. */
    public static void forget(int pairKey) {
        PENDING.keySet().removeIf(copy -> copy.pairKey() == pairKey);
    }

    /** Server stop: the next world's pairs are other rooms. */
    public static void clear() {
        PENDING.clear();
        GRAVEYARDS.clear();
        HEADS.clear();
    }
}
