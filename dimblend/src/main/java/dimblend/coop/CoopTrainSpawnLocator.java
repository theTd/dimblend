package dimblend.coop;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.SableCompanion;
import dimblend.worldgen.OakTrackCorridor;
import dimblend.worldgen.RegionBoundaryWall;
import dimblend.worldgen.RotatingChunkGenerator;
import dimblend.worldgen.StarterDepot;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.IntPredicate;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

final class CoopTrainSpawnLocator {
    private static final int X_RADIUS = 24;
    private static final int MIN_SIDE_Z = 12;
    private static final int MAX_SIDE_Z = 48;
    private static final int TRACK_Y_RADIUS = 32;

    private CoopTrainSpawnLocator() {}

    static Optional<Vec3> findLanding(@Nullable ServerLevel level) {
        if (level == null || !(level.getChunkSource().getGenerator() instanceof RotatingChunkGenerator rotating)
                || !ModList.get().isLoaded("sable")) {
            return Optional.empty();
        }
        return SableScan.findFront(level).flatMap(front ->
                findGround(level, rotating, orderedTrainColumns(front.maxX, front.getCenter().z)));
    }

    static Optional<Vec3> findDepotLanding(@Nullable ServerLevel level) {
        if (level == null || !(level.getChunkSource().getGenerator() instanceof RotatingChunkGenerator rotating)) {
            return Optional.empty();
        }
        int startX = StarterDepot.WALL_X + 1;
        List<Column> columns = new ArrayList<>();
        for (int x = startX - 4; x <= startX + 4; x++) {
            for (int z = -4; z <= 4; z++) {
                columns.add(new Column(x, z));
            }
        }
        columns.sort(byDistance(startX + 0.5, 0.5));
        return findGround(level, rotating, columns);
    }

    static Optional<AABB> farthestFront(Stream<AABB> boxes) {
        return boxes.max(Comparator.comparingDouble(box -> box.maxX));
    }

    static List<Column> orderedTrainColumns(double frontX, double centerZ) {
        List<Column> columns = new ArrayList<>();
        int startX = Mth.floor(frontX);
        for (int x = startX - X_RADIUS; x <= startX + X_RADIUS; x++) {
            for (int z = MIN_SIDE_Z; z <= MAX_SIDE_Z; z++) {
                columns.add(new Column(x, z));
                columns.add(new Column(x, -z));
            }
        }
        columns.sort(byDistance(frontX, centerZ));
        return columns;
    }

    private static Comparator<Column> byDistance(double x, double z) {
        return Comparator.comparingDouble(column -> column.distanceSquared(x, z));
    }

    record Column(int x, int z) {
        double distanceSquared(double frontX, double centerZ) {
            double dx = x + 0.5 - frontX;
            double dz = z + 0.5 - centerZ;
            return dx * dx + dz * dz;
        }
    }

    private static Optional<Vec3> findGround(ServerLevel level, RotatingChunkGenerator rotating,
            List<Column> columns) {
        for (Column column : columns) {
            int x = column.x();
            int z = column.z();
            if (!allowsColumn(level.getWorldBorder().isWithinBounds(new BlockPos(x, OakTrackCorridor.TRACK_Y, z)),
                    RegionBoundaryWall.ownsBoundaryColumn(rotating, x),
                    SableCompanion.INSTANCE.isInPlotGrid(level, x >> 4, z >> 4))) {
                continue;
            }
            int minY = level.getMinBuildHeight() + 1;
            int maxY = level.getMaxBuildHeight() - 2;
            int y = findTrackHeight(minY, maxY, height -> isSafeGround(level, new BlockPos(x, height, z)));
            if (y == Integer.MIN_VALUE) {
                int surface = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                if (surface < minY || surface > maxY || !isSafeGround(level, new BlockPos(x, surface, z))) {
                    continue;
                }
                y = surface;
            }
            return Optional.of(new BlockPos(x, y, z).getBottomCenter());
        }
        return Optional.empty();
    }

    static boolean allowsColumn(boolean insideBorder, boolean boundaryWall, boolean plotGrid) {
        return insideBorder && !boundaryWall && !plotGrid;
    }

    static int findTrackHeight(int minY, int maxY, IntPredicate safeAtY) {
        for (int dy = 0; dy <= TRACK_Y_RADIUS; dy++) {
            int above = OakTrackCorridor.TRACK_Y + dy;
            if (above >= minY && above <= maxY && safeAtY.test(above)) {
                return above;
            }
            int below = OakTrackCorridor.TRACK_Y - dy;
            if (dy > 0 && below >= minY && below <= maxY && safeAtY.test(below)) {
                return below;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static boolean isSafeGround(ServerLevel level, BlockPos feet) {
        BlockPos floor = feet.below();
        BlockState ground = level.getBlockState(floor);
        return !isHazard(ground.getBlock()) && ground.getFluidState().isEmpty()
                && ground.isFaceSturdy(level, floor, Direction.UP)
                && isClear(level, feet) && isClear(level, feet.above());
    }

    private static boolean isClear(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return !isHazard(state.getBlock()) && state.getFluidState().isEmpty()
                && state.getCollisionShape(level, pos).isEmpty();
    }

    static boolean isHazard(Block block) {
        return block instanceof BaseFireBlock || block instanceof CampfireBlock || block == Blocks.LAVA
                || block == Blocks.MAGMA_BLOCK || block == Blocks.CACTUS || block == Blocks.SWEET_BERRY_BUSH
                || block == Blocks.WITHER_ROSE || block == Blocks.POWDER_SNOW;
    }

    private static final class SableScan {
        static Optional<AABB> findFront(ServerLevel level) {
            var container = SubLevelContainer.getContainer(level);
            if (container == null) {
                return Optional.empty();
            }
            return farthestFront(container.collectForceLoadedSubLevels().stream()
                    .filter(subLevel -> !subLevel.isRemoved())
                    .map(subLevel -> subLevel.boundingBox().toMojang()));
        }
    }
}
