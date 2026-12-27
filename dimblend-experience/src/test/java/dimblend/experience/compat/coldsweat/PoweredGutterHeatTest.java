package dimblend.experience.compat.coldsweat;

import static net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PoweredGutterHeatTest {
    private static BlockState powered;

    @BeforeAll
    static void bootMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        powered = Blocks.LEVER.defaultBlockState().setValue(POWERED, true);
    }

    @Test
    void unpoweredAndMissingPropertyLeaveHeatingToTheTagWithoutReadingTheTank() {
        var heat = PoweredGutterHeat.resolve();
        for (var state : new BlockState[]{powered.setValue(POWERED, false), Blocks.STONE.defaultBlockState()}) {
            assertEquals(0.0, heat.temperature(null, state, 0.5, () -> fail("unexpected tank lookup")));
        }
    }

    @Test
    void poweredOnlyHeatsStoredSourceLava() {
        var heat = PoweredGutterHeat.resolve();
        for (var stack : new FluidStack[]{FluidStack.EMPTY, new FluidStack(Fluids.WATER, 2000),
                new FluidStack(Fluids.FLOWING_LAVA, 1)}) {
            assertEquals(0.0, heat.temperature(null, powered, 0.5, () -> stack));
        }
    }

    @Test
    void missingIntegrationUsesOnlyTheLiquidBlendRegardlessOfFill() {
        var heat = PoweredGutterHeat.resolve();
        for (int amount : new int[]{1, 2000}) {
            var stack = new FluidStack(Fluids.LAVA, amount);
            assertEquals(0.32, heat.temperature(null, powered, 0, () -> stack));
            assertEquals(0.32, heat.temperature(null, powered, 0.5, () -> stack));
            assertEquals(0.16, heat.temperature(null, powered, 4.25, () -> stack), 1e-12);
            assertEquals(0.0, heat.temperature(null, powered, 8, () -> stack));
            assertEquals(0.0, heat.temperature(null, powered, 9, () -> stack));
        }
    }

    @Test
    void honorsLiveToggleAndReturnsTheDelegatesValueIncludingZero() throws Exception {
        var enabled = new AtomicBoolean(false);
        var method = getClass().getMethod("testLiquidHeat", Level.class, double.class, FluidStack.class);
        var heat = new PoweredGutterHeat(enabled::get, () -> 8, method);
        assertEquals(0.0, heat.temperature(null, powered, 2, () -> fail("liquids disabled")));
        enabled.set(true);
        var lava = new FluidStack(Fluids.LAVA, 5);
        assertEquals(3.0, heat.temperature(null, powered, 2, () -> lava));
        assertEquals(0.0, heat.temperature(null, powered, 5, () -> lava));
    }

    @Test
    void failedInvocationFallsBackUsingTheConfiguredLiquidDistance() throws Exception {
        var method = getClass().getMethod("testLiquidHeat", Level.class, double.class, FluidStack.class);
        var heat = new PoweredGutterHeat(() -> true, () -> 4, method);
        var lava = new FluidStack(Fluids.LAVA, 1);
        assertEquals(0.16, heat.temperature(null, powered, 2.25, () -> lava), 1e-12);
    }

    public static double testLiquidHeat(Level level, double distance, FluidStack stack) {
        if (level == null && stack.getAmount() == 1) {
            throw new IllegalStateException("simulated unavailable fluid registry");
        }
        return stack.getAmount() - distance;
    }
}
