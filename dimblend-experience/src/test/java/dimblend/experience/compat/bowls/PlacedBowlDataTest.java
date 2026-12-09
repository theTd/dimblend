package dimblend.experience.compat.bowls;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PlacedBowlDataTest {
    private static final ResourceLocation PLATE = ResourceLocation.parse("kaleidoscope_cookery:apple_platter");
    private static final ResourceLocation HAM = ResourceLocation.parse("kaleidoscope_cookery:cold_cut_ham_slices");

    @Test
    void bothHalvesUseTheRightHalfForEveryHorizontalRotation() {
        BlockPos center = new BlockPos(16, 67, -16);
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            BlockPos left = center.relative(facing.getClockWise());
            assertEquals(center, PlacedBowlData.doubleCenter(center, facing, 1));
            assertEquals(center, PlacedBowlData.doubleCenter(left, facing, 0));
        }
    }

    @Test
    void allNineCellsUseTheCenterEvenAcrossChunkBoundaries() {
        BlockPos center = new BlockPos(-16, 67, 16);
        List<String> parts = List.of("LEFT_UP", "UP", "RIGHT_UP", "LEFT_CENTER", "CENTER", "RIGHT_CENTER",
                "LEFT_DOWN", "DOWN", "RIGHT_DOWN");
        for (int index = 0; index < parts.size(); index++) {
            BlockPos cell = center.offset(index % 3 - 1, 0, index / 3 - 1);
            assertEquals(center, PlacedBowlData.tripleCenter(cell, parts.get(index)));
        }
    }

    @Test
    void recordsExpectedBlockIdPersistsAndCleansUpWithoutRetainingPositions() {
        BlockPos pos = new BlockPos(-1, 61, 16);
        PlacedBowlData overworld = new PlacedBowlData();
        PlacedBowlData otherDimension = new PlacedBowlData();
        assertFalse(overworld.set(pos, PLATE, false));
        assertFalse(overworld.isDirty());
        assertTrue(overworld.set(pos, PLATE, true));
        assertTrue(overworld.isDirty());
        assertFalse(overworld.set(pos, PLATE, true));
        assertFalse(overworld.contains(pos, HAM));
        assertFalse(otherDimension.contains(pos, PLATE));

        PlacedBowlData loaded = PlacedBowlData.load(overworld.save(new CompoundTag(), null), null);
        assertTrue(loaded.contains(pos, PLATE));
        assertEquals(PLATE, loaded.chunk(new ChunkPos(pos)).get(pos));
        assertTrue(loaded.set(pos, PLATE, false));
        assertTrue(loaded.isDirty());
        assertTrue(loaded.chunk(new ChunkPos(pos)).isEmpty());
        assertFalse(PlacedBowlData.load(loaded.save(new CompoundTag(), null), null).contains(pos, PLATE));
    }
}
