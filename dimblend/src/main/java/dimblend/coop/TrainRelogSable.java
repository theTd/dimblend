package dimblend.coop;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.mixinterface.player_freezing.PlayerFreezeExtension;
import dev.ryanhcode.sable.network.packets.tcp.ClientboundFreezePlayerPacket;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.storage.HoldingSubLevel;
import dev.ryanhcode.sable.sublevel.storage.holding.GlobalSavedSubLevelPointer;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunk;
import dev.ryanhcode.sable.sublevel.storage.holding.SubLevelHoldingChunkMap;
import dev.ryanhcode.sable.sublevel.tracking_points.SubLevelTrackingPointSavedData;
import dev.ryanhcode.sable.sublevel.tracking_points.TrackingPoint;
import dimblend.coop.TrainRelogState.Watch;
import dimblend.mixin.sable.SubLevelHoldingChunkAccessor;
import dimblend.mixin.sable.SubLevelHoldingChunkMapAccessor;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.UUID;
import java.util.function.LongPredicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** The Sable half of {@link TrainRelogRecovery}. Only reached when Sable is installed. */
public final class TrainRelogSable {
    /** A jump clears 1.25 blocks, so the floor is at most two block cells below the feet. */
    private static final int JUMP_FLOOR_DEPTH = 2;

    private TrainRelogSable() {}

    /**
     * Do what Sable's own login restore does ({@code tracking_points.EntityMixin#sable$load}), but
     * in the player's real level: move them to where the train is now and freeze them to their old
     * spot on it. The stored point stays until the player is settled.
     *
     * <p>A train that is not loaded is left to Sable; {@link #planTickets} only provides the
     * chunks. Forcing it with {@code snatchAndLoad} here would work without chunks, but Sable
     * steps physics for every loaded sub-level whether or not the terrain below has colliders
     * yet, so the train would run on missing track.</p>
     *
     * @return what to wait for; its train is {@code null} when that no longer exists
     */
    static Watch restore(ServerPlayer player, UUID pointId) {
        ServerLevel level = player.serverLevel();
        var point = SubLevelTrackingPointSavedData.getOrLoad(level).take(pointId, false);
        // Without a sub-level the point is only the last known world position of a removed train.
        if (point == null || point.subLevelId() == null || !point.position().isFinite()) {
            return new Watch(level.dimension(), pointId, null, null);
        }
        Vector3dc position = point.position();
        // Sable can use setPosRaw because the rest of Entity#load rebuilds the bounding box and
        // the old position; here that already ran for the stale position.
        player.setPos(position.x(), position.y(), position.z());
        player.setOldPosAndRot();
        Vector3d anchor = new Vector3d(point.localAnchor()).add(0.0, 0.2, 0.0);
        ((PlayerFreezeExtension) player).sable$freezeTo(point.subLevelId(), anchor);
        return new Watch(level.dimension(), pointId, point.subLevelId(), anchor);
    }

    static void forgetPoint(ServerLevel level, UUID pointId) {
        SubLevelTrackingPointSavedData.getOrLoad(level).removeTrackingPoint(pointId);
    }

    static boolean isFrozen(ServerPlayer player) {
        return ((PlayerFreezeExtension) player).sable$getFrozenToSubLevel() != null;
    }

    /** The client needs no packet: changing dimension or respawning gives it a new player object. */
    static void unfreeze(ServerPlayer player) {
        ((PlayerFreezeExtension) player).sable$freezeTo(null, null);
    }

