package dimblend.blocks.compat.create.pullswitch.client;

import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import dimblend.blocks.compat.create.pullswitch.PullRingSwitchBlock;
import dimblend.blocks.compat.create.pullswitch.PullRingSwitchFrequencySlot;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

public final class PullRingSwitchOverhangPick {
    private static final double PACKET_OFFSET_LIMIT = 0.989;
    private static final double DISTANCE_TOLERANCE = 1.0e-7;

    private PullRingSwitchOverhangPick() {
    }

    public static HitResult extend(ClientLevel level, Entity camera, float partialTick, double range, HitResult normal) {
        boolean sable = ModList.get().isLoaded("sable");
        Vec3 start = sable ? PullRingSwitchSableOverhangPick.eyePosition(camera, partialTick)
                : camera.getEyePosition(partialTick);
        Vec3 end = start.add(camera.getViewVector(partialTick).scale(range));
        UnaryOperator<Vec3> toWorld = sable ? point -> PullRingSwitchSableOverhangPick.toWorld(level, point, partialTick)
                : UnaryOperator.identity();
        BestHit best = new BestHit(level, camera, start, end, toWorld, normal, range);
        scan(level, start, end, UnaryOperator.identity(),
                pos -> !sable || PullRingSwitchSableOverhangPick.isInMainLevel(level, pos), best);
        if (sable) {
            PullRingSwitchSableOverhangPick.scanSubLevels(level, start, end, partialTick, best);
        }
        return best.result == null ? normal : best.result;
    }

    public static HitResult clamp(ClientLevel level, HitResult result) {
        if (!(result instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !(level.getBlockState(hit.getBlockPos()).getBlock() instanceof PullRingSwitchBlock)) {
            return result;
        }
        Vec3 center = Vec3.atCenterOf(hit.getBlockPos());
        Vec3 offset = hit.getLocation().subtract(center);
        Vec3 clamped = center.add(Mth.clamp(offset.x, -PACKET_OFFSET_LIMIT, PACKET_OFFSET_LIMIT),
                Mth.clamp(offset.y, -PACKET_OFFSET_LIMIT, PACKET_OFFSET_LIMIT),
                Mth.clamp(offset.z, -PACKET_OFFSET_LIMIT, PACKET_OFFSET_LIMIT));
        return new BlockHitResult(clamped, hit.getDirection(), hit.getBlockPos(), hit.isInside());
    }

    static void scan(ClientLevel level, Vec3 start, Vec3 end, UnaryOperator<Vec3> toWorld,
            Predicate<BlockPos> ownsAnchor, BestHit best) {
        BlockGetter.<Void, BestHit>traverseBlocks(start, end, best, (hit, pos) -> {
            if (level.hasChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()))) {
                scanAnchor(level, pos, start, end, toWorld, ownsAnchor, hit);
                scanAnchor(level, pos.above(), start, end, toWorld, ownsAnchor, hit);
            }
            return null;
        }, ignored -> null);
    }

    private static void scanAnchor(ClientLevel level, BlockPos pos, Vec3 start, Vec3 end, UnaryOperator<Vec3> toWorld,
            Predicate<BlockPos> ownsAnchor, BestHit best) {
        var state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof PullRingSwitchBlock) || !ownsAnchor.test(pos)) {
            return;
        }
        BlockPos anchor = pos.immutable();
        // The broad interaction column overlaps the plates when viewed from directly underneath.
        BlockHitResult plate = PullRingSwitchFrequencySlot.pickingShape(state).clip(start, end, anchor);
        if (plate != null && best.consider(plate, toWorld, true)) {
            return;
        }
        BlockHitResult overhang = PullRingSwitchBlock.pickingShape(state).clip(start, end, anchor);
        if (overhang != null) {
            best.consider(overhang, toWorld, false);
        }
    }

    static final class BestHit {
        private final ClientLevel level;
        private final Entity camera;
        private final Vec3 start;
        private final Vec3 end;
        private final UnaryOperator<Vec3> toWorld;
        private final BlockHitResult normal;
        private final double normalDistanceSq;
        private double bestDistanceSq;
        private BlockHitResult result;

        BestHit(ClientLevel level, Entity camera, Vec3 start, Vec3 end, UnaryOperator<Vec3> toWorld, HitResult normal,
                double range) {
            this.level = level;
            this.camera = camera;
            this.start = start;
            this.end = end;
            this.toWorld = toWorld;
            this.normal = normal instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null;
            this.normalDistanceSq = this.normal == null ? Double.POSITIVE_INFINITY
                    : start.distanceToSqr(toWorld.apply(this.normal.getLocation()));
            this.bestDistanceSq = range * range;
        }

        boolean consider(BlockHitResult candidate, UnaryOperator<Vec3> candidateToWorld, boolean plate) {
            double distanceSq = start.distanceToSqr(candidateToWorld.apply(candidate.getLocation()));
            if (distanceSq >= bestDistanceSq) {
                return plate && result != null && result.getBlockPos().equals(candidate.getBlockPos());
            }
            if (distanceSq >= normalDistanceSq
                    && (!plate || normal == null || !normal.getBlockPos().equals(candidate.getBlockPos()))) {
                return false;
            }
            if (plate && plateOccluded(distanceSq)) {
                return false;
            }
            result = candidate;
            bestDistanceSq = distanceSq;
            return true;
        }

        private boolean plateOccluded(double plateDistanceSq) {
            // A virtual column hit can hide a real blocker in front of the plate.
            BlockHitResult blocker = level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, camera));
            return blocker.getType() == HitResult.Type.BLOCK
                    && start.distanceToSqr(toWorld.apply(blocker.getLocation())) + DISTANCE_TOLERANCE < plateDistanceSq;
        }
    }
}
