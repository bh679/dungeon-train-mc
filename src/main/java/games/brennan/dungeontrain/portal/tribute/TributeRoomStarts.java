package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.editor.PortalRoomTemplateStore;
import games.brennan.dungeontrain.editor.TrackVariantGroupStore;
import games.brennan.dungeontrain.track.variant.TrackKind;
import games.brennan.dungeontrain.track.variant.TrackVariantGroup;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

/**
 * Which template a player's tribute room starts as: {@value TributeRooms#TEMPLATE} or one of its group's
 * members, drawn by weight. Asked only while nothing is saved; from the first save on, their own room stands.
 *
 * <p>The draw is random between players but fixed for one player and difficulty key, so a first visit cut
 * short before it saved starts from the same room next time. Weights alone decide: a member's level and
 * phase gates are about the train, and a death visit is nowhere on it.</p>
 */
public final class TributeRoomStarts {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TributeRoomStarts() {}

    /** The template {@code owner} (dashless) starts from under {@code key}: always one that ships and fits the room's box. */
    static String pick(ServerLevel level, String owner, String key, CarriageDims dims) {
        String drawn = TrackVariantGroupStore.get(TrackKind.PORTAL_ROOM, TributeRooms.TEMPLATE)
            .map(group -> draw(group, seedFor(owner, key)))
            .orElse(TributeRooms.TEMPLATE);
        if (TributeRooms.TEMPLATE.equals(drawn)) return drawn;
        Vec3i size = TributeRooms.size(level, dims);
        Optional<StructureTemplate> template = PortalRoomTemplateStore.get(level, drawn, dims);
        if (template.isPresent() && template.get().getSize().equals(size)) return drawn;
        LOGGER.warn("[DungeonTrain] tribute room: starting room '{}' is missing or not {}x{}x{} — '{}' is used instead",
            drawn, size.getX(), size.getY(), size.getZ(), TributeRooms.TEMPLATE);
        return TributeRooms.TEMPLATE;
    }

    /** The weighted draw over the group's own weight and its members. Pure. */
    static String draw(TrackVariantGroup group, long seed) {
        TrackVariantGroup.Member member = group.pick(new Random(seed), group.members());
        return member == null ? TributeRooms.TEMPLATE : member.id();
    }

    /** The index a starting room's block variants roll at. The world's seed is mixed in too, so until a save they follow the world. */
    static int variantIndex(String owner, String key) {
        return Long.hashCode(seedFor(owner, key));
    }

    static long seedFor(String owner, String key) {
        return UUID.nameUUIDFromBytes((owner + "/" + key).getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
    }
}
