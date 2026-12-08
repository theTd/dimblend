package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PumpjackFracturingWaterTest {
    private final PumpjackFracturingWater water = new PumpjackFracturingWater(() -> {});
    private final FluidTank oil = new FluidTank(8000);
    private final IFluidHandler ports = water.capability(oil);

    @BeforeAll
    static void bootstrapMinecraft() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void waterPortMergesPuritiesUpToOneBucketAndNeverDrains() {
        assertEquals(2, ports.getTanks());
        assertEquals(8000, ports.getTankCapacity(0));
        assertEquals(1000, ports.getTankCapacity(1));
        FluidStack dirty = waterWithPurity(0, 650);
        FluidStack pure = waterWithPurity(3, 700);
        assertFalse(ports.isFluidValid(0, dirty));
        assertTrue(ports.isFluidValid(1, dirty));
        assertEquals(0, ports.fill(oil(100), FluidAction.EXECUTE));
        assertEquals(650, ports.fill(dirty, FluidAction.EXECUTE));
        assertEquals(350, ports.fill(pure, FluidAction.SIMULATE));
        assertEquals(650, water.amount());
        assertEquals(350, ports.fill(pure, FluidAction.EXECUTE));
        assertEquals(0, ports.fill(pure, FluidAction.EXECUTE));
        assertEquals(1000, ports.getFluidInTank(1).getAmount());
        assertEquals(Fluids.WATER, ports.getFluidInTank(1).getFluid());
        assertFalse(ports.getFluidInTank(1).has(DataComponents.CUSTOM_DATA));
        assertTrue(ports.drain(1000, FluidAction.EXECUTE).isEmpty());
        assertTrue(ports.drain(pure, FluidAction.EXECUTE).isEmpty());
        assertEquals(1000, water.amount());
    }

    @Test
    void dryStrokeNeverReachesTheOilTankOrDepositDepletion() {
        assertEquals(0, water.extract(oil(8000), stack -> fail("A dry stroke attempted to insert oil")));
        assertEquals(0, oil.getFluidAmount());
    }

    @Test
    void strokeOnlyPaysForOilActuallyAccepted() {
        ports.fill(waterWithPurity(2, 1000), FluidAction.EXECUTE);
        oil.fill(oil(7800), FluidAction.EXECUTE);

        assertEquals(200, extract(1000));
        assertEquals(800, water.amount());
        assertEquals(0, extract(1000));
        assertEquals(800, water.amount());
        assertEquals(8000, ports.drain(8000, FluidAction.EXECUTE).getAmount());
        assertEquals(800, extract(1000));
        assertEquals(0, water.amount());
    }

    @Test
    void partialTankProducesAndConsumesExactlyItsCurrentVolume() {
        ports.fill(waterWithPurity(1, 300), FluidAction.EXECUTE);
        assertEquals(300, extract(1000));
        assertEquals(300, oil.getFluidAmount());
        assertEquals(0, water.amount());
    }

    @Test
    void shortDepositLimitsStrokeAndEmptyDepositNeverReachesOilTank() {
        ports.fill(waterWithPurity(1, 1000), FluidAction.EXECUTE);
        assertEquals(0, water.extract(FluidStack.EMPTY, stack -> fail("An empty deposit attempted to insert oil")));
        assertEquals(1000, water.amount());
        assertEquals(250, extract(250));
        assertEquals(750, water.amount());
    }

    @Test
    void boundsReportedOilInsertionToTheOfferedAmount() {
        ports.fill(waterWithPurity(1, 1000), FluidAction.EXECUTE);
        assertEquals(0, water.extract(oil(250), stack -> -1));
        assertEquals(1000, water.amount());
        assertEquals(250, water.extract(oil(250), stack -> 1000));
        assertEquals(750, water.amount());
    }

    @Test
    void restoresWaterTankAndDiscardsLegacyCredit() {
        String creditKey = "DimBlendFracturingWaterCredit";
        RegistryAccess registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        ports.fill(waterWithPurity(3, 175), FluidAction.EXECUTE);
        CompoundTag saved = new CompoundTag();
        water.write(saved, registries);
        saved.putInt(creditKey, 825);

        PumpjackFracturingWater loaded = new PumpjackFracturingWater(() -> fail("Loading should not mark dirty"));
        loaded.read(saved, registries);
        assertFalse(saved.contains(creditKey));
        assertEquals(175, loaded.amount());

        CompoundTag resaved = new CompoundTag();
        loaded.write(resaved, registries);
        assertFalse(resaved.contains(creditKey));

        CompoundTag creditOnly = new CompoundTag();
        creditOnly.putInt(creditKey, 1000);
        loaded.read(creditOnly, registries);
        assertEquals(0, loaded.amount());
        assertEquals(0, loaded.extract(oil(1000), stack -> fail("Legacy credit attempted to insert oil")));
    }

    private int extract(int strokeOil) {
        return water.extract(oil(strokeOil), stack -> oil.fill(stack, FluidAction.EXECUTE));
    }

    private static FluidStack oil(int amount) {
        return new FluidStack(Fluids.LAVA, amount);
    }

    private static FluidStack waterWithPurity(int purity, int amount) {
        FluidStack stack = new FluidStack(Fluids.WATER, amount);
        CompoundTag components = new CompoundTag();
        components.putInt("Purity", purity);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(components));
        return stack;
    }
}
