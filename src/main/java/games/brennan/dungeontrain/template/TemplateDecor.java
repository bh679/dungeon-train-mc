package games.brennan.dungeontrain.template;

import games.brennan.dungeontrain.editor.VariantCushions;
import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.effects.warlock.minion.Minions;
import games.brennan.dungeontrain.mixin.StructureTemplateAccessor;
import games.brennan.dungeontrain.train.TemplateEntityUpload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * The hung decoration a builder puts on a template's walls — item frames, glow item frames and
 * paintings — captured into the template's NBT and put back on every stamp.
 *
 * <h2>Why this exists</h2>
 * A picture is an <b>entity</b>, not a block, and every editor's capture used to call
 * {@code fillFromWorld} with its {@code includeEntities} flag set false. So a builder who
 * decorated a carriage, a tunnel or a dimensional carriage saved the room and lost the decoration —
 * and symmetrically, every stamp path sets {@code setIgnoreEntities(true)}, so a template that did
 * carry them would put nothing back. Carriage <i>contents</i> templates were the one exception
 * ({@code CarriageContentsPlacer.captureTemplate}); this is that behaviour, made available to every
 * other template kind.
 *
 * <h2>What a template carries</h2>
 * {@link #carries} is the one membership rule: the three wall-hung {@link #DECOR_TYPES}, the
 * {@link #VEHICLE_TYPES} an author parks in a plot — minecarts — plus every <b>living</b> entity:
 * the mobs an author stands in a plot, and armor stands. Not boats (refused, see
 * {@link #VEHICLE_TYPES}), dropped items, arrows or the rest of the inert {@code MISC} traffic,
 * which is a plot's litter rather than its content.
 *
 * <p>Mobs used to be excluded here on the grounds that the per-cell variant sidecar rolls and spawns
 * them, so carrying one would spawn it twice. That is not true of an editor plot: variant mobs are
 * placed only by the generators ({@code PortalCarriageBuilder}, {@code TrackGenerator},
 * {@code TunnelPlacer}, {@code CarriageContentsPlacer}) at stamp time in a real world, and the
 * editor's plot stamp never places one. The other reason — a villager wandering in and being baked
 * into somebody's build — is answered where it arises rather than here: an editor world switches
 * natural spawning off ({@code EditorQuietRules}), as a builder world already did, so a mob standing
 * in a plot is one the author put there.
 *
 * <p><b>A repeating structure must cap them.</b> A portal room is stamped once per copy across a
 * 121-copy window, so mobs it carries multiply where its pictures merely repeat. The cap is not here
 * — it is in {@code PortalRoomMobs.markDecor}, alongside the one that already bounds variant-rolled
 * mobs, so the two paths cannot between them exceed what either alone would.
 *
 * <h2>Two coordinate frames</h2>
 * {@link #spawn} places at {@code origin + local}, which is right wherever the blocks it decorates
 * stay put — an editor plot, a tunnel, a portal room. A <b>carriage</b> is different: its blocks are
 * stamped in the world only to be lifted into a Sable sub-level the same tick, so decor spawned at
 * stamp time would be left standing on the tracks. There the caller passes the carriage's shipyard
 * origin from the deferred entity pass instead, exactly as the contents pass does.
 *
 * <h2>Ownership marks</h2>
 * {@code mark} is how a caller claims what it spawned. It is not optional bookkeeping: a carriage's
 * decor must carry {@code CarriageContentsPlacer.contentsTagFor} or
 * {@code TrainStaticContentsCarrier} will not move it with the train, and a portal room's must carry
 * {@code PortalRoomMobs}' pair/tile mark or the tiling window's reap cannot tell one copy's frames
 * from its neighbour's.
 */
public final class TemplateDecor {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * The wall-hung decoration a template carries — the inert half of {@link #carries}.
     *
     * <p>All three are {@link MobCategory#MISC}, which is why they need naming: the category rule
     * that admits every mob would turn each of them down.</p>
     */
    public static final Set<String> DECOR_TYPES = Set.of(
        "minecraft:item_frame",
        "minecraft:glow_item_frame",
        "minecraft:painting");

    /**
     * The vehicles every template carries — the minecarts an author parks in a build. Inert like
     * the pictures, with no {@code Health} to announce themselves by, so they need naming too.
     *
     * <p><b>No boats here.</b> A boat stamped onto a moving carriage does not behave: Sable carries
     * it as loose cargo and it never sits right. Rather than save something that is broken on
     * arrival, the editor refuses it where the author can see — {@code VehiclePlacementRules}
     * tells them on placement that the boat will not be saved — and this set leaves it out so
     * the save agrees. A dimensional carriage does not move, and there a boat is fine: see
     * {@link #BOAT_TYPES} and {@link Rule#ROOM}. A minecart works off the rails aboard a carriage
     * (on rails it does not run, which the same notice warns about), so it stays.</p>
     *
     * <p><b>No {@code command_block_minecart}.</b> A shared carriage is downloaded from the relay
     * and stamped into somebody else's world; a command block on wheels would be remote command
     * execution, and no build needs one.</p>
     */
    public static final Set<String> VEHICLE_TYPES = Set.of(
        "minecraft:minecart",
        "minecraft:chest_minecart",
        "minecraft:furnace_minecart",
        "minecraft:tnt_minecart",
        "minecraft:hopper_minecart",
        "minecraft:spawner_minecart");

    /**
     * The boats a template carries only under {@link Rule#ROOM} — a dimensional carriage stands
     * still in its own dimension, so a boat moored in one behaves exactly as it would anywhere.
     */
    public static final Set<String> BOAT_TYPES = Set.of(
        "minecraft:boat",
        "minecraft:chest_boat");

    /**
     * VanillaBackport's cushion, carried only under {@link Rule#ROOM} like the boats: a seat with no
     * {@code Health}, so it needs naming too. Handled as a vehicle because somebody can sit on it.
     */
    static final String CUSHION_TYPE = VariantCushions.ID.toString();

    /**
     * Which entities a template of a given kind carries. The one difference is boats and cushions: a template
     * that rides the train ({@link #CARRIAGE} — carriage shells, parts, corridors, and the
     * tunnels, tracks and pillars that share the rule for want of a reason not to) leaves them
     * out; a dimensional carriage's room ({@link #ROOM}) keeps them.
     */
    public enum Rule {
        /** The default: vehicles are minecarts only. */
        CARRIAGE(false),
        /** A dimensional carriage: minecarts, boats and cushions. */
        ROOM(true);

        private final boolean standsStill;

        Rule(boolean standsStill) {
            this.standsStill = standsStill;
        }

        /** Whether a template under this rule carries {@link #BOAT_TYPES}. */
        public boolean boats() {
            return standsStill;
        }

        boolean vehicle(String id) {
            return VEHICLE_TYPES.contains(id)
                || (standsStill && (BOAT_TYPES.contains(id) || CUSHION_TYPE.equals(id)));
        }
    }


    /** Where a saved vehicle keeps whatever rides it. */
    private static final String PASSENGERS = "Passengers";

    private static final Predicate<Entity> NONE_SPARED = entity -> false;

    private TemplateDecor() {}

    // ---- capture ----

    /**
     * {@link StructureTemplate#fillFromWorld} with the decoration kept.
     *
     * <p>Drop-in for the {@code includeEntities = false} call every editor used to make: entities are
     * pulled in, then everything {@link #carries} turns down is filtered back out, so the arrows,
     * dropped items and boats in a plot are not baked into the saved template while the mob and
     * the minecart the author placed in it are.</p>
     *
     * @param voidBlock the block {@code fillFromWorld} treats as "not part of this template"
     *                  ({@code STRUCTURE_VOID} or {@code AIR}, per the caller's existing choice)
     */
    public static StructureTemplate capture(ServerLevel level, BlockPos origin, Vec3i size,
                                            @Nullable Block voidBlock) {
        return capture(level, origin, size, voidBlock, Rule.CARRIAGE);
    }

    /** {@link #capture} under an explicit {@link Rule} — {@link Rule#ROOM} for a dimensional carriage. */
    public static StructureTemplate capture(ServerLevel level, BlockPos origin, Vec3i size,
                                            @Nullable Block voidBlock, Rule rule) {
        StructureTemplate template = new StructureTemplate();
        template.fillFromWorld(level, origin, size, /*includeEntities*/ true, voidBlock);
        // One round-trip for both filters: the entities a template does not carry, and the
        // flowing fluid it does not either (TemplateFluids). AIR captures never write air cells.
        CompoundTag tag = template.save(new CompoundTag());
        boolean entities = filterEntities(tag, rule);
        boolean fluids = TemplateFluids.dropFlowing(tag, voidBlock != net.minecraft.world.level.block.Blocks.AIR);
        if (!entities && !fluids) return template;
        StructureTemplate filtered = new StructureTemplate();
        filtered.load(level.holderLookup(Registries.BLOCK), tag);
        return filtered;
    }

    /**
     * {@link TemplateFluids#dropFlowing} on an already-captured template — for the save sites that
     * fill a template themselves rather than through {@link #capture}.
     *
     * @param airSaved whether that capture writes air cells (it does unless it ignored AIR)
     */
    public static StructureTemplate withoutFlowingFluid(ServerLevel level, StructureTemplate template,
                                                       boolean airSaved) {
        CompoundTag tag = template.save(new CompoundTag());
        if (!TemplateFluids.dropFlowing(tag, airSaved)) return template;
        StructureTemplate filtered = new StructureTemplate();
        filtered.load(level.holderLookup(Registries.BLOCK), tag);
        return filtered;
    }

    /**
     * Strip every entity that is not decoration out of {@code template}.
     *
     * <p>Through an NBT round-trip rather than the private {@code entities} field — the same idiom
     * {@code StageBlockReplacer} uses to rewrite a palette. Returns {@code template} itself when its
     * entity list is already clean, so the common case pays nothing.</p>
     */
    public static StructureTemplate keepOnlyDecor(ServerLevel level, StructureTemplate template) {
        return keepOnlyDecor(level, template, Rule.CARRIAGE);
    }

    /** {@link #keepOnlyDecor} under an explicit {@link Rule}. */
    public static StructureTemplate keepOnlyDecor(ServerLevel level, StructureTemplate template, Rule rule) {
        CompoundTag tag = template.save(new CompoundTag());
        if (!filterEntities(tag, rule)) return template;

        HolderGetter<Block> blocks = level.holderLookup(Registries.BLOCK);
        StructureTemplate filtered = new StructureTemplate();
        filtered.load(blocks, tag);
        return filtered;
    }

    /**
     * Remove non-decor entries from a saved template's {@code entities} list, in place.
     *
     * @return whether anything was removed — i.e. whether {@code tag} needs reloading
     */
    static boolean filterEntities(CompoundTag tag) {
        return filterEntities(tag, Rule.CARRIAGE);
    }

    static boolean filterEntities(CompoundTag tag, Rule rule) {
        if (!tag.contains("entities", Tag.TAG_LIST)) return false;
        ListTag entities = tag.getList("entities", Tag.TAG_COMPOUND);
        ListTag kept = new ListTag();
        for (int i = 0; i < entities.size(); i++) {
            CompoundTag entry = entities.getCompound(i);
            if (isDecor(entry, rule)) kept.add(entry);
        }
        if (kept.size() == entities.size()) return false;
        tag.put("entities", kept);
        return true;
    }

    /** Whether one saved-template {@code entities} entry is decoration this class owns. */
    static boolean isDecor(CompoundTag entry) {
        return isDecor(entry, Rule.CARRIAGE);
    }

    static boolean isDecor(CompoundTag entry, Rule rule) {
        return carries(entry.getCompound("nbt"), rule);
    }

    /**
     * Whether a template carries the entity this saved NBT describes — see the class javadoc.
     *
     * <p>Three questions, answered off the tag alone so this works wherever an entity list does:
     * during a capture, during a stamp, and on a relay blob with no world in sight.</p>
     *
     * <ol>
     *   <li>Is it one of the three wall-hung {@link #DECOR_TYPES}?</li>
     *   <li>Is it one of the {@link #VEHICLE_TYPES}?</li>
     *   <li>Is it <b>living</b>? {@code LivingEntity.addAdditionalSaveData} writes {@code Health},
     *       and nothing else does — so the tag says so itself, for modded mobs as readily as vanilla
     *       ones. A dropped item, an arrow and an experience orb all lack it.</li>
     * </ol>
     *
     * <p><b>Not {@link MobCategory}.</b> The obvious rule — "carried unless it is {@code MISC}" — is
     * wrong in both directions and quietly so: an armor stand is {@code MISC} and a villager is
     * {@code MISC} too (neither spawns through the mob-cap system), while both are living content an
     * author places on purpose. That rule was written, and the villager is what caught it.</p>
     */
    public static boolean carries(CompoundTag entityNbt) {
        return carries(entityNbt, Rule.CARRIAGE);
    }

    /** {@link #carries} under an explicit {@link Rule}. */
    public static boolean carries(CompoundTag entityNbt, Rule rule) {
        if (entityNbt == null) return false;
        String id = entityNbt.getString("id");
        return DECOR_TYPES.contains(id)
            || rule.vehicle(id)
            || entityNbt.contains("Health", Tag.TAG_FLOAT);
    }

    // ---- spawn ----

    /**
     * Put a template's decoration back at {@code origin}, with no rotation or mirror.
     *
     * @param mark applied to each spawned entity before it is added — the caller's ownership claim
     * @return how many were spawned
     */
    public static int spawn(ServerLevelAccessor level, BlockPos origin, StructureTemplate template,
                            @Nullable Consumer<Entity> mark) {
        return spawn(level, origin, template, null, mark);
    }

    /**
     * Put a template's decoration back, at {@code origin + local}, transformed by {@code settings}.
     *
     * <p>Hand-rolled rather than handed to {@code placeInWorld} by clearing
     * {@code setIgnoreEntities}, for the reason {@code CarriageContentsPlacer} documents: vanilla's
     * entity pass proved unreliable at shipyard coordinates, and every stamp site in this mod already
     * relies on {@code setIgnoreEntities(true)} to keep its own processor chain in charge. The
     * transform itself is vanilla's, step for step ({@code StructureTemplate.placeEntities}) — a
     * carriage part stamped {@code Mirror.FRONT_BACK} onto the other side of the cart must take its
     * pictures across with it, facing the way the wall now faces.</p>
     *
     * @param settings the placement's rotation/mirror, or null for an untransformed stamp
     * @param mark     applied to each spawned entity before it is added — the caller's ownership claim
     * @return how many were spawned
     */
    public static int spawn(ServerLevelAccessor level, BlockPos origin, StructureTemplate template,
                            @Nullable StructurePlaceSettings settings, @Nullable Consumer<Entity> mark) {
        return spawn(level, origin, template, settings, mark, Rule.CARRIAGE);
    }

    /** {@link #spawn} under an explicit {@link Rule} — the stamp gates what it puts back the same way the save did. */
    public static int spawn(ServerLevelAccessor level, BlockPos origin, StructureTemplate template,
                            @Nullable StructurePlaceSettings settings, @Nullable Consumer<Entity> mark,
                            Rule rule) {
        return spawn(level, origin, template, settings, mark, rule, entity -> true);
    }

    /** {@link #spawn} that adds only the entities {@code wanted} accepts, asked once each is in position. */
    public static int spawn(ServerLevelAccessor level, BlockPos origin, StructureTemplate template,
                            @Nullable StructurePlaceSettings settings, @Nullable Consumer<Entity> mark,
                            Rule rule, Predicate<Entity> wanted) {
        List<CompoundTag> entries = entityEntries(template);
        if (entries.isEmpty()) return 0;

        Mirror mirror = settings == null ? Mirror.NONE : settings.getMirror();
        Rotation rotation = settings == null ? Rotation.NONE : settings.getRotation();
        BlockPos pivot = settings == null ? BlockPos.ZERO : settings.getRotationPivot();
        // Vanilla clips entities to the same box it clips blocks to. A pillar's stairs template is
        // stamped through a terrain-clipped box, and a picture on the half that was cut away would
        // otherwise be left hanging in open air.
        BoundingBox clip = settings == null ? null : settings.getBoundingBox();

        int spawned = 0;
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.get(i);
            if (!isDecor(entry, rule)) continue;
            try {
                if (spawnOne(level, origin, entry, mirror, rotation, pivot, clip, mark, wanted, rule)) spawned++;
            } catch (Throwable t) {
                LOGGER.warn("[DungeonTrain] template decor: spawn threw for id={} at origin={}: {}",
                    entry.getCompound("nbt").getString("id"), origin, t.toString());
            }
        }
        return spawned;
    }

    /**
     * A template's {@code entities} entries, in the exact shape {@link StructureTemplate#save} writes
     * them: {@code pos} (three doubles), {@code blockPos} (a LIST of three ints) and {@code nbt} when
     * the info has one — shared, not copied, as {@code save} shares it.
     *
     * <p>Read straight off the template rather than through {@code save}, which serialises every
     * block of the template on each stamp only for this list to be read out of it. Most templates
     * carry no entities, so the common case is one empty-list check.</p>
     */
    static List<CompoundTag> entityEntries(StructureTemplate template) {
        List<StructureTemplate.StructureEntityInfo> infos =
            ((StructureTemplateAccessor) template).dungeontrain$entityInfoList();
        if (infos.isEmpty()) return List.of();
        List<CompoundTag> entries = new ArrayList<>(infos.size());
        for (StructureTemplate.StructureEntityInfo info : infos) {
            CompoundTag entry = new CompoundTag();
            ListTag pos = new ListTag();
            pos.add(DoubleTag.valueOf(info.pos.x));
            pos.add(DoubleTag.valueOf(info.pos.y));
            pos.add(DoubleTag.valueOf(info.pos.z));
            entry.put("pos", pos);
            ListTag blockPos = new ListTag();
            blockPos.add(IntTag.valueOf(info.blockPos.getX()));
            blockPos.add(IntTag.valueOf(info.blockPos.getY()));
            blockPos.add(IntTag.valueOf(info.blockPos.getZ()));
            entry.put("blockPos", blockPos);
            if (info.nbt != null) entry.put("nbt", info.nbt);
            entries.add(entry);
        }
        return entries;
    }

    private static boolean spawnOne(ServerLevelAccessor level, BlockPos origin, CompoundTag entry,
                                    Mirror mirror, Rotation rotation, BlockPos pivot,
                                    @Nullable BoundingBox clip, @Nullable Consumer<Entity> mark,
                                    Predicate<Entity> wanted, Rule rule) {
        if (!entry.contains("nbt", Tag.TAG_COMPOUND) || !entry.contains("pos", Tag.TAG_LIST)) return false;
        ListTag local = entry.getList("pos", Tag.TAG_DOUBLE);
        if (local.size() != 3) return false;

        Vec3 at = StructureTemplate
            .transform(new Vec3(local.getDouble(0), local.getDouble(1), local.getDouble(2)),
                mirror, rotation, pivot)
            .add(origin.getX(), origin.getY(), origin.getZ());
        BlockPos anchor = anchorOf(entry, mirror, rotation, pivot, origin);
        if (clip != null && !clip.isInside(anchor == null ? BlockPos.containing(at) : anchor)) return false;

        // An editor-frozen mob (Settings → Mobs | Blocks) stays a statue when stamped back into a plot
        // and is thawed into a live mob everywhere else — the flags ride the template's NBT.
        CompoundTag nbt = readied(rebase(entry, at, anchor, rule), level, BlockPos.containing(at));
        Optional<Entity> created = EntityType.create(nbt, level.getLevel());
        if (created.isEmpty()) {
            LOGGER.debug("[DungeonTrain] template decor: could not create id={}", nbt.getString("id"));
            return false;
        }
        Entity entity = created.get();
        // Vanilla's own order in StructureTemplate.placeEntities: rotate, then fold the mirror's yaw
        // delta in, then move. A hanging entity reads its facing off its own rotate/mirror overrides,
        // so doing this before the move is what turns a picture to face the mirrored wall.
        float yaw = entity.rotate(rotation);
        yaw += entity.mirror(mirror) - entity.getYRot();
        if (anchor == null) {
            entity.moveTo(at.x, at.y, at.z, yaw, entity.getXRot());
        } else {
            // Deliberately NOT moveTo. A hanging entity takes the position it is handed as its
            // anchor BLOCK, rounding it down; but `at` is the picture's centre, and an even-sized
            // painting's centre sits half a block up and half a block along its wall from the block
            // it hangs on. Rounding that lands one block high and one block over — which is exactly
            // what a stamped painting did. The entity already derived its true position from the
            // TileX/Y/Z rebased above when the NBT loaded, so there is nothing left to move.
            entity.setYRot(yaw);
        }
        if (!wanted.test(entity)) return false;
        // An authored mob must not wander off or despawn. A Mob created from NBT starts with
        // persistence off, so a parrot somebody placed in a room would vanish the first time a player
        // walked far enough away — indistinguishable, from the author's side, from it never having
        // been saved. The same flag {@code CarriageContentsPlacer.spawnVariantMob} sets on a
        // variant-rolled mob, for the same reason, and what makes the live-mob caps meaningful:
        // a count that despawns behind your back cannot be a budget.
        // Its riders are authored with it, so all of this goes for them too.
        seatRiders(entity, nbt, level.getLevel(), mirror, rotation);
        for (Entity part : entity.getSelfAndPassengers().toList()) {
            if (part instanceof Mob mob) mob.setPersistenceRequired();
            if (mark != null) mark.accept(part);
            if (level.addFreshEntity(part)) continue;
            LOGGER.debug("[DungeonTrain] template decor: level rejected {} at {}",
                EntityType.getKey(part.getType()), at);
            if (part == entity) return false;
            part.stopRiding();
        }
        return true;
    }

    /**
     * {@code nbt}, which may be changed, and its riders as they should spawn at {@code at}: each villager
     * rolls its own pigman chance, and an editor-frozen mob is thawed anywhere but in editor space.
     */
    private static CompoundTag readied(CompoundTag nbt, ServerLevelAccessor level, BlockPos at) {
        // World generation runs off the server thread: it seats nobody, and must not ask the level
        // whether this is editor space, which it never is.
        if (level instanceof WorldGenRegion) {
            nbt.remove(PASSENGERS);
            return readied(nbt, games.brennan.dungeontrain.editor.FrozenMobs::thaw);
        }
        return readied(nbt, level.getLevel(), at);
    }

    /** {@link #readied(CompoundTag, ServerLevelAccessor, BlockPos)} for a level that is running. */
    public static CompoundTag readied(CompoundTag nbt, ServerLevel level, BlockPos at) {
        return readied(nbt,
            part -> games.brennan.dungeontrain.editor.FrozenMobs.prepareForSpawn(part, level, at));
    }

    /** {@code nbt} and its riders at every depth, each through a fresh pigman roll and {@code thaw}. */
    static CompoundTag readied(CompoundTag nbt, UnaryOperator<CompoundTag> thaw) {
        games.brennan.dungeontrain.compat.PigmanVillagersBridge.freshRoll(nbt);
        CompoundTag out = thaw.apply(nbt);
        ListTag riders = out.getList(PASSENGERS, Tag.TAG_COMPOUND);
        for (int i = 0; i < riders.size(); i++) riders.set(i, readied(riders.getCompound(i), thaw));
        return out;
    }

    /** Create the riders in {@code nbt} and sit them on {@code vehicle}, which already stands in its place. */
    private static void seatRiders(Entity vehicle, CompoundTag nbt, ServerLevel level, Mirror mirror,
                                   Rotation rotation) {
        ListTag riders = nbt.getList(PASSENGERS, Tag.TAG_COMPOUND);
        for (int i = 0; i < riders.size(); i++) {
            CompoundTag saved = riders.getCompound(i);
            Entity rider = EntityType.create(saved, level).orElse(null);
            if (rider == null || !rider.startRiding(vehicle, /*force*/ true)) {
                LOGGER.debug("[DungeonTrain] template decor: could not seat id={}", saved.getString("id"));
                continue;
            }
            float yaw = rider.rotate(rotation);
            rider.setYRot(yaw + rider.mirror(mirror) - rider.getYRot());
            vehicle.positionRider(rider);
            seatRiders(rider, saved, level, mirror, rotation);
        }
    }

    /**
     * The world block a hanging entry is nailed to, or null when the entry records no anchor.
     *
     * <p>Two position fields, not one. {@code Pos} is where the entity stands; {@code TileX/Y/Z} is
     * the block a hanging entity is nailed to, and leaving that at the authoring world's coordinates
     * is how an item frame ends up invisible or popping off on the first block update.</p>
     */
    @Nullable
    static BlockPos anchorOf(CompoundTag entry, Mirror mirror, Rotation rotation,
                             BlockPos pivot, BlockPos origin) {
        // A LIST of three ints, not an int array: StructureTemplate.save writes blockPos through its
        // own newIntegerList, the same shape it uses for pos. Reading it as TAG_INT_ARRAY silently
        // matched nothing, so every anchor came back null and rebase skipped TileX/Y/Z below —
        // leaving each picture nailed to the coordinates it was authored at, which only shows once a
        // template is stamped somewhere other than where it was captured.
        if (!entry.contains("blockPos", Tag.TAG_LIST)) return null;
        ListTag local = entry.getList("blockPos", Tag.TAG_INT);
        if (local.size() != 3) return null;
        return StructureTemplate
            .transform(new BlockPos(local.getInt(0), local.getInt(1), local.getInt(2)),
                mirror, rotation, pivot)
            .offset(origin);
    }

    /**
     * One entry's entity NBT, moved to {@code at} / {@code anchor} and given a fresh identity.
     *
     * <p>A template stamped at N sites cannot hand every copy the same UUID — MC silently drops the
     * duplicates, so only the first stamp would show its decor.</p>
     */
    static CompoundTag rebase(CompoundTag entry, Vec3 at, @Nullable BlockPos anchor, Rule rule) {
        CompoundTag nbt = entry.getCompound("nbt").copy();
        moveTo(nbt, at, rule);

        if (anchor != null && nbt.contains("TileX", Tag.TAG_INT)) {
            nbt.putInt("TileX", anchor.getX());
            nbt.putInt("TileY", anchor.getY());
            nbt.putInt("TileZ", anchor.getZ());
        }
        return nbt;
    }

    /**
     * {@code nbt} and everything riding it, at {@code at} under new ids.
     *
     * <p>A rider is saved nowhere but inside its vehicle ({@code Entity.save} writes nothing for a
     * passenger), so dropping it here would lose it. It answers to the same {@link Rule} as an entity
     * standing by itself: a downloaded build may not smuggle one in on a minecart.</p>
     */
    private static void moveTo(CompoundTag nbt, Vec3 at, Rule rule) {
        ListTag pos = new ListTag();
        pos.add(DoubleTag.valueOf(at.x));
        pos.add(DoubleTag.valueOf(at.y));
        pos.add(DoubleTag.valueOf(at.z));
        nbt.put("Pos", pos);
        // Stale motion would make a freshly stamped frame lurch; there is no meaningful velocity to
        // carry across a save/load anyway.
        nbt.remove("Motion");
        nbt.putUUID("UUID", UUID.randomUUID());

        ListTag kept = new ListTag();
        for (Tag tag : nbt.getList(PASSENGERS, Tag.TAG_COMPOUND)) {
            CompoundTag rider = (CompoundTag) tag;
            if (!carries(rider, rule) || TemplateEntityUpload.isMinion(rider)) continue;
            moveTo(rider, at, rule);
            kept.add(rider);
        }
        if (kept.isEmpty()) nbt.remove(PASSENGERS);
        else nbt.put(PASSENGERS, kept);
    }

    /** Take away {@code vehicle} and the riders a stamp seats in it again, setting down the others. */
    public static void discardWithRiders(Entity vehicle, Rule rule) {
        for (Entity rider : List.copyOf(vehicle.getPassengers())) {
            if (ridesBack(rider, rule)) discardWithRiders(rider, rule);
        }
        vehicle.discard();
    }

    /**
     * Whether a live rider is laid back with its vehicle: {@link #moveTo}'s answer, on an instance.
     * A minion is not, because it returns to its player by itself.
     */
    private static boolean ridesBack(Entity rider, Rule rule) {
        return carried(rider, rule) && !Minions.isMinion(rider);
    }

    // ---- discard ----

    /**
     * Take the decoration standing in a stamp's footprint away and hang the template's own in its
     * place — the pairing every stamp site wants, kept together so no caller can do one half.
     *
     * <p>The discard is not optional. A stamp is not a move: a plot restamped, or a portal copy
     * re-entering the tiling window, would otherwise hang a second frame through the first, once per
     * pass, for as long as anyone keeps walking.</p>
     *
     * @return how many were spawned
     */
    public static int replace(ServerLevelAccessor level, BlockPos origin, StructureTemplate template,
                              @Nullable StructurePlaceSettings settings, @Nullable Consumer<Entity> mark) {
        return replace(level, origin, template, settings, mark, Rule.CARRIAGE);
    }

    /** {@link #replace} under an explicit {@link Rule}. */
    public static int replace(ServerLevelAccessor level, BlockPos origin, StructureTemplate template,
                              @Nullable StructurePlaceSettings settings, @Nullable Consumer<Entity> mark,
                              Rule rule) {
        return replace(level, origin, template, settings, mark, rule, NONE_SPARED);
    }

    /** {@link #replace} leaving everything {@code spared} accepts standing, although the stamp overlaps it. */
    public static int replace(ServerLevelAccessor level, BlockPos origin, StructureTemplate template,
                              @Nullable StructurePlaceSettings settings, @Nullable Consumer<Entity> mark,
                              Rule rule, Predicate<Entity> spared) {
        discard(level, origin, template, settings, rule, spared);
        return spawn(level, origin, template, settings, mark, rule);
    }

    /**
     * Take away the decoration standing in the footprint {@code template} is about to be stamped
     * into at {@code origin}, under {@code settings}' own mirror and rotation.
     *
     * <p>The transform matters: {@code Mirror.FRONT_BACK} around the default zero pivot puts the
     * stamp's blocks at <b>negative</b> local X, so a box measured forwards from {@code origin} would
     * clear the wrong side of the stamp entirely.</p>
     *
     * <p>Scoped to {@link #DECOR_TYPES} and <b>empty</b> {@link #VEHICLE_TYPES}, so a player's pet,
     * a dropped item, an authored mob or the boat somebody is sitting in is left alone — the callers
     * that want those gone have their own, wider sweeps ({@code EditorPlotEntityClearer},
     * {@code clearIntruders}). Vehicles are in because two minecarts stamped into one spot do what
     * two paintings do not: collide, and shove each other across the deck, once more per pass. An
     * <b>occupied</b> one goes only where the template lays the same one with its own riders.</p>
     *
     * @return how many were removed
     */
    public static int discard(ServerLevelAccessor level, BlockPos origin, StructureTemplate template,
                              @Nullable StructurePlaceSettings settings) {
        return discard(level, origin, template, settings, Rule.CARRIAGE);
    }

    /** {@link #discard} under an explicit {@link Rule}. */
    public static int discard(ServerLevelAccessor level, BlockPos origin, StructureTemplate template,
                              @Nullable StructurePlaceSettings settings, Rule rule) {
        return discard(level, origin, template, settings, rule, NONE_SPARED);
    }

    private static int discard(ServerLevelAccessor level, BlockPos origin, StructureTemplate template,
                               @Nullable StructurePlaceSettings settings, Rule rule, Predicate<Entity> spared) {
        Vec3i size = template.getSize();
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return 0;
        Mirror mirror = settings == null ? Mirror.NONE : settings.getMirror();
        Rotation rotation = settings == null ? Rotation.NONE : settings.getRotation();
        BlockPos pivot = settings == null ? BlockPos.ZERO : settings.getRotationPivot();

        BlockPos a = StructureTemplate.transform(BlockPos.ZERO, mirror, rotation, pivot).offset(origin);
        BlockPos b = StructureTemplate
            .transform(new BlockPos(size.getX() - 1, size.getY() - 1, size.getZ() - 1),
                mirror, rotation, pivot)
            .offset(origin);
        AABB box = new AABB(
            Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
            Math.max(a.getX(), b.getX()) + 1,
            Math.max(a.getY(), b.getY()) + 1,
            Math.max(a.getZ(), b.getZ()) + 1);
        // A template being stamped into a box smaller than itself — which is what a portal room's
        // resize looks like before the author saves again — must not clear the plot next door.
        BoundingBox clip = settings == null ? null : settings.getBoundingBox();
        if (clip != null) {
            box = box.intersect(new AABB(
                clip.minX(), clip.minY(), clip.minZ(),
                clip.maxX() + 1, clip.maxY() + 1, clip.maxZ() + 1));
            if (box.getXsize() <= 0 || box.getYsize() <= 0 || box.getZsize() <= 0) return 0;
        }

        List<Seated> seated = seatedIn(template, mirror, rotation, pivot, origin);
        List<Entity> doomed = level.getEntities((Entity) null, box, e -> !spared.test(e)
            && (isRestamped(e, rule) || isVehicle(e, rule) && isSeatedAgain(e, seated)));
        for (Entity entity : doomed) discardWithRiders(entity, rule);
        return doomed.size();
    }

    /** A vehicle a template lays with somebody in it, and where. */
    private record Seated(String id, Vec3 at) {}

    /** How far an occupied vehicle may have settled and still be the one the template laid. */
    private static final double SETTLED = 0.5;

    private static List<Seated> seatedIn(StructureTemplate template, Mirror mirror, Rotation rotation,
                                         BlockPos pivot, BlockPos origin) {
        List<Seated> seated = new ArrayList<>();
        for (CompoundTag entry : entityEntries(template)) {
            CompoundTag nbt = entry.getCompound("nbt");
            if (nbt.getList(PASSENGERS, Tag.TAG_COMPOUND).isEmpty()) continue;
            ListTag local = entry.getList("pos", Tag.TAG_DOUBLE);
            seated.add(new Seated(nbt.getString("id"), StructureTemplate
                .transform(new Vec3(local.getDouble(0), local.getDouble(1), local.getDouble(2)),
                    mirror, rotation, pivot)
                .add(origin.getX(), origin.getY(), origin.getZ())));
        }
        return seated;
    }

    /** Whether {@code vehicle}, with no player aboard, is one the stamp is about to lay again with its riders. */
    private static boolean isSeatedAgain(Entity vehicle, List<Seated> seated) {
        if (seated.isEmpty()) return false;
        if (vehicle.getRootVehicle().getSelfAndPassengers().anyMatch(part -> part instanceof Player)) return false;
        String id = EntityType.getKey(vehicle.getType()).toString();
        return seated.stream().anyMatch(each ->
            each.id().equals(id) && each.at().distanceTo(vehicle.position()) < SETTLED);
    }

    /**
     * Whether a live entity is one a template carries — {@link #carries}, on an instance.
     *
     * <p>What an owning structure claims: {@code PortalRoomMobs.markDecor} marks exactly these, and
     * an unmarked entity is invisible to the reap that follows. It has to be the same set the
     * template placed, or a room's mobs are spawned once per copy and taken away never.</p>
     */
    public static boolean carried(Entity entity) {
        return carried(entity, Rule.CARRIAGE);
    }

    /** {@link #carried} under an explicit {@link Rule}. */
    public static boolean carried(Entity entity, Rule rule) {
        // A player is a LivingEntity but never decor: the author standing in a plot is not part of
        // the template (StructureTemplate never captures players either), and counting them made
        // every plot read as edited the moment someone walked in.
        if (entity instanceof Player) return false;
        // The live form of the three questions {@link #carries} asks of a tag.
        return entity instanceof LivingEntity || isWallDecor(entity) || isVehicle(entity, rule);
    }

    /**
     * Whether a live entity is one of the three wall-hung {@link #DECOR_TYPES}.
     *
     * <p>Deliberately narrower than {@link #carried} and NOT to be merged with it. This is half of
     * what {@link #discard} clears before a re-stamp, and widening it to every carried type would
     * have a re-stamp delete the mob an author just placed in the plot — and a player's pet standing
     * in the same box with it.</p>
     */
    public static boolean isWallDecor(Entity entity) {
        return entity != null
            && DECOR_TYPES.contains(EntityType.getKey(entity.getType()).toString());
    }

    /** Whether a live entity is a cushion. */
    public static boolean isCushion(Entity entity) {
        return entity != null && VariantCushions.isCushion(EntityType.getKey(entity.getType()));
    }

    /** Whether a live entity is one of the {@link #VEHICLE_TYPES}. */
    public static boolean isVehicle(Entity entity) {
        return isVehicle(entity, Rule.CARRIAGE);
    }

    /** Whether a live entity is a vehicle {@code rule} carries — the minecarts, plus boats and cushions under {@link Rule#ROOM}. */
    public static boolean isVehicle(Entity entity, Rule rule) {
        return entity != null
            && rule.vehicle(EntityType.getKey(entity.getType()).toString());
    }

    /**
     * What a re-stamp takes away before it hangs the template's own: the wall decor, and any
     * carried vehicle nobody is sitting in. The occupied one is spared for the same reason the
     * pet is — it is a player's, not the stamp's.
     */
    static boolean isRestamped(Entity entity, Rule rule) {
        return isWallDecor(entity)
            || (isVehicle(entity, rule) && entity.getPassengers().isEmpty());
    }
}
