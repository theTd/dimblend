package dimblend.experience.compat.water;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import org.junit.jupiter.api.Test;

/**
 * 批次 1220（Q5 {@code void_all_water_open_end}）：{@link OpenEndedPipeWaterVoidRules} 纯函数。
 * 开口端排水对净水与脏水一律销毁（返回收到的全额），非水（岩浆等）保持 Create 原版逻辑。
 */
class OpenEndedPipeWaterVoidRulesTest {

    @Test
    void cleanWaterIsVoidedAtTheOpenEnd() {
        FluidStack clean = new FluidStack(Fluids.WATER, 1000);
        assertTrue(OpenEndedPipeWaterVoidRules.isWaterFluid(Fluids.WATER));
        assertTrue(OpenEndedPipeWaterVoidRules.isWaterFluid(Fluids.FLOWING_WATER),
                "flowing water is the same fluid family and must be voided too");
        assertTrue(OpenEndedPipeWaterVoidRules.shouldVoidOpenEndFill(clean));
        assertEquals(1000, OpenEndedPipeWaterVoidRules.voidedFillAmount(clean));
    }

    @Test
    void dirtyWaterIsVoidedAtTheOpenEndWithTheFullAmount() {
        FluidStack dirty = new FluidStack(Fluids.WATER, 640);
        WaterFluids.stamp(dirty, 0);
        assertTrue(WaterFluids.dirty(dirty), "fixture must actually be dirty water");
        assertTrue(OpenEndedPipeWaterVoidRules.shouldVoidOpenEndFill(dirty),
                "dirty water (Purity tag onFluids.WATER) must be voided like clean water");
        assertEquals(640, OpenEndedPipeWaterVoidRules.voidedFillAmount(dirty),
                "voiding accepts the full offered amount (like an empty creative tank), not capped at 1000");
    }

    @Test
    void voidedFillAmountIsNotCappedAtTankCapacityAndMatchesSimulateAndExecute() {
        FluidStack big = new FluidStack(Fluids.WATER, 4096);
        assertEquals(4096, OpenEndedPipeWaterVoidRules.voidedFillAmount(big),
                "simulate and execute both see the full amount so FluidNetwork never throttles or clogs");
        FluidStack small = new FluidStack(Fluids.WATER, 37);
        assertEquals(37, OpenEndedPipeWaterVoidRules.voidedFillAmount(small));
    }

    @Test
    void nonWaterFluidsKeepVanillaOpenEndBehaviour() {
        FluidStack lava = new FluidStack(Fluids.LAVA, 1000);
        assertFalse(OpenEndedPipeWaterVoidRules.isWaterFluid(Fluids.LAVA));
        assertFalse(OpenEndedPipeWaterVoidRules.shouldVoidOpenEndFill(lava),
                "lava must still flow out of the open end like vanilla Create");
        assertEquals(0, OpenEndedPipeWaterVoidRules.voidedFillAmount(lava));

        assertFalse(OpenEndedPipeWaterVoidRules.isWaterFluid(Fluids.EMPTY));
        assertFalse(OpenEndedPipeWaterVoidRules.isWaterFluid(null));
        assertFalse(OpenEndedPipeWaterVoidRules.shouldVoidOpenEndFill(null));
        assertFalse(OpenEndedPipeWaterVoidRules.shouldVoidOpenEndFill(FluidStack.EMPTY));
        assertEquals(0, OpenEndedPipeWaterVoidRules.voidedFillAmount(null));
        assertEquals(0, OpenEndedPipeWaterVoidRules.voidedFillAmount(FluidStack.EMPTY));
    }
}