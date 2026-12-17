package dimblend.experience.compat.cookery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

class StoveFuelRulesTest {

    @Test
    void blazeBurnerInsertionThresholdAllowsFullFuelIncludingLavaBucket() {
        assertEquals(10_000, StoveFuelRules.MAX_HEAT_CAPACITY);
        assertEquals(500, StoveFuelRules.INSERTION_THRESHOLD);
        assertFalse(StoveFuelRules.ALLOW_BLAZE_CAKE);

        var fromZero = StoveFuelRules.tryAddFuel(0, 1600, false);
        assertTrue(fromZero.accepted());
        assertEquals(1600, fromZero.newRemainingTicks());

        // Exact boundary remaining == 500 still takes full burn time (e.g. 20000 lava bucket).
        var lavaAtThreshold = StoveFuelRules.tryAddFuel(500, 20_000, false);
        assertTrue(lavaAtThreshold.accepted());
        assertEquals(20_500, lavaAtThreshold.newRemainingTicks());

        // Negative input remaining ticks are clamped to 0.
        var negativeRemaining = StoveFuelRules.tryAddFuel(-100, 300, false);
        assertTrue(negativeRemaining.accepted());
        assertEquals(300, negativeRemaining.newRemainingTicks());
    }

    @Test
    void aboveThresholdRequiresForceOverflowAndCapsAtMaxCapacity() {
        // FakePlayer (forceOverflow=false) rejected once remaining > 500.
        var fakeRejected = StoveFuelRules.tryAddFuel(501, 1600, false);
        assertFalse(fakeRejected.accepted());
        assertEquals(501, fakeRejected.newRemainingTicks());

        // Real player (forceOverflow=true) can stack up to 10000.
        var playerAccepted = StoveFuelRules.tryAddFuel(501, 1600, true);
        assertTrue(playerAccepted.accepted());
        assertEquals(2101, playerAccepted.newRemainingTicks());

        // Caps at MAX_HEAT_CAPACITY when overflowing from below 10000.
        var playerCapped = StoveFuelRules.tryAddFuel(9500, 1600, true);
        assertTrue(playerCapped.accepted());
        assertEquals(10_000, playerCapped.newRemainingTicks());

        // Already at or above MAX_HEAT_CAPACITY is rejected even with forceOverflow.
        var atCap = StoveFuelRules.tryAddFuel(10_000, 1600, true);
        assertFalse(atCap.accepted());
        assertEquals(10_000, atCap.newRemainingTicks());

        var aboveCap = StoveFuelRules.tryAddFuel(15_000, 1600, true);
        assertFalse(aboveCap.accepted());
        assertEquals(15_000, aboveCap.newRemainingTicks());
    }

    @Test
    void zeroOrNegativeBurnTimeIsRejected() {
        var zero = StoveFuelRules.tryAddFuel(0, 0, true);
        assertFalse(zero.accepted());
        assertEquals(0, zero.newRemainingTicks());

        var negative = StoveFuelRules.tryAddFuel(100, -20, true);
        assertFalse(negative.accepted());
        assertEquals(100, negative.newRemainingTicks());
    }

    @Test
    void blazeCakeIdsAreRejectedWhenDisallowed() {
        assertTrue(StoveFuelRules.isBlazeCakeId(ResourceLocation.parse("create:blaze_cake")));
        assertTrue(StoveFuelRules.isBlazeCakeId(ResourceLocation.parse("create:creative_blaze_cake")));
        assertFalse(StoveFuelRules.isBlazeCakeId(ResourceLocation.parse("minecraft:coal")));
        assertFalse(StoveFuelRules.isBlazeCakeId(ResourceLocation.parse("minecraft:lava_bucket")));
    }

    @Test
    void smolderPropertyRecognizesAllFiveStovesAndLightLevels() {
        assertEquals(5, StoveSmolderProperty.STOVE_IDS.size());
        for (String id : new String[]{
                "kaleidoscope_cookery:stove",
                "kaleidoscope_nether:nether_stove",
                "kaleidoscope_sculk:deepslate_stove",
                "kaleidoscope_twilight:twilight_stove",
                "kaleidoscope_end:end_stove"}) {
            assertTrue(StoveSmolderProperty.isStoveId(ResourceLocation.parse(id)), id);
        }
        assertFalse(StoveSmolderProperty.isStoveId(ResourceLocation.parse("minecraft:furnace")));
        assertFalse(StoveSmolderProperty.isStoveId(null));

        assertEquals(0, StoveSmolderProperty.lightEmission(false, false));
        assertEquals(3, StoveSmolderProperty.lightEmission(false, true));
        assertEquals(13, StoveSmolderProperty.lightEmission(true, false));
        assertEquals(13, StoveSmolderProperty.lightEmission(true, true));
    }

    @Test
    void chunkFuelDataPacksCoordinatesDecrementsAndRoundTripsNbt() {
        StoveFuelChunkData data = new StoveFuelChunkData();
        assertTrue(data.isEmpty());

        BlockPos normalPos = new BlockPos(35, 64, -18);
        BlockPos deepPos = new BlockPos(32, -64, -32);
        // Same chunk (cx = 2, cz = -2)
        ChunkPos chunkPos = new ChunkPos(normalPos);
        assertEquals(chunkPos, new ChunkPos(deepPos));

        assertEquals(normalPos, StoveFuelChunkData.unpackWorldPos(chunkPos, StoveFuelChunkData.packLocalKey(normalPos)));
        assertEquals(deepPos, StoveFuelChunkData.unpackWorldPos(chunkPos, StoveFuelChunkData.packLocalKey(deepPos)));

        // Large Sable plot coordinate round-trip (local packing is independent of chunk X/Z magnitude).
        BlockPos sablePlotPos = new BlockPos(20_480_005, 128, -20_480_011);
        ChunkPos sableChunk = new ChunkPos(sablePlotPos);
        assertEquals(sablePlotPos,
                StoveFuelChunkData.unpackWorldPos(sableChunk, StoveFuelChunkData.packLocalKey(sablePlotPos)));

        data.set(normalPos, 2);
        data.set(deepPos, 1600);
        assertEquals(2, data.size());

        // Codec NBT round-trip.
        Tag encoded = StoveFuelChunkData.CODEC.encodeStart(NbtOps.INSTANCE, data).getOrThrow();
        StoveFuelChunkData decoded = StoveFuelChunkData.CODEC.parse(NbtOps.INSTANCE, encoded).getOrThrow();
        assertEquals(2, decoded.get(normalPos));
        assertEquals(1600, decoded.get(deepPos));

        // Decrement removes entry when reaching 0.
        assertEquals(1, decoded.decrement(normalPos));
        assertEquals(1, decoded.get(normalPos));
        assertEquals(0, decoded.decrement(normalPos));
        assertEquals(0, decoded.get(normalPos));
        assertEquals(1, decoded.size());

        assertTrue(decoded.remove(deepPos));
        assertTrue(decoded.isEmpty());
    }
}
