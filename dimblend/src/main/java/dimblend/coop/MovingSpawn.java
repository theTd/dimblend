package dimblend.coop;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.mixinterface.player_freezing.PlayerFreezeExtension;
import dev.ryanhcode.sable.mixinterface.respawn_point.ServerPlayerRespawnExtension;
import dev.ryanhcode.sable.network.packets.tcp.ClientboundFreezePlayerPacket;
import dev.ryanhcode.sable.sublevel.tracking_points.SubLevelTrackingPointSavedData;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

public final class MovingSpawn {
    private MovingSpawn() {}

    public static boolean hasTrackingPoint(ServerPlayer player) {
        return ((ServerPlayerRespawnExtension) player).sable$getRespawnPoint() != null;
    }

    @Nullable
    static DimensionTransition resolve(ServerPlayer player) {
        Spawn spawn = resolve(player, false);
        return spawn == null ? null : spawn.transition();
    }

    @Nullable
    public static Spawn resolveBedOnly(ServerPlayer player) {
        return player.isRespawnForced() ? null : resolve(player, true);
    }

    @Nullable
    private static Spawn resolve(ServerPlayer player, boolean bedOnly) {
        ServerLevel target = player.serverLevel().getServer().getLevel(player.getRespawnDimension());
        if (target == null) {
            return null;
        }
        UUID pointId = ((ServerPlayerRespawnExtension) player).sable$getRespawnPoint();
        var data = SubLevelTrackingPointSavedData.getOrLoad(target);
        var trackingPoint = data.getTrackingPoint(pointId);
        if (trackingPoint == null || (bedOnly && !trackingPoint.inSubLevel())) {
            return null;
        }
        BlockPos bed = BlockPos.containing(trackingPoint.point().x, trackingPoint.point().y, trackingPoint.point().z);
        if (!trackingPoint.inSubLevel()) {
            return standUp(target, bed, player.getRespawnAngle(), false).map(stand -> new Spawn(
                    new DimensionTransition(target, stand, Vec3.ZERO, player.getRespawnAngle(), 0.0F,
                            DimensionTransition.DO_NOTHING), Vec3.atBottomCenterOf(bed))).orElse(null);
        }
        var container = SubLevelContainer.getContainer(target);
        UUID subLevelId = trackingPoint.subLevelID();
        if (container == null || subLevelId == null) {
            return null;
        }

        var subLevel = container.getSubLevel(subLevelId);
        if (subLevel == null) {
            var holding = container.getHoldingChunkMap();
            var held = holding.getHoldingSubLevel(subLevelId);
            var pointer = held != null ? held.pointer() : trackingPoint.lastSavedSubLevelPointer();
            if (pointer != null) {
                holding.snatchAndLoad(pointer, subLevelId);
                subLevel = container.getSubLevel(subLevelId);
            }
        }
        if (subLevel == null || subLevel.isRemoved() || Sable.HELPER.getContaining(target, bed) != subLevel) {
            return null;
        }
        // Sable's normal resolver accepts a saved point even when the bed there was broken.
        // Resolve a stand-up cell in the plot first, then project it and freeze on that cell.
        Optional<Vec3> localSpawn = standUp(target, bed, player.getRespawnAngle(), bedOnly);
        if (localSpawn.isEmpty()) {
            return null;
        }
        Vec3 stand = localSpawn.get();
        if (Sable.HELPER.getContaining(target, stand) != subLevel) {
            return null;
        }
        Vector3d anchor = new Vector3d(stand.x, stand.y, stand.z);
        Vec3 worldSpawn = JOMLConversion.toMojang(subLevel.logicalPose().transformPosition(new Vector3d(anchor)));
        DimensionTransition transition = new DimensionTransition(target, worldSpawn, Vec3.ZERO,
                player.getRespawnAngle(), 0.0F,
                entity -> {
                    ((PlayerFreezeExtension) entity).sable$freezeTo(subLevelId, anchor);
                    player.connection.send(new ClientboundCustomPayloadPacket(
                            new ClientboundFreezePlayerPacket(subLevelId, anchor)));
                });
        Vec3 worldBed = JOMLConversion.toMojang(subLevel.logicalPose().transformPosition(
                new Vector3d(bed.getX() + 0.5, bed.getY(), bed.getZ() + 0.5)));
        return new Spawn(transition, worldBed);
    }

    private static Optional<Vec3> standUp(ServerLevel target, BlockPos bed, float angle, boolean bedOnly) {
        var state = target.getBlockState(bed);
        if (state.getBlock() instanceof BedBlock && BedBlock.canSetSpawn(target)) {
            return BedBlock.findStandUpPosition(EntityType.PLAYER, target, bed, state.getValue(BedBlock.FACING), angle);
        }
        if (bedOnly) {
            return Optional.empty();
        }
        return state.getRespawnPosition(EntityType.PLAYER, target, bed, angle)
                .map(ServerPlayer.RespawnPosAngle::position);
    }

    public record Spawn(DimensionTransition transition, Vec3 worldBed) {}
}
