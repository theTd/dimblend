package dimblend.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import org.junit.jupiter.api.Test;

/**
 * {@link VoidscapeTankRules} 的真实 {@link FluidTank} 单测：构造一个容量已是 1000 mB 的储罐，
 * 用 {@link FluidTank#setFluid(FluidStack)} 模拟旧存档 {@code loadAdditional} 读回的超过容量的存量
 * （{@code FluidTank.readFromNBT} 不按容量 clamp），再验证 clamp 行为与后续 {@code fill} 的返回值。
 */
class VoidscapeTankRulesTest {

    private static FluidTank tankWithFluid(int amount) {
        FluidTank tank = new FluidTank(VoidscapeTankRules.SHRUNK_CAPACITY_MB, stack -> true);
        if (amount > 0) {
            tank.setFluid(new FluidStack(Fluids.WATER, amount));
        }
        return tank;
    }

    @Test
    void constantsMatchRequirement() {
        assertEquals(10_000, VoidscapeTankRules.ORIGINAL_CAPACITY_MB);
        assertEquals(1_000, VoidscapeTankRules.SHRUNK_CAPACITY_MB);
        assertTrue(VoidscapeTankRules.SHRUNK_CAPACITY_MB < VoidscapeTankRules.ORIGINAL_CAPACITY_MB);
    }

    @Test
    void oldFullTankClampsToShrunkCapacityAndLaterFillReturnsZeroInsteadOfNegative() {
        FluidTank tank = tankWithFluid(10_000);
        assertEquals(10_000, tank.getFluidAmount(), "precondition: old save loads 10000 mB into a 1000 mB tank");

        // 未 clamp 时 NeoForge FluidTank.fill 会返回负数（capacity - amount），这里先钉死这个前提。
        assertEquals(
                -9_000,
                tank.fill(new FluidStack(Fluids.WATER, 1_000), IFluidHandler.FluidAction.SIMULATE),
                "unclamped over-capacity tank must show the negative-fill bug this rule prevents");

        assertEquals(9_000, VoidscapeTankRules.clampFluidTankToShrunkCapacity(tank));
        assertEquals(1_000, tank.getFluidAmount());
        assertEquals(0, tank.fill(new FluidStack(Fluids.WATER, 1_000), IFluidHandler.FluidAction.SIMULATE));
        assertEquals(0, tank.fill(new FluidStack(Fluids.WATER, 1_000), IFluidHandler.FluidAction.EXECUTE));
        assertEquals(1_000, tank.getFluidAmount(), "EXECUTE fill on a clamped full tank must leave it unchanged");
    }

    @Test
    void partiallyOverfilledTankClampsToShrunkCapacity() {
        FluidTank tank = tankWithFluid(1_500);
        assertEquals(500, VoidscapeTankRules.clampFluidTankToShrunkCapacity(tank));
        assertEquals(1_000, tank.getFluidAmount());
        assertEquals(0, tank.fill(new FluidStack(Fluids.WATER, 1), IFluidHandler.FluidAction.SIMULATE));
    }

    @Test
    void tankAtExactCapacityIsUnchanged() {
        FluidTank tank = tankWithFluid(1_000);
        assertEquals(0, VoidscapeTankRules.clampFluidTankToShrunkCapacity(tank));
        assertEquals(1_000, tank.getFluidAmount());
    }

    @Test
    void tankBelowCapacityIsUnchanged() {
        FluidTank tank = tankWithFluid(500);
        assertEquals(0, VoidscapeTankRules.clampFluidTankToShrunkCapacity(tank));
        assertEquals(500, tank.getFluidAmount());
    }

    @Test
    void emptyTankIsSafeNoOp() {
        FluidTank tank = tankWithFluid(0);
        assertTrue(tank.isEmpty());
        assertEquals(0, VoidscapeTankRules.clampFluidTankToShrunkCapacity(tank));
        assertTrue(tank.isEmpty());
        assertEquals(0, tank.getFluidAmount());
    }

    @Test
    void nullTankIsSafeNoOp() {
        assertEquals(0, VoidscapeTankRules.clampFluidTankToShrunkCapacity(null));
        assertEquals(0, VoidscapeTankRules.clampFluidTank(null, VoidscapeTankRules.SHRUNK_CAPACITY_MB));
    }

    @Test
    void clampIsIdempotent() {
        FluidTank tank = tankWithFluid(10_000);
        assertEquals(9_000, VoidscapeTankRules.clampFluidTankToShrunkCapacity(tank));
        assertEquals(1_000, tank.getFluidAmount());
        assertEquals(0, VoidscapeTankRules.clampFluidTankToShrunkCapacity(tank));
        assertEquals(1_000, tank.getFluidAmount());
    }

    @Test
    void generalClampSupportsZeroAndRejectsNegativeCapacity() {
        FluidTank overfilled = tankWithFluid(1_500);
        assertEquals(0, VoidscapeTankRules.clampFluidTank(overfilled, -1), "negative max capacity must be a no-op");
        assertEquals(1_500, overfilled.getFluidAmount(), "negative max capacity must not drain anything");

        FluidTank tank = tankWithFluid(1_500);
        assertEquals(1_500, VoidscapeTankRules.clampFluidTank(tank, 0));
        assertEquals(0, tank.getFluidAmount());
    }

    /** Mirrors {@code CollectorBlockEntity}: private final fluids field. */
    private static final class PrivateFinalTankHolder {
        @SuppressWarnings("unused")
        private final FluidTank fluids;

        PrivateFinalTankHolder(int amount) {
            this.fluids = tankWithFluid(amount);
        }
    }

    /** Mirrors Coop/Defuser/Germinator/Infuser: public final fluids field. */
    private static final class PublicFinalTankHolder {
        public final FluidTank fluids;

        PublicFinalTankHolder(int amount) {
            this.fluids = tankWithFluid(amount);
        }
    }

    private static final class MissingFieldHolder {
        @SuppressWarnings("unused")
        private int processTick;
    }

    private static final class WrongFieldTypeHolder {
        @SuppressWarnings("unused")
        private final String fluids = "not a tank";
    }

    @Test
    void clampLoadedFluidReflectsPrivateFinalAndPublicFinalFluidsFields() {
        PrivateFinalTankHolder privateHolder = new PrivateFinalTankHolder(10_000);
        assertEquals(9_000, VoidscapeTankRules.clampLoadedFluid(privateHolder));
        assertEquals(1_000, privateHolder.fluids.getFluidAmount());
        assertEquals(0, VoidscapeTankRules.clampLoadedFluid(privateHolder), "second clamp is idempotent");

        PublicFinalTankHolder publicHolder = new PublicFinalTankHolder(4_200);
        assertEquals(3_200, VoidscapeTankRules.clampLoadedFluid(publicHolder));
        assertEquals(1_000, publicHolder.fluids.getFluidAmount());
    }

    @Test
    void clampLoadedFluidIsSafeForMissingOrWrongTypedFieldAndNull() {
        assertEquals(0, VoidscapeTankRules.clampLoadedFluid(null));
        assertEquals(0, VoidscapeTankRules.clampLoadedFluid(new MissingFieldHolder()));
        assertEquals(0, VoidscapeTankRules.clampLoadedFluid(new WrongFieldTypeHolder()));
    }
}