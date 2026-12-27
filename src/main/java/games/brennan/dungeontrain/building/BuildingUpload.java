package games.brennan.dungeontrain.building;

import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.item.CosmicAppleNbtStrip;
import games.brennan.dungeontrain.template.TemplateDecor;
import games.brennan.dungeontrain.train.CarriageSnapshotTemplate;
import games.brennan.dungeontrain.train.TemplateEntityUpload;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.TreeSet;

/**
 * What a building's file uploads as: its blocks, air included, and the entities a relay copy may carry.
 *
 * <p>An accepted building is recognised by the hash of exactly this, worked out from whichever file an
 * install holds, so the save's upload, the restore, the shipped fingerprints and the acceptance check all
 * build it here. It is a function of the file and nothing else: no registries, and a fixed entity limit
 * rather than the configured one. A building with no entities has no {@code ents} key, which keeps the hash
 * every such building had before entities were saved.</p>
 */
public final class BuildingUpload {

    /** Not the config value: two installs must agree on what one file uploads as. */
    static final int MAX_ENTITIES = DungeonTrainConfig.DEFAULT_SHARED_CARRIAGE_MAX_ENTITIES;

    /**
     * @param snapshot the tag the blob encodes
     * @param leftOut  how many of the file's entities it does not carry
     */
    public record Upload(CompoundTag snapshot, int leftOut) {

        /** Whether everything in the file is in the upload, so the upload's hash vouches for all of it. */
        public boolean isWholeFile() {
            return leftOut == 0 && CosmicAppleNbtStrip.withoutApples(snapshot) == snapshot;
        }
    }

    private BuildingUpload() {}

    public static Upload of(CompoundTag template) {
        CompoundTag snapshot = CarriageSnapshotTemplate.fromTemplateTag(template);
        ListTag ents = TemplateEntityUpload.plainEntsOf(template, TemplateDecor.Rule.CARRIAGE, MAX_ENTITIES);
        if (!ents.isEmpty()) snapshot.put("ents", inKeyOrder(ents));
        return new Upload(snapshot, template.getList("entities", Tag.TAG_COMPOUND).size() - ents.size());
    }

    /**
     * {@code tag} rebuilt with every compound's keys added in name order. A compound writes its keys in hash
     * map order, which depends on how the map was filled: a mob saved by the game and the same mob read back
     * from a download would otherwise encode, and hash, differently.
     */
    private static Tag inKeyOrder(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            CompoundTag out = new CompoundTag();
            for (String key : new TreeSet<>(compound.getAllKeys())) out.put(key, inKeyOrder(compound.get(key)));
            return out;
        }
        if (tag instanceof ListTag list) {
            ListTag out = new ListTag();
            for (Tag element : list) out.add(inKeyOrder(element));
            return out;
        }
        return tag.copy();
    }
}
