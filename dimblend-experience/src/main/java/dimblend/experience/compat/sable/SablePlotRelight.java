package dimblend.experience.compat.sable;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.ServerLevelPlot;
import dimblend.experience.DimBlend;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundLightUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LevelLightEngine;

/**
 * Relights a Sable sub-level's plot after its blocks are written, then pushes that light to the
 * clients tracking the chunk.
 *
 * <p><b>The defect this exists for.</b> Sable gives every plot its <i>own</i>
 * {@code LevelLightEngine} ({@code ServerLevelPlot.java:96}: {@code new LevelLightEngine(
 * chunkSource, parentLightEngine.blockEngine != null, parentLightEngine.skyEngine != null)}),
 * separate from the parent world's. Block writes <b>do</b> reach it: Sable redirects the light
 * calls {@code LevelChunk#setBlockState} makes to the plot engine
 * ({@code dev/ryanhcode/sable/mixin/plot/lighting/LevelChunkMixin#sable$getLightEngine} redirects
 * {@code ChunkSource#getLightEngine()}). What is missing is the rest of a normal chunk's light
 * lifecycle.
 *
 * <p><b>Why assembly needs it.</b> {@code SubLevelAssemblyHelper#assembleBlocks} creates the plot
 * chunk while it is still <b>empty</b> — {@code plot.newEmptyChunk(plot.getCenterChunk())}
 * ({@code LevelPlot#newEmptyChunk:167-182}, registering it through
 * {@code newChunk(pos, chunk, initializeLighting = true)}) — and copies the real blocks in only
 * afterwards ({@code moveBlocks}). So {@code ServerLevelPlot#lightChunk} (the
 * {@code initializeLightSources()} → {@code initializeLight()} → {@code correctLight()} sequence)
 * ran against a chunk of pure air, and nothing re-runs it for the populated chunk. What the client
 * then ends up with is wrong: {@code updateSectionStatus(section, false)} is what gives a light
 * section its {@code DataLayer} ({@code LayerLightSectionStorage} {@code #updateSectionStatus:212-233}
 * → {@code putSectionState} → {@code initializeSection}), and
 * {@code ClientboundLightUpdatePacketData#prepareSectionData:66-74} drops every section whose data
 * layer is still null, so nothing ever tells the client what the light there is. The plot engine's
 * queued work also only moves when the plot itself is ticked. The user reported the result:
 * "预生成的所有 sable 结构会有光照错误（全黑），且没法通过更新其上部分方块恢复".
 *
 * <p><b>And no incremental light packet would leave anyway.</b> Vanilla routes incremental light
 * updates through {@code ServerChunkCache#onLightUpdate:428-435}, which resolves the holder through
 * {@code ChunkMap.visibleChunkMap} ({@code ServerChunkCache#getVisibleChunkIfPresent:114-116}). It
 * is <i>not</i> that a plot holder never reaches that map: {@code ChunkMap#promoteChunkMap:533-541}
 * copies {@code updatingChunkMap} into {@code visibleChunkMap} on the next tick, and
 * {@code ServerLevelPlot#addChunkHolder:229-230} puts the plot holder into {@code updatingChunkMap}
 * and sets {@code modified = true}. The actual blocker is that {@code PlotChunkHolder} never
 * populates {@code GenerationChunkHolder.futures} ({@code PlotChunkHolder#updateFutures:136-139} is
 * empty), so {@code ChunkHolder#sectionLightChanged:138-139} returns early on
 * {@code getChunkIfPresent(ChunkStatus.INITIALIZE_LIGHT) == null} and the section filters are never
 * flushed. The {@code dimblend} module's {@code PlotChunkHolderLightMixin} restores that dirty-flag
 * path for <i>incremental</i> updates; after an assembly relight we still push the whole chunk
 * ourselves, because the assembly wrote every block at once and the client needs one authoritative
 * snapshot rather than a diff.
 *
 * <p><b>Why a plain relight is not enough.</b> {@code updateSectionStatus(section, false)} is a
 * no-op for a section that already owns a {@code DataLayer}, and neither
 * {@code SkyLightEngine#setLightEnabled:276-293} nor
 * {@code SkyLightEngine#propagateLightSources:296-347} ever <i>clears</i> light: they only fill
 * {@code 15} at and above the column's current {@code lowestSourceY}. Blocks copied in under a
 * section that already held {@code 15} from the empty-chunk pass therefore keep that stale sky
 * light — a solid roof with daylight underneath. The fix is to throw the old layers away before
 * rebuilding ({@link #resetChunk} + drain) and only then let propagation create fresh, all-zero
 * layers ({@link #prepareChunkForPropagation} + {@link #propagateChunk}).
 *
 * <p><b>Order matters, twice.</b> Pass 1 disables the column and marks every section empty, then
 * drains: {@code LayerLightSectionStorage#markNewInconsistencies:132-174} deletes the sections in
 * {@code toRemove} from {@code updatingSectionData}, and because {@code retainData(pos, false)} kept
 * the column out of {@code columnsToRetainQueuedDataFor} the evicted layers are not parked in
 * {@code queuedSections} either; {@code swapSectionMap:260-278} publishes the emptied map. Pass 2
 * re-reads the sky sources, re-declares every section empty/non-empty — for a non-empty section
 * that runs {@code initializeSection:245-253}, which creates a brand-new all-zero {@code DataLayer}
 * — and only then propagates. Both passes are drained before the light is trusted and sent.
 */
