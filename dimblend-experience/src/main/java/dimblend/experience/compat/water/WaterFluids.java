package dimblend.experience.compat.water;

import com.google.common.collect.MapMaker;
import dimblend.experience.compat.dirtywater.DirtyWaterRules;
import java.util.concurrent.ConcurrentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

public final class WaterFluids {

    // Create uses handler identity to de-duplicate simulated fills into different faces of one tank.
    private static final ConcurrentMap<IFluidHandler, IFluidHandler> STORAGE_HANDLERS =
            new MapMaker().weakKeys().weakValues().makeMap();

    public static int purity(FluidStack water) {
        var data = data(water).getUnsafe();
        return DirtyWaterRules.effectiveFluidPurity(data.contains("Purity"), data.getInt("Purity"));
    }

    public static boolean dirty(FluidStack stack) {
        return stack.is(Fluids.WATER) && DirtyWaterRules.isDirtyPurity(purity(stack));
    }

    public static FluidStack normalize(FluidStack incoming) {
        if (!incoming.is(Fluids.WATER) || data(incoming).contains("Purity")) {
            return incoming;
        }
        FluidStack tagged = incoming.copy();
        stamp(tagged, 0);
        return tagged;
    }

    public static void stamp(FluidStack water, int purity) {
        water.set(DataComponents.CUSTOM_DATA, data(water).update(tag -> tag.putInt("Purity", purity)));
    }

    private static CustomData data(FluidStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
    }

    public static ResourceLocation blockId(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock());
    }

    public static boolean isWaterSource(ResourceLocation block) {
        return WaterRules.WATER_INTAKE.equals(block) || WaterRules.HOSE_PULLEY.equals(block)
                || WaterRules.VOIDIC_WELL.equals(block);
    }

    public static IFluidHandler storage(IFluidHandler handler) {
        return handler instanceof StorageHandler ? handler : STORAGE_HANDLERS.computeIfAbsent(handler, StorageHandler::new);
    }

    public static IFluidHandler unwrapForBasinFill(IFluidHandler handler) {
        return handler instanceof StorageHandler storage ? storage.delegate() : handler;
    }

    public static FluidStack drainStorage(IFluidHandler handler, int amount, FluidAction action) {
        if (amount <= 0) {
            return FluidStack.EMPTY;
        }
        FluidStack candidate = handler.drain(amount, FluidAction.SIMULATE);
        if (candidate.isEmpty() || dirty(candidate)) {
            return FluidStack.EMPTY;
        }
        return action.simulate() ? candidate : handler.drain(amount, action);
    }

    public static FluidStack drainStorage(IFluidHandler handler, FluidStack resource, FluidAction action) {
        if (resource.isEmpty() || dirty(resource)) {
            return FluidStack.EMPTY;
        }
        FluidStack candidate = handler.drain(resource, FluidAction.SIMULATE);
        if (candidate.isEmpty() || dirty(candidate)) {
            return FluidStack.EMPTY;
        }
        return action.simulate() ? candidate : handler.drain(resource, action);
    }

    private record StorageHandler(IFluidHandler delegate) implements IFluidHandler {
        @Override
        public int getTanks() {
            return delegate.getTanks();
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return delegate.getFluidInTank(tank);
        }

        @Override
        public int getTankCapacity(int tank) {
            return delegate.getTankCapacity(tank);
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return delegate.isFluidValid(tank, stack);
        }

        @Override
        public int fill(FluidStack stack, FluidAction action) {
            return delegate.fill(stack, action);
        }

        @Override
        public FluidStack drain(int amount, FluidAction action) {
            return drainStorage(delegate, amount, action);
        }

        @Override
        public FluidStack drain(FluidStack resource, FluidAction action) {
            return drainStorage(delegate, resource, action);
        }
    }

    private WaterFluids() {
    }
}
