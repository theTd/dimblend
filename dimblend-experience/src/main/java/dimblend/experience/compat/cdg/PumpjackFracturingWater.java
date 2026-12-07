package dimblend.experience.compat.cdg;

import java.util.function.ToIntFunction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

public final class PumpjackFracturingWater {
    public static final int TANK_CAPACITY = 1000;
    public static final int MAX_CREDIT = 8000;
    private static final String TANK_KEY = "DimBlendFracturingWater";
    private static final String CREDIT_KEY = "DimBlendFracturingWaterCredit";

    private final FluidTank fracturingWaterTank = new FluidTank(TANK_CAPACITY);
    private final Runnable onChange;
    private int fracturingWaterCredit;

    public PumpjackFracturingWater(Runnable onChange) {
        this.onChange = onChange;
    }

    public int amount() {
        return fracturingWaterTank.getFluidAmount();
    }

    public int credit() {
        return fracturingWaterCredit;
    }

    public void sip() {
        int moved = Math.min(amount(), MAX_CREDIT - fracturingWaterCredit);
        if (moved > 0) {
            fracturingWaterTank.drain(moved, IFluidHandler.FluidAction.EXECUTE);
            fracturingWaterCredit += moved;
            onChange.run();
        }
    }

    public int extract(FluidStack requestedOil, ToIntFunction<FluidStack> insertOil) {
        int allowed = Math.min(requestedOil.getAmount(), credit() + amount());
        if (allowed <= 0) {
            return 0;
        }
        int produced = insertOil.applyAsInt(requestedOil.copyWithAmount(allowed));
        if (produced > 0) {
            int fromCredit = Math.min(produced, credit());
            fracturingWaterCredit -= fromCredit;
            if (produced > fromCredit) {
                fracturingWaterTank.drain(produced - fromCredit, IFluidHandler.FluidAction.EXECUTE);
            }
            onChange.run();
        }
        return produced;
    }

    public IFluidHandler capability(IFluidHandler oilOutput) {
        return new Ports(oilOutput);
    }

    public void write(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put(TANK_KEY, fracturingWaterTank.writeToNBT(registries, new CompoundTag()));
        tag.putInt(CREDIT_KEY, credit());
    }

    public void read(CompoundTag tag, HolderLookup.Provider registries) {
        fracturingWaterTank.readFromNBT(registries, tag.getCompound(TANK_KEY));
        FluidStack saved = fracturingWaterTank.getFluid();
        fracturingWaterTank.setFluid(isWater(saved)
                ? new FluidStack(Fluids.WATER, Math.min(saved.getAmount(), TANK_CAPACITY)) : FluidStack.EMPTY);
        fracturingWaterCredit = Math.clamp(tag.getInt(CREDIT_KEY), 0, MAX_CREDIT);
    }

    private static boolean isWater(FluidStack stack) {
        return !stack.isEmpty() && (stack.is(Fluids.WATER) || stack.is(FluidTags.WATER));
    }

    private final class Ports implements IFluidHandler {
        private final IFluidHandler oilOutput;

        private Ports(IFluidHandler oilOutput) {
            this.oilOutput = oilOutput;
        }

        @Override
        public int getTanks() {
            return 2;
        }

        @Override
        public FluidStack getFluidInTank(int tank) {
            return switch (tank) {
                case 0 -> oilOutput.getFluidInTank(0);
                case 1 -> fracturingWaterTank.getFluid();
                default -> FluidStack.EMPTY;
            };
        }

        @Override
        public int getTankCapacity(int tank) {
            return switch (tank) {
                case 0 -> oilOutput.getTankCapacity(0);
                case 1 -> TANK_CAPACITY;
                default -> 0;
            };
        }

        @Override
        public boolean isFluidValid(int tank, FluidStack stack) {
            return tank == 1 && isWater(stack);
        }

        @Override
        public int fill(FluidStack stack, FluidAction action) {
            if (!isWater(stack)) {
                return 0;
            }
            // Store only volume. YAT can stamp a purity component in FluidTank.fill even on untagged water.
            int stored = amount();
            int accepted = Math.min(stack.getAmount(), TANK_CAPACITY - stored);
            if (accepted > 0 && action.execute()) {
                fracturingWaterTank.setFluid(new FluidStack(Fluids.WATER, stored + accepted));
                onChange.run();
            }
            return accepted;
        }

        @Override
        public FluidStack drain(FluidStack stack, FluidAction action) {
            return oilOutput.drain(stack, action);
        }

        @Override
        public FluidStack drain(int amount, FluidAction action) {
            return oilOutput.drain(amount, action);
        }
    }
}
