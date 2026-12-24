package dimblend.coop;

import com.mojang.serialization.Dynamic;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.UUID;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;

/**
 * Rules for players who logged out on a Sable train and come back. No Sable or server type in
 * here, so every branch is unit-testable; {@link TrainRelogRecovery} applies them.
 */
final class TrainRelogPolicy {
    /** NBT key Sable writes when a player is saved while standing or sitting on a sub-level. */
    static final String LOGIN_POINT = "LoginPoint";

    /**
     * Most chunks one waiting player may keep loaded. A straight 300 block train needs about 60,
     * and 289 is what a single player loads at view distance 8.
     */
    static final int MAX_TICKET_CHUNKS = 256;

    private TrainRelogPolicy() {}

    /**
     * What the player's save said about the train they logged out on.
     *
     * @param dimension the dimension vanilla is going to put the player into
     * @param point the login point, valid only in that dimension
     */
    record SavedLogin(ResourceKey<Level> dimension, UUID point) {
        /**
         * Whether the login point belongs to the level the player ended up in. It does not when
         * the saved dimension no longer exists and vanilla fell back to the overworld: the entry
         * there, if any, is for some older ride.
         */
        boolean restoresIn(ResourceKey<Level> actual) {
            return this.dimension.equals(actual);
        }
    }

    enum Step {
        /** Frozen until the train loads. */
        WAIT,
        /** The train is there but Sable is not putting the player onto it: do it ourselves. */
        BOARD,
        /** On a train. */
        ABOARD,
        /** The train is not coming back: send the player through the warp gate return. */
        WARP,
        /** Dead (they respawn by themselves) or gone to another dimension: leave them there. */
        CANCEL,
        /** Logged out or replaced by a respawn. Their save may still need the login point. */
        DROP
    }

    /** Same lookup as {@code PlayerList#placeNewPlayer}, including its overworld default. */
    static ResourceKey<Level> loginDimension(CompoundTag tag) {
        return DimensionType.parseLegacy(new Dynamic<>(NbtOps.INSTANCE, tag.get("Dimension")))
                .result().orElse(Level.OVERWORLD);
    }

    /** @return {@code null} when the player did not log out on a train */
    @Nullable
    static SavedLogin savedLogin(CompoundTag tag) {
        return tag.hasUUID(LOGIN_POINT) ? new SavedLogin(loginDimension(tag), tag.getUUID(LOGIN_POINT)) : null;
    }

    /**
     * Run {@code Entity#load} without Sable seeing the login point.
     *
     * <p>Sable resolves the point inside {@code Entity#load}, against the level the player object
     * holds at that moment. {@code PlayerList} creates that object in the overworld and only
     * assigns the saved dimension after loading, so for any other dimension the lookup misses and
     * can even consume an unrelated overworld entry of the same player. Sable also deletes the
     * entry right there, before the player is back on the train.</p>
     *
     * <p>The tag gets the point back in every case: in single player it is the world's own
     * {@code loadedPlayerTag}, which is written out again with {@code level.dat}.</p>
     */
    static void loadWithoutLoginPoint(CompoundTag tag, SavedLogin login, Runnable load) {
        tag.remove(LOGIN_POINT);
        try {
            load.run();
        } finally {
            tag.putUUID(LOGIN_POINT, login.point());
        }
    }

    /**
     * Decide the next step for a player who logged out on a train.
     *
     * @param inOrigin still in the level they logged in to
     * @param frozen Sable is holding the player until their train loads (at most 160 ticks)
     * @param trainLoaded the train the player was restored to is loaded
     * @param trainWasLoaded it already was one server tick ago. Sable boards a frozen player in
     *     the player's own tick, which needs an entity-ticking chunk while the train only needs
     *     block-ticking ones. Frozen for a whole tick next to a loaded train means it will not
     *     happen by itself.
     * @param onTrain standing on or riding any live sub-level
     */
    static Step next(boolean alive, boolean inOrigin, boolean frozen, boolean trainLoaded,
            boolean trainWasLoaded, boolean onTrain) {
        if (!alive || !inOrigin) {
            return Step.CANCEL;
        }
        if (frozen) {
            return trainLoaded && trainWasLoaded ? Step.BOARD : Step.WAIT;
        }
        if (onTrain) {
            return Step.ABOARD;
        }
        return trainLoaded ? Step.BOARD : Step.WARP;
    }

    /**
     * Add the chunks Sable wants block-ticking before it loads a stored sub-level with these
     * bounds: the same one block margin as {@code SubLevelHoldingChunk#canLoadSubLevel}.
     *
     * @param plotGrid chunks of Sable's plot grid, which must never get a ticket
     * @return {@code false} when the bounds are broken or the total passes
     *     {@link #MAX_TICKET_CHUNKS}; the caller must then not use {@code chunks}
     */
    static boolean coverChunks(LongSet chunks, double minX, double minZ, double maxX, double maxZ,
            LongPredicate plotGrid) {
        if (!Double.isFinite(minX) || !Double.isFinite(minZ) || !Double.isFinite(maxX) || !Double.isFinite(maxZ)
                || (maxX - minX) / 16.0 > MAX_TICKET_CHUNKS || (maxZ - minZ) / 16.0 > MAX_TICKET_CHUNKS) {
            return false;
        }
        int fromX = Mth.floor(minX - 1.0) >> 4;
        int fromZ = Mth.floor(minZ - 1.0) >> 4;
        int toX = Mth.floor(maxX + 1.0) >> 4;
        int toZ = Mth.floor(maxZ + 1.0) >> 4;
        for (int x = fromX; x <= toX; x++) {
            for (int z = fromZ; z <= toZ; z++) {
                long chunk = ChunkPos.asLong(x, z);
                if (!plotGrid.test(chunk) && chunks.add(chunk) && chunks.size() > MAX_TICKET_CHUNKS) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Whether a player without a tracked sub-level is merely mid-jump. Sable drops the tracked
     * sub-level around the top of a jump, and a save in that window has no login point at all.
     * The caller still has to find train blocks right below the player.
     */
    static boolean mayBeMidJump(boolean alive, boolean spectator, boolean onGround, boolean flying,
            boolean gliding, boolean passenger) {
        return alive && !spectator && !onGround && !flying && !gliding && !passenger;
    }
}