    static boolean isOnTrain(ServerPlayer player) {
        var train = SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player);
        return train != null && !(train instanceof SubLevel subLevel && subLevel.isRemoved());
    }

    static boolean isLoaded(ServerLevel level, @Nullable UUID trainId) {
        var container = trainId == null ? null : SubLevelContainer.getContainer(level);
        SubLevel train = container == null ? null : container.getSubLevel(trainId);
        return train != null && !train.isRemoved();
    }

    static boolean isOnForceLoadedTrain(ServerPlayer player) {
        ServerSubLevelContainer container = SubLevelContainer.getContainer(player.serverLevel());
        return container != null
                && SableCompanion.INSTANCE.getTrackingOrVehicleSubLevel(player) instanceof ServerSubLevel train
                && container.collectForceLoadedSubLevels().contains(train);
    }

    /**
     * Put a player onto their loaded train the way Sable's {@code ServerPlayerMixin#sable$kick}
     * does. The client may have run out of its own freeze and be falling at the old spot, so
     * unlike Sable also send the position and freeze the client again: it lets go by itself once
     * it has received the train.
     */
    static void board(ServerPlayer player, Watch watch) {
        PlayerFreezeExtension freeze = (PlayerFreezeExtension) player;
        freeze.sable$freezeTo(watch.train, watch.anchor);
        freeze.sable$teleport();
        freeze.sable$freezeTo(null, null);
        player.connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
        player.connection.resetPosition();
        player.connection.send(new ClientboundCustomPayloadPacket(
                new ClientboundFreezePlayerPacket(watch.train, watch.anchor)));
    }

    /**
     * The chunks Sable needs before it brings the player's train back, as chunk to region ticket
     * distance.
     *
     * <p>Sable reads a stored train when the chunk it was filed under loads, and spawns it, with
     * its whole chain, once every chunk below the chain is in block-ticking range. That range is
     * only a ticket level, so ask for it after all those chunks are really there: the far end of
     * the train must not start falling through terrain that is still being read.</p>
     */
    static Long2IntMap planTickets(ServerPlayer player, Watch watch) {
        ServerLevel level = player.serverLevel();
        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        LongPredicate plotGrid = chunk -> container.inBounds(ChunkPos.getX(chunk), ChunkPos.getZ(chunk));
        LongSet chunks = new LongOpenHashSet();
        if (!addTrainChunks(chunks, level, container, watch, plotGrid)) {
            chunks.clear();
        }
        boolean terrainReady = chunks.longStream().allMatch(chunk ->
                level.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)) != null);
        Long2IntMap tickets = new Long2IntOpenHashMap();
        chunks.forEach(chunk -> tickets.put(chunk,
                terrainReady ? TrainRelogTickets.BLOCK_TICKING : TrainRelogTickets.LOADED));
        // Sable boards the player in their own tick, which needs one level more than the train.
        long playerChunk = player.chunkPosition().toLong();
        if (!plotGrid.test(playerChunk)) {
            tickets.put(playerChunk, TrainRelogTickets.ENTITY_TICKING);
        }
        return tickets;
    }

    /** @return {@code false} when the train is too large or broken to load it for one player */
    private static boolean addTrainChunks(LongSet chunks, ServerLevel level, ServerSubLevelContainer container,
            Watch watch, LongPredicate plotGrid) {
        SubLevelHoldingChunkMap holding = container.getHoldingChunkMap();
        HoldingSubLevel held = holding.getHoldingSubLevel(watch.train);
        if (held == null) {
            // Still on disk. Its chain is only known after the chunk it is filed under has loaded.
            TrackingPoint point = SubLevelTrackingPointSavedData.getOrLoad(level).getTrackingPoint(watch.point);
            if (point != null && point.lastSavedSubLevelPointer() != null) {
                addFiledChunk(chunks, point.lastSavedSubLevelPointer(), plotGrid);
            }
            return true;
        }
        // A train that moved since it was saved still has its old pointer, and loading that chunk
        // would bring in a second, outdated copy. Only use it when the train really came from there.
        GlobalSavedSubLevelPointer pointer = held.pointer();
        SubLevelHoldingChunk filed = pointer == null ? null : ((SubLevelHoldingChunkMapAccessor) holding)
                .dimblend$getLoadedHoldingChunks().get(pointer.chunkPos().toLong());
        if (filed != null && ((SubLevelHoldingChunkAccessor) filed).dimblend$getLoadedHoldingSubLevelsMap()
                .containsKey(watch.train)) {
            addFiledChunk(chunks, pointer, plotGrid);
        }
        if (!coverChunks(chunks, held, plotGrid)) {
            return false;
        }
        for (UUID id : held.data().dependencies()) {
            HoldingSubLevel car = holding.getHoldingSubLevel(id);
            if (car != null && !coverChunks(chunks, car, plotGrid)) {
                return false;
            }
        }
        return true;
    }

    private static void addFiledChunk(LongSet chunks, GlobalSavedSubLevelPointer pointer, LongPredicate plotGrid) {
        long chunk = pointer.chunkPos().toLong();
        if (!plotGrid.test(chunk)) {
            chunks.add(chunk);
        }
    }

    private static boolean coverChunks(LongSet chunks, HoldingSubLevel car, LongPredicate plotGrid) {
        BoundingBox3dc bounds = car.data().bounds();
        return TrainRelogPolicy.coverChunks(chunks, bounds.minX(), bounds.minZ(), bounds.maxX(), bounds.maxZ(),
                plotGrid);
    }

    /**
     * Tell the points on a train where it was saved for the first time.
     *
     * <p>Sable files a train that unloads before its first save without a pointer, and gives it
     * one at the next save. It then updates only the points that already had the old pointer, so
     * points made before that keep none and lose the train once it leaves memory.</p>
     */
    public static void onFirstSave(ServerLevel level, UUID trainId, @Nullable GlobalSavedSubLevelPointer pointer) {
        if (pointer == null) {
            return;
        }
        var points = SubLevelTrackingPointSavedData.getOrLoad(level);
        for (var entry : points.getAllTrackingPoints()) {
            TrackingPoint point = entry.getValue();
            if (point.inSubLevel() && point.lastSavedSubLevelPointer() == null && trainId.equals(point.subLevelID())) {
                points.setTrackingPoint(entry.getKey(), new TrackingPoint(true, trainId, pointer, point.point(), null));
            }
        }
    }

    /**
     * Record a login point for an airborne player who is no longer tracked but still directly
     * above the floor of the train they were last tracked on. Looks at the train's own blocks, not
     * its world bounding box, so a pedestrian hopping next to the train does not qualify.
     */
    @Nullable
    static UUID midJumpLoginPoint(ServerPlayer player) {
        if (Sable.HELPER.getTrackingSubLevel(player) != null
                || !(Sable.HELPER.getLastTrackingSubLevel(player) instanceof ServerSubLevel train)
                || train.isRemoved()) {
            return null;
        }
        ServerLevel level = player.serverLevel();
        BlockPos feet = BlockPos.containing(JOMLConversion.toMojang(
                train.logicalPose().transformPositionInverse(JOMLConversion.toJOML(player.position()))));
        // Never load a chunk while saving a player.
        LevelChunk plot = level.getChunkSource().getChunkNow(feet.getX() >> 4, feet.getZ() >> 4);
        if (plot == null) {
            return null;
        }
        for (int depth = 0; depth <= JUMP_FLOOR_DEPTH; depth++) {
            BlockPos below = feet.below(depth);
            if (Sable.HELPER.getContaining(level, below) == train
                    && !plot.getBlockState(below).getCollisionShape(level, below).isEmpty()) {
                return SubLevelTrackingPointSavedData.getOrLoad(level).generateTrackingPoint(player, train);
            }
        }
        return null;
    }
}
