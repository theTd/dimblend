package dimblend.coop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dimblend.DimBlendRegistries;
import dimblend.coop.TrainRelogPolicy.SavedLogin;
import dimblend.coop.TrainRelogPolicy.Step;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongPredicate;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.fml.loading.LoadingModList;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TrainRelogPolicyTest {
    private static final UUID POINT = new UUID(1, 2);
    private static final ResourceKey<Level> ROTATING = DimBlendRegistries.ROTATING_LEVEL;

    /** DimensionType's codecs touch the vanilla registries; see WarpGateBlockTest. */
    @BeforeAll
    static void prepareVanillaRegistries() throws ReflectiveOperationException {
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.tryDetectVersion();
        Field bootstrapped = Bootstrap.class.getDeclaredField("isBootstrapped");
        bootstrapped.setAccessible(true);
        bootstrapped.setBoolean(null, true);
    }

    private static CompoundTag save(String dimension) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("LoginPoint", POINT);
        if (dimension != null) {
            tag.putString("Dimension", dimension);
        }
        return tag;
    }

    @Test
    void loginPointBelongsToTheSavedDimension() {
        SavedLogin login = TrainRelogPolicy.savedLogin(save("dimblend:rotating"));
        assertEquals(new SavedLogin(ROTATING, POINT), login);
        assertTrue(login.restoresIn(ROTATING));
        assertFalse(login.restoresIn(Level.OVERWORLD));
        assertTrue(TrainRelogPolicy.savedLogin(save("minecraft:overworld")).restoresIn(Level.OVERWORLD));
    }

    @Test
    void saveWithoutLoginPointIsNotOurs() {
        CompoundTag tag = save("dimblend:rotating");
        tag.remove("LoginPoint");
        assertNull(TrainRelogPolicy.savedLogin(tag));
    }

    /** In single player this tag is the world's own loadedPlayerTag. */
    @Test
    void loadingHidesTheLoginPointButGivesItBack() {
        CompoundTag tag = save("dimblend:rotating");
        CompoundTag before = tag.copy();
        TrainRelogPolicy.loadWithoutLoginPoint(tag, TrainRelogPolicy.savedLogin(tag),
                () -> assertFalse(tag.contains("LoginPoint"), "Sable must not see it while loading"));
        assertEquals(before, tag);
    }

    @Test
    void failedLoadGivesTheLoginPointBackToo() {
        CompoundTag tag = save("dimblend:rotating");
        CompoundTag before = tag.copy();
        assertThrows(IllegalStateException.class, () -> TrainRelogPolicy.loadWithoutLoginPoint(tag,
                TrainRelogPolicy.savedLogin(tag), () -> {
                    throw new IllegalStateException("broken save");
                }));
        assertEquals(before, tag);
    }

    @Test
    void missingOrInvalidDimensionFallsBackToOverworldLikeVanilla() {
        assertEquals(Level.OVERWORLD, TrainRelogPolicy.loginDimension(save(null)));
        assertEquals(Level.OVERWORLD, TrainRelogPolicy.loginDimension(save("Not A Valid Id!")));
        assertEquals(new SavedLogin(Level.OVERWORLD, POINT), TrainRelogPolicy.savedLogin(save(null)));
    }

    @Test
    void legacyNumericDimensionsAreUnderstood() {
        CompoundTag tag = save(null);
        tag.putInt("Dimension", -1);
        assertEquals(Level.NETHER, TrainRelogPolicy.loginDimension(tag));
        tag.putInt("Dimension", 1);
        assertEquals(Level.END, TrainRelogPolicy.loginDimension(tag));
        tag.putInt("Dimension", 0);
        assertEquals(Level.OVERWORLD, TrainRelogPolicy.loginDimension(tag));
    }

    /** The saved dimension was removed and vanilla used the overworld: its entry is an older ride. */
    @Test
    void pointIsNotLookedUpInAFallbackDimension() {
        SavedLogin login = TrainRelogPolicy.savedLogin(save("gone:dimension"));
        assertFalse(login.restoresIn(Level.OVERWORLD));
    }

    private static Step next(boolean frozen, boolean loaded, boolean wasLoaded, boolean onTrain) {
        return TrainRelogPolicy.next(true, true, frozen, loaded, wasLoaded, onTrain);
    }

    @Test
    void missingTrainWarps() {
        assertEquals(Step.WARP, next(false, false, false, false));
        // It was there a moment ago and got purged: gone is gone.
        assertEquals(Step.WARP, next(false, false, true, false));
    }

    @Test
    void frozenPlayerWaitsForTheTrain() {
        assertEquals(Step.WAIT, next(true, false, false, false));
        assertEquals(Step.WAIT, next(true, false, true, false), "unloaded again");
    }

    /** Sable needs the player's own tick for this, so it gets one server tick to do it. */
    @Test
    void sableGetsOneTickToBoardThePlayerItself() {
        assertEquals(Step.WAIT, next(true, true, false, false));
        assertEquals(Step.WAIT, next(true, true, false, true), "Sable tracks a loaded train while frozen");
        assertEquals(Step.BOARD, next(true, true, true, false));
        assertEquals(Step.BOARD, next(true, true, true, true));
    }

    @Test
    void freezeThatRanOutNextToALoadedTrainStillBoards() {
        assertEquals(Step.BOARD, next(false, true, false, false));
        assertEquals(Step.BOARD, next(false, true, true, false));
    }

    @Test
    void playerOnAnyTrainIsNeverWarped() {
        assertEquals(Step.ABOARD, next(false, true, true, true));
        assertEquals(Step.ABOARD, next(false, false, false, true));
    }

    @Test
    void deadPlayersAndThoseInAnotherDimensionAreLeftAlone() {
        for (int bits = 0; bits < 16; bits++) {
            boolean frozen = (bits & 1) != 0;
            boolean loaded = (bits & 2) != 0;
            boolean wasLoaded = (bits & 4) != 0;
            boolean onTrain = (bits & 8) != 0;
            assertEquals(Step.CANCEL, TrainRelogPolicy.next(false, true, frozen, loaded, wasLoaded, onTrain));
            assertEquals(Step.CANCEL, TrainRelogPolicy.next(true, false, frozen, loaded, wasLoaded, onTrain));
        }
    }

    private static final LongPredicate NO_PLOTS = chunk -> false;

    @Test
    void chunksAreCoveredWithSablesOneBlockMargin() {
        LongSet chunks = new LongOpenHashSet();
        assertTrue(TrainRelogPolicy.coverChunks(chunks, 1.0, 1.0, 14.9, 14.9, NO_PLOTS));
        assertEquals(LongSet.of(ChunkPos.asLong(0, 0)), chunks);
        chunks.clear();
        assertTrue(TrainRelogPolicy.coverChunks(chunks, 0.5, 1.0, 15.0, 14.9, NO_PLOTS));
        assertEquals(LongSet.of(ChunkPos.asLong(-1, 0), ChunkPos.asLong(0, 0), ChunkPos.asLong(1, 0)), chunks);
    }

    @Test
    void plotGridChunksNeverGetATicket() {
        LongSet chunks = new LongOpenHashSet();
        long plot = ChunkPos.asLong(1, 0);
        assertTrue(TrainRelogPolicy.coverChunks(chunks, 4.0, 4.0, 44.0, 12.0, chunk -> chunk == plot));
        assertEquals(LongSet.of(ChunkPos.asLong(0, 0), ChunkPos.asLong(2, 0)), chunks);
    }

    @Test
    void chunkCountIsCappedOverTheWholeChain() {
        LongSet chunks = new LongOpenHashSet();
        double side = 16 * 16 - 2;
        assertTrue(TrainRelogPolicy.coverChunks(chunks, 1.0, 1.0, side, side, NO_PLOTS), "exactly the cap");
        assertEquals(TrainRelogPolicy.MAX_TICKET_CHUNKS, chunks.size());
        assertTrue(TrainRelogPolicy.coverChunks(chunks, 1.0, 1.0, side, side, NO_PLOTS), "the same chunks again");
        assertFalse(TrainRelogPolicy.coverChunks(chunks, 1000.0, 0.0, 1001.0, 1.0, NO_PLOTS), "one more car");
    }

    /** Must return at once instead of walking millions of chunks. */
    @Test
    void brokenBoundsAreRefused() {
        LongSet chunks = new LongOpenHashSet();
        assertFalse(TrainRelogPolicy.coverChunks(chunks, Double.NaN, 0.0, 1.0, 1.0, NO_PLOTS));
        assertFalse(TrainRelogPolicy.coverChunks(chunks, 0.0, 0.0, Double.POSITIVE_INFINITY, 1.0, NO_PLOTS));
        assertFalse(TrainRelogPolicy.coverChunks(chunks, -1.0E300, 0.0, 1.0E300, 1.0, NO_PLOTS));
        assertTrue(chunks.isEmpty());
    }

    @Test
    void onlyAnAirbornePedestrianMayBeMidJump() {
        assertTrue(TrainRelogPolicy.mayBeMidJump(true, false, false, false, false, false));
        assertFalse(TrainRelogPolicy.mayBeMidJump(false, false, false, false, false, false), "dead");
        assertFalse(TrainRelogPolicy.mayBeMidJump(true, true, false, false, false, false), "spectator");
        assertFalse(TrainRelogPolicy.mayBeMidJump(true, false, true, false, false, false), "standing");
        assertFalse(TrainRelogPolicy.mayBeMidJump(true, false, false, true, false, false), "flying");
        assertFalse(TrainRelogPolicy.mayBeMidJump(true, false, false, false, true, false), "gliding");
        assertFalse(TrainRelogPolicy.mayBeMidJump(true, false, false, false, false, true), "riding");
    }
}
