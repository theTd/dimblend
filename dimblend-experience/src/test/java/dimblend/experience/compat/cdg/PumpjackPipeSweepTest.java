package dimblend.experience.compat.cdg;

import static dimblend.experience.compat.cdg.PumpjackPipeSweep.Segment.DEPOSIT;
import static dimblend.experience.compat.cdg.PumpjackPipeSweep.Segment.GAP;
import static dimblend.experience.compat.cdg.PumpjackPipeSweep.Segment.OIL_PIPE;
import static dimblend.experience.compat.cdg.PumpjackPipeSweep.Segment.PIPE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class PumpjackPipeSweepTest {
    private final PumpjackPipeSweep sweep = new PumpjackPipeSweep();
    private final Map<Integer, PumpjackPipeSweep.Segment> column = new HashMap<>();
    private final List<Integer> replaced = new ArrayList<>();

    @Test
    void replacesOnePipePerTickPausesAtGapAndStopsAtDeposit() {
        column.put(10, PIPE);
        column.put(9, OIL_PIPE);
        column.put(8, PIPE);
        column.put(6, PIPE);
        column.put(5, DEPOSIT);
        column.put(4, PIPE);
        assertFalse(sweep.isAnchored());
        sweep.onExtraction(11);
        assertTrue(sweep.isAnchored());

        assertTrue(tick());
        assertEquals(List.of(10), replaced);
        assertTrue(tick());
        assertEquals(List.of(10, 8), replaced);
        assertFalse(tick());
        assertTrue(sweep.isSweeping());
        assertEquals(PIPE, column.get(6));

        column.put(7, PIPE);
        assertTrue(tick());
        assertEquals(List.of(10, 8, 7), replaced);
        assertTrue(tick());
        assertTrue(tick());
        assertEquals(List.of(10, 8, 7, 6), replaced);
        assertEquals(DEPOSIT, column.get(5));
        assertFalse(sweep.isSweeping());
    }

    @Test
    void reloadKeepsPendingCursorAndCompletedSweepRevisitsRepairs() {
        column.put(8, PIPE);
        column.put(7, PIPE);
        column.put(6, DEPOSIT);
        sweep.onExtraction(9);
        tick();
        CompoundTag tag = new CompoundTag();
        sweep.write(tag);
        PumpjackPipeSweep reloaded = new PumpjackPipeSweep();
        reloaded.read(tag, 9);
        column.put(8, PIPE);
        assertTrue(reloaded.isAnchored());
        assertTrue(reloaded.tick(0, this::inspect, this::replace));
        assertEquals(List.of(8, 7), replaced);
        reloaded.tick(0, this::inspect, this::replace);
        assertFalse(reloaded.isSweeping());

        reloaded.onExtraction(9);
        assertTrue(reloaded.tick(0, this::inspect, this::replace));
        assertEquals(List.of(8, 7, 8), replaced);
    }

    private boolean tick() {
        return sweep.tick(0, this::inspect, this::replace);
    }

    private PumpjackPipeSweep.Segment inspect(int y) {
        return column.getOrDefault(y, GAP);
    }

    private boolean replace(int y) {
        replaced.add(y);
        column.put(y, OIL_PIPE);
        return true;
    }
}