public final class SablePlotRelight {

    /**
     * Relights every chunk of {@code car}'s plot and re-sends the light to its tracking players.
     *
     * <p>Best effort: an exception is swallowed by the caller's normal error handling, because a
     * structure that assembled correctly must not be destroyed by a lighting failure. Returns the
     * number of chunks relit, which the caller logs.
     *
     * <p>All chunks are reset before the first drain and only then rebuilt, so no chunk in the plot
     * is propagated while a neighbour still holds a stale {@code DataLayer}.
     */
    public static int relight(ServerLevel level, ServerSubLevel car) {
        ServerLevelPlot plot = asPlot(car);
        if (plot == null) {
            return 0;
        }
        LevelLightEngine engine = plot.getLightEngine();
        if (engine == null) {
            return 0;
        }
        return relightPlot(level, plot, engine);
    }

    /**
     * Relights the plot containing {@code plotPos} after validating that its target chunk is loaded.
     *
     * <p>Because a Sable plot owns a private {@link LevelLightEngine} whose sections share 26-neighbour
     * refcounts across adjacent plot chunks, resetting only one chunk cannot evict stale
     * {@code DataLayer}s on sections bordering a non-empty neighbour chunk. Delegating to
     * {@link #relightPlot} resets and rebuilds every loaded chunk of this plot together so every
     * neighbour count collapses to zero before Pass 2 creates fresh all-zero layers.</p>
     */
    public static boolean relightChunkAt(ServerSubLevel car, BlockPos plotPos) {
        ServerLevelPlot plot = asPlot(car);
        if (plot == null) {
            return false;
        }
        LevelLightEngine engine = plot.getLightEngine();
        LevelChunk target = plot.getChunk(new ChunkPos(plotPos));
        if (engine == null || target == null) {
            return false;
        }
        return relightPlot(target.getLevel(), plot, engine) > 0;
    }

    private static int relightPlot(Level level, ServerLevelPlot plot, LevelLightEngine engine) {
        List<LevelChunk> relit = new ArrayList<>();
        for (var holder : plot.getLoadedChunks()) {
            LevelChunk chunk = holder.getChunk();
            if (chunk != null) {
                resetChunk(engine, chunk);
                relit.add(chunk);
            }
        }
        if (relit.isEmpty()) {
            return 0;
        }
        // Pass 1: every loaded chunk in this private plot engine has been marked empty and disabled,
        // so all 26-neighbour section refcounts collapse to zero and drain evicts every stale layer.
        drain(engine);
        // Pass 2a: refresh ChunkSkyLightSources and re-declare sections bottom-to-top for all chunks
        // first, so cross-chunk propagateLightSources sees fresh neighbour sky heightmaps and every
        // newly allocated sky DataLayer starts all-zero (columnsWithSources is still false).
        for (LevelChunk chunk : relit) {
            prepareChunkForPropagation(engine, chunk);
        }
        // Pass 2b: propagate sky + block light sources across the prepared plot chunks.
        for (LevelChunk chunk : relit) {
            propagateChunk(engine, chunk);
        }
        drain(engine);
        for (LevelChunk chunk : relit) {
            broadcastLight(level, chunk, engine);
        }
        return relit.size();
    }

    /**
     * Pass 1 — throw the chunk's light state away.
     *
     * <p>Marking every section empty is what makes the layers removable:
     * {@code updateSectionStatus(section, true)} clears the {@code HAS_DATA} bit
     * ({@code LayerLightSectionStorage.SectionState#hasData:291-293}), and once a section's neighbour
     * count also reaches zero, {@code putSectionState:235-243} drops its state and
     * {@code removeSection:255-258} queues it in {@code toRemove}. The caller drains afterwards:
     * {@code markNewInconsistencies:132-174} then deletes those layers from
     * {@code updatingSectionData}. Sections whose 26-neighbourhood reaches outside the reset set keep
     * a light-only layer (vanilla behaviour) — they are exactly the plot-border sections, and their
     * light is shared with a neighbour this pass does not own.
     */
    private static void resetChunk(LevelLightEngine engine, LevelChunk chunk) {
        ChunkPos pos = chunk.getPos();
        // 1. Stop claiming the light is correct, or ServerLevelPlot#correctLight returns early and
        //    the plot is saved (and sent) as "already lit".
        chunk.setLightCorrect(false);
        // 2. Take the column out of the engine's "has sources" set and stop retaining queued data.
        //    retainData(false) is what stops markNewInconsistencies from parking the evicted layers
        //    in queuedSections, so the next createDataLayer really starts from an all-zero layer.
        engine.setLightEnabled(pos, false);
        engine.retainData(pos, false);
        // 3. Mark every section empty. A section that owned a stale DataLayer only loses it once the
        //    neighbour counts collapse, which is why this loop covers the whole chunk and why the
        //    drain only happens after the last section was touched.
        for (int index = 0; index < chunk.getSectionsCount(); index++) {
            SectionPos section = SectionPos.of(pos, chunk.getSectionYFromSectionIndex(index));
            engine.updateSectionStatus(section, true);
        }
    }

