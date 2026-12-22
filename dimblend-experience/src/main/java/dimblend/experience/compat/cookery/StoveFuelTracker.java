package dimblend.experience.compat.cookery;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/**
 * Active server-side tracker for lit Kaleidoscope stoves.
 *
 * <p>Avoids scanning chunks every tick: positions enter the active set on fuel insertion,
 * on {@link ChunkEvent.Load} (from persisted {@link StoveFuelChunkData} plus palette-gated
 * detection of legacy {@code lit=true} stoves with 0 stored fuel), or via {@link #trackIfLit}.
 * All chunk lookups strictly use {@code getChunkNow} so unloaded chunks never block the server thread.</p>
 */
public final class StoveFuelTracker {

    private static final Map<ServerLevel, LongOpenHashSet> ACTIVE = new IdentityHashMap<>();

    public static void register() {
        NeoForge.EVENT_BUS.addListener(StoveFuelTracker::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(StoveFuelTracker::onChunkUnload);
        NeoForge.EVENT_BUS.addListener(StoveFuelTracker::onLevelTick);
        NeoForge.EVENT_BUS.addListener(StoveFuelTracker::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(StoveFuelTracker::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(StoveFuelTracker::onServerStopped);
    }

    public static int getRemainingTicks(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = getLoadedChunk(level, pos);
        if (chunk == null) {
            return 0;
        }
        var type = StoveFuelAttachments.STOVE_FUEL.get();
        if (!chunk.hasData(type)) {
            return 0;
        }
        return chunk.getData(type).get(pos);
    }

    public static void setRemainingTicks(ServerLevel level, BlockPos pos, int ticks) {
        LevelChunk chunk = getLoadedChunk(level, pos);
        if (chunk == null) {
            return;
        }
        var type = StoveFuelAttachments.STOVE_FUEL.get();
        if (ticks <= 0) {
            if (chunk.hasData(type) && chunk.getData(type).remove(pos)) {
                chunk.setUnsaved(true);
            }
            untrack(level, pos);
            return;
        }
        chunk.getData(type).set(pos, ticks);
        chunk.setUnsaved(true);
        ACTIVE.computeIfAbsent(level, ignored -> new LongOpenHashSet()).add(pos.asLong());
    }

    public static void clearFuel(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = getLoadedChunk(level, pos);
        if (chunk != null) {
            var type = StoveFuelAttachments.STOVE_FUEL.get();
            if (chunk.hasData(type) && chunk.getData(type).remove(pos)) {
                chunk.setUnsaved(true);
            }
        }
        untrack(level, pos);
    }

    /** Schedules a {@code lit=true} stove for ticking (e.g. legacy stove with 0 fuel). */
    public static void trackIfLit(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = getLoadedChunk(level, pos);
        if (chunk == null) {
            return;
        }
        if (StoveSmolderProperty.isLitStoveLike(chunk.getBlockState(pos))) {
            ACTIVE.computeIfAbsent(level, ignored -> new LongOpenHashSet()).add(pos.asLong());
        }
    }

    private static void untrack(ServerLevel level, BlockPos pos) {
        LongOpenHashSet set = ACTIVE.get(level);
        if (set != null) {
            set.remove(pos.asLong());
            if (set.isEmpty()) {
                ACTIVE.remove(level);
            }
        }
    }

    private static LevelChunk getLoadedChunk(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) {
            return;
        }
        ChunkPos chunkPos = chunk.getPos();
        var type = StoveFuelAttachments.STOVE_FUEL.get();
        if (chunk.hasData(type)) {
            StoveFuelChunkData data = chunk.getData(type);
            if (!data.isEmpty()) {
                LongOpenHashSet set = ACTIVE.computeIfAbsent(level, ignored -> new LongOpenHashSet());
                for (int localKey : data.keysCopy()) {
                    set.add(StoveFuelChunkData.unpackWorldPos(chunkPos, localKey).asLong());
                }
            }
        }
        // Palette-gated scan catches legacy lit=true stoves (0 stored fuel) so they transition
        // cleanly to smoldering on the next tick with negligible overhead on normal chunks.
        LevelChunkSection[] sections = chunk.getSections();
        int baseX = chunkPos.getMinBlockX();
        int baseZ = chunkPos.getMinBlockZ();
        for (int sectionIndex = 0; sectionIndex < sections.length; sectionIndex++) {
            LevelChunkSection section = sections[sectionIndex];
            if (section == null || section.hasOnlyAir() || !section.maybeHas(StoveSmolderProperty::isLitStoveLike)) {
                continue;
            }
            int baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(sectionIndex));
            LongOpenHashSet set = ACTIVE.computeIfAbsent(level, ignored -> new LongOpenHashSet());
            for (int ly = 0; ly < 16; ly++) {
                for (int lz = 0; lz < 16; lz++) {
                    for (int lx = 0; lx < 16; lx++) {
                        if (StoveSmolderProperty.isLitStoveLike(section.getBlockState(lx, ly, lz))) {
                            set.add(BlockPos.asLong(baseX + lx, baseY + ly, baseZ + lz));
                        }
                    }
                }
            }
        }
    }

    private static void onChunkUnload(ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getChunk() instanceof LevelChunk chunk)) {
            return;
        }
        LongOpenHashSet set = ACTIVE.get(level);
        if (set == null || set.isEmpty()) {
            return;
        }
        int cx = chunk.getPos().x;
        int cz = chunk.getPos().z;
        LongIterator it = set.iterator();
        while (it.hasNext()) {
            long packed = it.nextLong();
            if ((BlockPos.getX(packed) >> 4) == cx && (BlockPos.getZ(packed) >> 4) == cz) {
                it.remove();
            }
        }
        if (set.isEmpty()) {
            ACTIVE.remove(level);
        }
    }

    private static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && StoveSmolderProperty.isStoveLike(event.getState())) {
            clearFuel(level, event.getPos());
        }
    }

    private static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        LongOpenHashSet set = ACTIVE.get(level);
        if (set == null || set.isEmpty()) {
            return;
        }
        var type = StoveFuelAttachments.STOVE_FUEL.get();
        long[] snapshot = set.toLongArray();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (long packed : snapshot) {
            cursor.set(BlockPos.getX(packed), BlockPos.getY(packed), BlockPos.getZ(packed));
            LevelChunk chunk = level.getChunkSource().getChunkNow(cursor.getX() >> 4, cursor.getZ() >> 4);
            if (chunk == null) {
                set.remove(packed);
                continue;
            }
            BlockState state = chunk.getBlockState(cursor);
            if (!StoveSmolderProperty.isStoveLike(state) || !StoveSmolderProperty.isLit(state)) {
                if (chunk.hasData(type) && chunk.getData(type).remove(cursor)) {
                    chunk.setUnsaved(true);
                }
                set.remove(packed);
                continue;
            }
            int remaining = 0;
            if (chunk.hasData(type)) {
                StoveFuelChunkData data = chunk.getData(type);
                remaining = data.decrement(cursor);
                chunk.setUnsaved(true);
            }
            if (remaining <= 0) {
                set.remove(packed);
                level.setBlockAndUpdate(cursor.immutable(), StoveSmolderProperty.toSmoldering(state));
            }
        }
        if (set.isEmpty()) {
            ACTIVE.remove(level);
        }
    }

    private static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            ACTIVE.remove(level);
        }
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        ACTIVE.clear();
    }

    private StoveFuelTracker() {
    }
}
