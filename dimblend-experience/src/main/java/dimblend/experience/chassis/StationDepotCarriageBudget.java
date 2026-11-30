package dimblend.experience.chassis;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder;
import dimblend.DimBlendRegistries;
import dimblend.worldgen.BandIndex;
import dimblend.worldgen.RotatingChunkGenerator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * R6 gate: how many cars sit near the players right now.
 *
 * <p><b>What the requirement asks.</b> The depot hands out a free carriage only while the save
 * holds at most a set number of force-loaded Sable structures that contain chassis-frame blocks;
 * past that it is skipped. The number is the panel's {@code station_carriage_limit} (3-11,
 * default 6).
 *
 * <p><b>Why the count is limited to one band around players.</b> Counting the whole save meant the
 * player's own parked train, a car left behind ten bands ago, and pre-placed cars at spawn all
 * consumed the budget of a depot at the far end of the line — six cars parked behind the player
 * could block every future depot. A band is the rotating dimension's natural unit
 * ({@code band_size}, default 2048 blocks along X); "within one band of an online player" keeps
 * the cars that are actually in play. Cars farther than that still exist and are still purged by
 * the region purge when their terrain is deleted; they simply do not compete with a depot the
 * player is standing at.
 *
 * <p><b>Why the decision is a pure function plus a level-backed walk.</b> The interesting part —
 * "is this structure a car, and is it near a player" — is arithmetic nobody can check in game, so
 * it lives in {@link #admits}, {@link #holdsFrameBlock}, {@link #withinBand} and
 * {@link #countWithinBand}, and the walk over the world only feeds them. Tests pin the decision
 * without a running server.
 *
 * <p><b>Why force-loaded.</b> A car the player left somewhere unloaded is not "available to
 * connect" in any sense the player can see, and Sable keeps a force-loaded car alive across chunk
 * unloads — so the force-load ticket set is exactly the set of cars that exist right now.
 * Spectators are skipped: they do not load chunks and must not hold a depot's budget open.
 */
public final class StationDepotCarriageBudget {
    private StationDepotCarriageBudget() {
    }

    /**
     * Whether one more car may be handed out.
     *
     * @param existing force-loaded frame-carrying structures near the players
     * @param limit    the panel's limit
     */
    public static boolean admits(int existing, int limit) {
        return existing < limit;
    }

    /**
     * Whether a car block counts as a chassis frame.
     *
     * <p>「车架方块」 already has one definition in this crew: {@code dimblend.carwash.chassis
     * .ChassisBlocks.isChassis} calls the inverted creative copycat panel and the vertical
     * copycat slab the frame. It also excludes the clean variants, but only because those
     * never take dirt — a car built by this crew's own chassis code uses them for the
     * end steps ({@code N} in the blueprint), so a clean slab on its own is still a car
     * block.
     *
     * <p><b>Matched by block id, not by orientation.</b> The carwash identity also looks at
     * {@code FACING} and {@code SLAB_TYPE}. Here it does not, and that is deliberate:
     * the creative copycat blocks exist only to build cars, so counting a structure that
     * merely contains one errs toward counting it. Erring that way hands out one too few,
     * which is recoverable; handing out one too many is not.
     *
     * <p>Matched on the registry id so no implementation class is imported across the module
     * boundary, the same rule {@code dimblend.carwash.chassis.ChassisBlocks} follows.
     */
    public static boolean holdsFrameBlock(String blockId) {
        if (blockId == null) {
            return false;
        }
        return switch (blockId) {
            case "dimblend_blocks:creative_copycat_panel",
                    "dimblend_blocks:creative_copycat_slab",
                    "dimblend_blocks:creative_clean_copycat_slab" -> true;
            default -> false;
        };
    }

    /** Whether {@code carX} is at most one band (inclusive) from {@code playerX}. */
    public static boolean withinBand(double carX, double playerX, int bandSize) {
        if (bandSize <= 0) {
            return false;
        }
        return Math.abs(carX - playerX) <= bandSize;
    }

    /**
     * Counts cars whose X is within one band of at least one player X. A car near two players is
     * counted once. Empty player list (or an unusable band size) counts nothing: with nobody in
     * the level there is no "near the players" to speak of.
     */
    public static int countWithinBand(double[] carXs, double[] playerXs, int bandSize) {
        if (carXs == null || playerXs == null || playerXs.length == 0 || bandSize <= 0) {
            return 0;
        }
        int count = 0;
        for (double carX : carXs) {
            if (nearPlayer(carX, playerXs, bandSize)) {
                count++;
            }
        }
        return count;
    }

    /** Configured band width of the rotating level, or the default when it is not loaded. */
    public static int bandSize(ServerLevel anyLevel) {
        MinecraftServer server = anyLevel.getServer();
        if (server != null) {
            ServerLevel rotating = server.getLevel(DimBlendRegistries.ROTATING_LEVEL);
            if (rotating != null
                    && rotating.getChunkSource().getGenerator() instanceof RotatingChunkGenerator generator) {
                return generator.bandSize();
            }
        }
        return BandIndex.DEFAULT_BAND_SIZE;
    }

    /** Reserve at least half the global capacity for cars outside the requesting band. */
    static boolean admits(int globalCars, int bandCars, int limit) {
        return admits(globalCars, limit) && bandCars < limit / 2;
    }

    /** Spatial band along X, including repeated occurrences of the same generator delegate. */
    static int spatialBand(double x, int bandSize) {
        return (int) Math.floor(x / bandSize);
    }

    record Counts(int global, int band) {
    }

    static Counts countCars(ServerLevel siteLevel, BlockPos center,
                            List<StationDepotAssemblyData.Site> pendingSites) {
        int bandSize = bandSize(siteLevel);
        int targetBand = spatialBand(center.getX(), bandSize);
        int globalCars = 0;
        int bandCars = 0;
        for (ServerLevel level : siteLevel.getServer().getAllLevels()) {
            double[] playerXs = level.players().stream()
                    .filter(player -> player.isAlive() && !player.isSpectator())
                    .mapToDouble(ServerPlayer::getX).toArray();
            if (playerXs.length == 0) {
                continue;
            }
            var container = SubLevelContainer.getContainer(level);
            if (container == null) {
                continue;
            }
            for (ServerSubLevel subLevel : container.collectForceLoadedSubLevels()) {
                if (subLevel.isRemoved()) {
                    continue;
                }
                double x = subLevel.logicalPose().position().x();
                if (nearPlayer(x, playerXs, bandSize) && carriesFrame(subLevel)) {
                    globalCars++;
                    if (level == siteLevel && spatialBand(x, bandSize) == targetBand) {
                        bandCars++;
                    }
                }
            }
            if (level == siteLevel) {
                for (StationDepotAssemblyData.Site pending : pendingSites) {
                    int x = pending.center.getX();
                    if (pending.built && !pending.assembled
                            && pending.attempts < StationDepotAssemblyRule.MAX_ATTEMPTS
                            && nearPlayer(x, playerXs, bandSize)) {
                        globalCars++;
                        if (spatialBand(x, bandSize) == targetBand) {
                            bandCars++;
                        }
                    }
                }
            }
        }
        return new Counts(globalCars, bandCars);
    }

    private static boolean nearPlayer(double carX, double[] playerXs, int bandSize) {
        for (double playerX : playerXs) {
            if (withinBand(carX, playerX, bandSize)) {
                return true;
            }
        }
        return false;
    }

    /** Whether this structure holds a frame block, walking its plot the same way the voxelizer does. */
    static boolean carriesFrame(ServerSubLevel subLevel) {
        LevelPlot plot = subLevel.getPlot();
        if (plot == null) {
            return false;
        }
        var bounds = plot.getBoundingBox();
        for (PlotChunkHolder holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            ChunkPos chunkPos = chunk.getPos();
            LevelChunkSection[] sections = chunk.getSections();
            for (int s = 0; s < sections.length; s++) {
                LevelChunkSection section = sections[s];
                if (section.hasOnlyAir()) {
                    continue;
                }
                int baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(s));
                int y0 = Math.max(0, bounds.minY() - baseY);
                int y1 = Math.min(15, bounds.maxY() - baseY);
                if (y0 > y1) {
                    continue;
                }
                int x0 = Math.max(0, bounds.minX() - chunkPos.getMinBlockX());
                int x1 = Math.min(15, bounds.maxX() - chunkPos.getMinBlockX());
                int z0 = Math.max(0, bounds.minZ() - chunkPos.getMinBlockZ());
                int z1 = Math.min(15, bounds.maxZ() - chunkPos.getMinBlockZ());
                for (int y = y0; y <= y1; y++) {
                    for (int z = z0; z <= z1; z++) {
                        for (int x = x0; x <= x1; x++) {
                            BlockState state = section.getBlockState(x, y, z);
                            if (state.isAir()) {
                                continue;
                            }
                            if (holdsFrameBlock(String.valueOf(
                                    net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(
                                            state.getBlock())))) {
                                return true;
                            }
                        }
                    }
                }
            }
        }
        return false;
    }
}
