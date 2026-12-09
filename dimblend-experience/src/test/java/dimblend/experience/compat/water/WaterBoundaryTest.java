package dimblend.experience.compat.water;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.items.ItemStackHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class WaterBoundaryTest {

    @BeforeAll
    static void bootMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void normalizeWaterWithoutMutatingTheIncomingStackOrDroppingOtherComponents() {
        var untagged = new FluidStack(Fluids.WATER, 27);
        untagged.set(DataComponents.CUSTOM_DATA, CustomData.EMPTY.update(tag -> tag.putInt("Other", 42)));
        var normalized = WaterFluids.normalize(untagged);
        assertEquals(27, normalized.getAmount());
        assertTrue(WaterFluids.dirty(normalized));
        assertFalse(untagged.get(DataComponents.CUSTOM_DATA).contains("Purity"));
        var tag = normalized.get(DataComponents.CUSTOM_DATA).getUnsafe();
        assertEquals(0, tag.getInt("Purity"));
        assertEquals(42, tag.getInt("Other"));
    }

    @Test
    void wirelessReceiverCanFillButCannotExportRawWater() {
        var tank = new FluidTank(1_000);
        var receiver = WaterFluids.storage(tank);
        assertSame(receiver, WaterFluids.storage(tank));
        for (FluidStack water : new FluidStack[]{new FluidStack(Fluids.WATER, 250), water(0, 250)}) {
            tank.setFluid(FluidStack.EMPTY);
            assertEquals(250, receiver.fill(water, FluidAction.EXECUTE));
            for (FluidAction action : FluidAction.values()) {
                assertTrue(receiver.drain(50, action).isEmpty());
                assertTrue(receiver.drain(water.copyWithAmount(50), action).isEmpty());
                assertEquals(250, tank.getFluidAmount());
            }
        }
        tank.setFluid(water(1, 250));
        assertEquals(50, receiver.drain(50, FluidAction.SIMULATE).getAmount());
        assertEquals(50, receiver.drain(water(1, 50), FluidAction.EXECUTE).getAmount());
        assertEquals(200, tank.getFluidAmount());
    }

    @Test
    void onlyExplicitlyDirtyWaterBucketsAndWaterPotionsAreRejected() {
        var bucket = new ItemStack(Items.WATER_BUCKET);
        var bottle = PotionContents.createItemStack(Items.POTION, Potions.WATER);
        assertFalse(WaterItems.dirty(bucket));
        assertFalse(WaterItems.dirty(bottle));
        CustomData.update(DataComponents.CUSTOM_DATA, bucket, tag -> tag.putInt("Purity", 0));
        CustomData.update(DataComponents.CUSTOM_DATA, bottle, tag -> tag.putInt("Purity", 0));
        assertTrue(WaterItems.dirty(bucket));
        assertTrue(WaterItems.dirty(bottle));
        assertFalse(WaterItems.allows(new Slot(new SimpleContainer(1), 0, 0, 0), bucket));

        var poison = PotionContents.createItemStack(Items.POTION, Potions.POISON);
        CustomData.update(DataComponents.CUSTOM_DATA, poison, tag -> tag.putInt("Purity", 0));
        assertFalse(WaterItems.dirty(poison));
        CustomData.update(DataComponents.CUSTOM_DATA, bottle, tag -> tag.putInt("Purity", 1));
        assertFalse(WaterItems.dirty(bottle));
    }

    @Test
    void automatedInsertReturnsTheEntireDirtyStackAndLegacyContentsCanBeRemoved() {
        var dirty = new ItemStack(Items.WATER_BUCKET);
        CustomData.update(DataComponents.CUSTOM_DATA, dirty, tag -> tag.putInt("Purity", 0));
        var raw = new ItemStackHandler(1);
        var automation = AutomationItems.guard(raw);
        assertSame(dirty, automation.insertItem(0, dirty, true));
        assertSame(dirty, automation.insertItem(0, dirty, false));
        assertTrue(raw.getStackInSlot(0).isEmpty());
        raw.setStackInSlot(0, dirty);
        assertTrue(WaterItems.dirty(automation.extractItem(0, 1, false)));
        assertTrue(raw.getStackInSlot(0).isEmpty());
    }

    private static FluidStack water(int purity, int amount) {
        var water = new FluidStack(Fluids.WATER, amount);
        WaterFluids.stamp(water, purity);
        return water;
    }
}
