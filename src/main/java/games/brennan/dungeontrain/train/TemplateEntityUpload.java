package games.brennan.dungeontrain.train;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.template.TemplateDecor;
import games.brennan.playermob.player.SourceProfileSkin;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import org.slf4j.Logger;

import java.util.Optional;

/**
 * A stored template's {@code entities} as the {@code ents} list a relay blob carries, for a build that
 * goes up from its file because it stands in no world ({@code BuilderRelayReconcile}).
 *
 * <p>The twin of {@link CarriageEntitySnapshot#captureLevel} under {@link CarriageEntitySnapshot.Rule#AUTHORED},
 * and held to the same rules: no echo of a real player, no excluded type, no pet that follows its owner,
 * no mob following a player, and no PlayerMob memory of the world it stood in. That capture asks live
 * entities. This one has only their saved NBT, and must: the title-screen restore runs with no level to
 * load an entity into.</p>
 */
public final class TemplateEntityUpload {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Where a PlayerMob keeps its skin, which for an echo names the player it reincarnates. */
    private static final String SKIN_TEXTURE_URL = "SkinTextureUrl";
    /** The persistent-data compound of a saved entity, and Dungeon Perks' marks in it. */
    private static final String PERSISTENT_DATA = "NeoForgeData";
    private static final String CONVERTED = "dungeontrain:converted";
    private static final String MINION = "dungeontrain:minion";

    private TemplateEntityUpload() {}

    /**
     * The entities of {@code template} a relay copy may carry, in the file's order.
     *
     * <p>Forgiving per entry, as every reshaping here is: an unreadable entity costs that entity, not
     * the build. {@code template} is not changed.</p>
     *
     * @param rule        what this kind of build saves ({@link TemplateDecor.Rule})
     * @param maxEntities hard cap, as for a capture; 0 sends none
     */
    public static ListTag entsOf(CompoundTag template, TemplateDecor.Rule rule, int maxEntities) {
        return entsOf(template, rule, maxEntities, true);
    }

    /**
     * {@link #entsOf} without the size and display name a viewer draws an entity by. Those are looked up in
     * the running game's registries, so they are no part of a hash that must come out the same from the file
     * alone: a building's, which the release tools compute with no game started.
     */
    public static ListTag plainEntsOf(CompoundTag template, TemplateDecor.Rule rule, int maxEntities) {
        return entsOf(template, rule, maxEntities, false);
    }

    private static ListTag entsOf(CompoundTag template, TemplateDecor.Rule rule, int maxEntities, boolean described) {
        ListTag out = new ListTag();
        ListTag entities = template.getList("entities", Tag.TAG_COMPOUND);
        int leftOut = 0;
        for (int i = 0; i < entities.size(); i++) {
            CompoundTag entity = entities.getCompound(i);
            CompoundTag entry = out.size() < maxEntities ? entryOf(entity, rule, described) : null;
            if (entry == null) leftOut++;
            else out.add(entry);
        }
        if (leftOut > 0) {
            LOGGER.info("[DungeonTrain] Build restore: {} of {} entities stay behind.", leftOut, entities.size());
        }
        return out;
    }

    /** One template entity as a blob entry, or null when it may not or cannot be sent. */
    private static CompoundTag entryOf(CompoundTag entity, TemplateDecor.Rule rule, boolean described) {
        ListTag pos = entity.getList("pos", Tag.TAG_DOUBLE);
        CompoundTag saved = entity.getCompound("nbt");
        if (pos.size() != 3 || !TemplateDecor.carries(saved, rule) || !mayUpload(saved)) return null;

        CompoundTag nbt = CarriageEntitySnapshot.cleaned(saved);
        if (CarriageEntitySnapshot.tooLarge(nbt)) return null;
        if (!described) {
            CompoundTag plain = CarriageEntitySnapshot.entry(nbt.getString("id"),
                    new double[]{pos.getDouble(0), pos.getDouble(1), pos.getDouble(2)},
                    nbt.getList("Rotation", Tag.TAG_FLOAT).getFloat(0), 1f, 1f, null, nbt);
            plain.remove("bb");
            return plain;
        }
        Optional<EntityDimensions> size = EntityType.byString(nbt.getString("id")).map(EntityType::getDimensions);
        return CarriageEntitySnapshot.entry(nbt.getString("id"),
                new double[]{pos.getDouble(0), pos.getDouble(1), pos.getDouble(2)},
                nbt.getList("Rotation", Tag.TAG_FLOAT).getFloat(0),
                size.map(EntityDimensions::width).orElse(1f), size.map(EntityDimensions::height).orElse(1f),
                CarriageTextScan.componentText(nbt.getString("CustomName")), nbt);
    }

    /** Whether an entity and everything riding it may leave this install. */
    static boolean mayUpload(CompoundTag nbt) {
        String id = nbt.getString("id");
        if (!CarriageEntitySnapshot.mayCarry(id, isEcho(nbt), CarriageEntitySnapshot.Rule.AUTHORED)) return false;
        if (followsAPlayer(nbt)) return false;
        ListTag passengers = nbt.getList("Passengers", Tag.TAG_COMPOUND);
        for (int i = 0; i < passengers.size(); i++) {
            if (!mayUpload(passengers.getCompound(i))) return false;
        }
        return true;
    }

    /** Whether this saved entity is a player's minion. */
    public static boolean isMinion(CompoundTag nbt) {
        return !nbt.getCompound(PERSISTENT_DATA).getCompound(MINION).isEmpty();
    }

    /** {@code EchoIdentity}'s question, asked of saved NBT. */
    private static boolean isEcho(CompoundTag nbt) {
        return SourceProfileSkin.decode(nbt.getString(SKIN_TEXTURE_URL)).isPresent();
    }

    /**
     * A standing pet, a minion or a converted mob: with its player, not part of the build. Only an animal
     * that can be told to sit saves {@code Sitting}, so a tamed horse, which stays put, is not one.
     */
    private static boolean followsAPlayer(CompoundTag nbt) {
        CompoundTag marks = nbt.getCompound(PERSISTENT_DATA);
        if (!marks.getCompound(CONVERTED).isEmpty()) return true;
        boolean follower = isMinion(nbt)
                || (nbt.contains("Owner") && nbt.contains("Sitting"));
        return follower && !nbt.getBoolean("Sitting");
    }
}