    /**
     * Pass 2a — re-read {@code ChunkSkyLightSources} and re-declare sections bottom-to-top while
     * {@code columnsWithSources} is still {@code false}.
     *
     * <p>Running Pass 2a across every loaded plot chunk before any chunk calls
     * {@link #propagateChunk} ensures both that newly allocated sky {@code DataLayer}s start
     * all-zero (bottom-to-top iteration keeps {@code topSections} below each new section so
     * {@code SkyLightSectionStorage#createDataLayer} never copies from a higher layer) and that
     * cross-chunk {@code propagateLightSources} reads fresh neighbour sky heightmaps.</p>
     */
    private static void prepareChunkForPropagation(LevelLightEngine engine, LevelChunk chunk) {
        ChunkPos pos = chunk.getPos();
        // 4. Re-read ChunkSkyLightSources from the blocks that were actually copied in. The sky engine
        //    fills its layers out of this heightmap, so it must see the new blocks BEFORE propagation.
        chunk.initializeLightSources();
        // 5. Re-declare every section's empty/non-empty state bottom-to-top. Because Pass 1 evicted
        //    all sections across the plot and disabled every column, each non-empty section receives
        //    a fresh all-zero DataLayer.
        for (int index = 0; index < chunk.getSectionsCount(); index++) {
            SectionPos section = SectionPos.of(pos, chunk.getSectionYFromSectionIndex(index));
            engine.updateSectionStatus(section, chunk.getSection(index).hasOnlyAir());
        }
    }

    /**
     * Pass 2b — propagate sky and block light across the prepared all-zero layers, then mark the
     * chunk light-correct before the caller drains the engine.
     */
    private static void propagateChunk(LevelLightEngine engine, LevelChunk chunk) {
        ChunkPos pos = chunk.getPos();
        // 6. Re-propagate. propagateLightSources re-enables the column, fills 15 at and above the
        //    column's lowest sky source and enqueues the lateral sky/block light increases. It never
        //    writes below the roof, which is exactly why pass 1 had to remove the old layers first.
        engine.propagateLightSources(pos);
        // 7. Lit again — the caller drains the queue before treating it as final.
        chunk.setLightCorrect(true);
    }

    /**
     * Sends the full light of {@code chunk} to everyone tracking the sub-level.
     *
     * <p>{@code null, null} means "all sections, both layers": {@code ClientboundLightUpdatePacketData}
     * then walks every light section and the client's {@code readSectionList} applies each one with
     * {@code setSectionDirtyWithNeighbors}, which is what makes Sodium rebuild the mesh.
     *
     * <p>Never throws: a failed light push must not take assembly down with it (same best-effort
     * contract as the relight itself).
     */
    private static void broadcastLight(Level level, LevelChunk chunk, LevelLightEngine engine) {
        try {
            SubLevelContainer container = SubLevelContainer.getContainer(level);
            if (container == null) {
                return;
            }
            List<ServerPlayer> tracking = container.getPlayersTracking(chunk.getPos());
            if (tracking.isEmpty()) {
                return;
            }
            ClientboundLightUpdatePacket packet =
                    new ClientboundLightUpdatePacket(chunk.getPos(), engine, null, null);
            for (ServerPlayer player : tracking) {
                if (player == null || player.connection == null) {
                    continue;
                }
                player.connection.send(packet);
            }
        } catch (RuntimeException failure) {
            DimBlend.LOGGER.debug("plot light at {} could not be re-sent to its viewers", chunk.getPos(), failure);
        }
    }

    /** Runs the queued light work until both layers are quiet. */
    private static void drain(LevelLightEngine engine) {
        int guard = 0;
        do {
            engine.runLightUpdates();
            guard++;
        } while (engine.hasLightWork() && guard < MAX_DRAIN_PASSES);
    }

    /**
     * Upper bound on light-pass rounds. Vanilla's own loops are unbounded, but this runs inside the
     * server tick with a player waiting for a wagon to appear, so a pathological queue must not
     * stall the world: after this many rounds the remaining work stays queued and the plot's own
     * {@code tick()} drains it on later ticks.
     */
    private static final int MAX_DRAIN_PASSES = 64;

    private static ServerLevelPlot asPlot(ServerSubLevel car) {
        if (car == null || car.isRemoved()) {
            return null;
        }
        try {
            if (car.getPlot() instanceof ServerLevelPlot plot) {
                return plot;
            }
        } catch (ClassCastException | NullPointerException ignored) {
            // Not a server-side plot.
        }
        return null;
    }

    private SablePlotRelight() {
    }
}
