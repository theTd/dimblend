package dimblend.experience.compat.jei;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluids;
import org.junit.jupiter.api.Test;

/** 燃料电池 JEI 数值/排序（2026-12-28，Item 7）。 */
class FuelCellJeiFormattingTest {

    @Test
    void fePerMbDividesByTenMbPerSecond() {
        assertEquals(1440.0D, FuelCellJeiFormatting.fePerMb(14400.0D), 1.0e-9);
        assertEquals(1080.0D, FuelCellJeiFormatting.fePerMb(10800.0D), 1.0e-9);
        assertEquals(540.0D, FuelCellJeiFormatting.fePerMb(5400.0D), 1.0e-9);
        assertEquals(450.0D, FuelCellJeiFormatting.fePerMb(4500.0D), 1.0e-9);
    }

    @Test
    void numberFormattingIsLocaleRootCommaGrouped() {
        assertEquals("14,400", FuelCellJeiFormatting.fe(14400.0D));
        assertEquals("720", FuelCellJeiFormatting.fe(720.0D));
        assertEquals("10", FuelCellJeiFormatting.consumption());
    }

    @Test
    void usableFuelsFiltersZeroAndSortsByOutputDescThenId() {
        var diesel = new FuelCellFuelEntry(ResourceLocation.parse("createdieselgenerators:diesel"),
                List.of(Fluids.WATER), 14400.0D);
        var biodiesel = new FuelCellFuelEntry(ResourceLocation.parse("createdieselgenerators:biodiesel"),
                List.of(Fluids.WATER), 10800.0D);
        var ethanol = new FuelCellFuelEntry(ResourceLocation.parse("createdieselgenerators:ethanol"),
                List.of(Fluids.WATER), 5400.0D);
        var zero = new FuelCellFuelEntry(ResourceLocation.parse("createdieselgenerators:empty"),
                List.of(Fluids.WATER), 0.0D);
        var noFluid = new FuelCellFuelEntry(ResourceLocation.parse("createdieselgenerators:nofluid"),
                List.of(), 5000.0D);
        var sorted = FuelCellJeiFormatting.usableFuels(List.of(zero, ethanol, diesel, noFluid, biodiesel));
        assertEquals(List.of(diesel, biodiesel, ethanol), sorted);
        assertFalse(sorted.contains(zero));
        assertFalse(sorted.contains(noFluid));
        assertTrue(sorted.getFirst().fePerSec() >= sorted.getLast().fePerSec());
    }
}