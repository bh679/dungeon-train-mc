package games.brennan.dungeontrain.player.leave;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.difficulty.DifficultyApplier;
import games.brennan.dungeontrain.event.AuthorSkinCapture;
import games.brennan.dungeontrain.narrative.AuthorSkinRef;
import games.brennan.playermob.entity.PlayerMobEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.registries.BuiltInRegistries;
import org.joml.Vector3d;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.Optional;
import java.util.UUID;

/**
 * Makes and recognises the body a player leaves on the train: a Player Mob in their skin, name and
 * worn gear that stands still, drops nothing and is no echo.
 *
 * <p>The skin is set as a plain texture URL, not PlayerMob's {@code playermob-profile:} reference, so
 * {@code compat/EchoIdentity} never reads the body as anybody's echo.</p>
 */
public final class LeftBodySpawner {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Scoreboard tag on every left body. */
    public static final String BODY_TAG = "dungeontrain_left_body";

    private static final ResourceLocation PLAYER_MOB_ID = ResourceLocation.fromNamespaceAndPath("playermob", "player_mob");
    private static final String TOTEM_MOD = "dungeontotems";

    private static final String KEY_OWNER = "dungeontrain_left_body_owner";
    private static final String KEY_LOCAL_X = "dungeontrain_left_body_lx";
    private static final String KEY_LOCAL_Y = "dungeontrain_left_body_ly";
    private static final String KEY_LOCAL_Z = "dungeontrain_left_body_lz";

    private static final EquipmentSlot[] WORN_SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET,
        EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
    };

    private LeftBodySpawner() {}

    public static boolean isBody(@Nullable Entity entity) {
        return entity != null && entity.getTags().contains(BODY_TAG);
    }

    /** The player a body stands in for, or {@code null} when the entity is no body. */
    @Nullable
    public static UUID ownerOf(Entity body) {
        CompoundTag data = body.getPersistentData();
        return isBody(body) && data.hasUUID(KEY_OWNER) ? data.getUUID(KEY_OWNER) : null;
    }

    /** Where the body stands on its carriage, in that carriage's own frame. */
    public static Vector3d localSpot(Entity body) {
        CompoundTag data = body.getPersistentData();
        return new Vector3d(data.getDouble(KEY_LOCAL_X), data.getDouble(KEY_LOCAL_Y), data.getDouble(KEY_LOCAL_Z));
    }

    /**
     * Stand a body where {@code player} is. {@code local} is that spot in their carriage's frame, kept
     * on the body so it can be held to the carriage as the train moves. Returns the body's id, or
     * {@code null} when it could not be made (the leave is then an ordinary one).
     */
    @Nullable
    public static UUID spawn(ServerPlayer player, Vector3d local) {
        ServerLevel level = player.serverLevel();
        try {
            Optional<EntityType<?>> type = EntityType.byString(PLAYER_MOB_ID.toString());
            if (type.isEmpty()) return null;
            Entity entity = type.get().create(level);
            if (!(entity instanceof PlayerMobEntity mob)) {
                if (entity != null) entity.discard();
                return null;
            }
            mob.setUUID(UUID.randomUUID());
            mob.moveTo(player.getX(), player.getY(), player.getZ(), player.getYRot(), 0.0f);
            // COMMAND: PlayerMob rolls a body but does not reincarnate anyone into it.
            try {
                mob.finalizeSpawn(level, level.getCurrentDifficultyAt(player.blockPosition()), MobSpawnType.COMMAND, null);
            } catch (RuntimeException ignored) {
                // its defaults are fine
            }

            Optional<AuthorSkinRef> skin = AuthorSkinCapture.capture(player);
            if (skin.isPresent()) {
                mob.setSkinTextureUrl(skin.get().url());
                mob.setSkinSlim(skin.get().slim());
            }
            mob.setCustomName(Component.literal(player.getGameProfile().getName()));
            mob.setCustomNameVisible(true);

            // Copies for looks and armour only: the real items stay in the player's own save.
            mob.getInventory().clearContent();
            for (EquipmentSlot slot : WORN_SLOTS) {
                ItemStack worn = player.getItemBySlot(slot);
                mob.setItemSlot(slot, savesFromDeath(worn) ? ItemStack.EMPTY : worn.copy());
                mob.setDropChance(slot, 0.0f);
            }

            AttributeInstance maxHealth = mob.getAttribute(Attributes.MAX_HEALTH);
            if (maxHealth != null) maxHealth.setBaseValue(player.getMaxHealth());
            mob.setHealth(Math.max(1.0f, Math.min(player.getHealth(), mob.getMaxHealth())));

            mob.addTag(BODY_TAG);
            mob.addTag(DifficultyApplier.APPLIED_TAG); // nothing may roll difficulty gear onto it
            CompoundTag data = mob.getPersistentData();
            data.putUUID(KEY_OWNER, player.getUUID());
            data.putDouble(KEY_LOCAL_X, local.x);
            data.putDouble(KEY_LOCAL_Y, local.y);
            data.putDouble(KEY_LOCAL_Z, local.z);
            mob.setNoAi(true);
            mob.setPersistenceRequired();

            if (!level.addFreshEntity(mob)) {
                LOGGER.warn("[DungeonTrain] Left body: the world refused a body for {}", player.getGameProfile().getName());
                return null;
            }
            return mob.getUUID();
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Left body: could not make one for {}: {}", player.getGameProfile().getName(), e.toString());
            return null;
        }
    }

    /** A totem in a body's hand would save the body; the player's own totem works when they return. */
    static boolean savesFromDeath(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.is(Items.TOTEM_OF_UNDYING)) return true;
        return TOTEM_MOD.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace());
    }
}
