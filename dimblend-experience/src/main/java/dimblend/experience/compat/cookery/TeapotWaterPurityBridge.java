package dimblend.experience.compat.cookery;

import dimblend.experience.compat.dirtywater.DirtyWaterCompat;
import dimblend.experience.compat.dirtywater.DirtyWaterSourceRules;
import dimblend.experience.compat.water.WaterFluids;
import dimblend.experience.compat.yat.WaterItemPurity;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;

/**
 * Preserves YAT water purity (0..3) across all teapot water transfer boundaries:
 * bucket/container pours ({@code addTeaFluid}), bucket/container drains ({@code removeTeaFluid}
 * + Cookery {@code FluidUtils#fillItem}), world-source scoops ({@code TeapotItem#use}), and
 * copper-tap fills.
 */
public final class TeapotWaterPurityBridge {

    private static final String TAG_PURITY = "Purity";
    private static final ThreadLocal<Integer> TAKING_TEAPOT_WATER = new ThreadLocal<>();
    private static final ThreadLocal<Integer> SCOOPING_WORLD_WATER = new ThreadLocal<>();

    /**
     * Reads water purity from an input fluid container {@link ItemStack} BEFORE
     * {@code FluidUtils.emptyItem} empties it.
     *
     * <p>NeoForge's {@code FluidBucketWrapper#getFluid()} strips YAT's {@code Purity} component
     * from vanilla water buckets, so we inspect the {@code ItemStack} first (YAT
     * {@code WaterItemPurity} + raw {@code custom_data.Purity}), then fall back to the fluid
     * handler's {@link FluidStack}, defaulting to {@code 0} (dirty) for untagged water.
     * Non-water fluids return {@link TeapotWaterBoilingRules#PURITY_UNKNOWN}.</p>
     */
    public static int extractInputWaterPurity(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return TeapotWaterBoilingRules.PURITY_UNKNOWN;
        }
        IFluidHandlerItem cap = stack.getCapability(Capabilities.FluidHandler.ITEM);
        if (cap == null) {
            return TeapotWaterBoilingRules.PURITY_UNKNOWN;
        }
        FluidStack fluidInTank = cap.getFluidInTank(0);
        if (fluidInTank.isEmpty() || !fluidInTank.is(Fluids.WATER)) {
            return TeapotWaterBoilingRules.PURITY_UNKNOWN;
        }
        return extractWaterPurityFromStackOrFluid(stack, fluidInTank);
    }

    /**
     * Pure-ish helper separating item/fluid purity resolution from capability lookup for easier testing.
     */
    public static int extractWaterPurityFromStackOrFluid(ItemStack stack, FluidStack fluidInTank) {
        if (fluidInTank == null || fluidInTank.isEmpty() || !fluidInTank.is(Fluids.WATER)) {
            return TeapotWaterBoilingRules.PURITY_UNKNOWN;
        }
        if (stack != null && !stack.isEmpty()) {
            if (DirtyWaterCompat.purityAvailable()) {
                int yatItemPurity = WaterItemPurity.read(stack);
                if (yatItemPurity >= 0) {
                    return TeapotWaterBoilingRules.clampWaterPurity(yatItemPurity);
                }
            }
            CompoundTag itemTag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).getUnsafe();
            if (itemTag.contains(TAG_PURITY)) {
                return TeapotWaterBoilingRules.clampWaterPurity(itemTag.getInt(TAG_PURITY));
            }
        }
        CompoundTag fluidTag = fluidInTank.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).getUnsafe();
        if (fluidTag.contains(TAG_PURITY)) {
            return TeapotWaterBoilingRules.clampWaterPurity(fluidTag.getInt(TAG_PURITY));
        }
        if (DirtyWaterCompat.purityAvailable() && YatFluidBridge.hasPurity(fluidInTank)) {
            return TeapotWaterBoilingRules.clampWaterPurity(YatFluidBridge.getPurity(fluidInTank));
        }
        return TeapotWaterBoilingRules.PURITY_DIRTY;
    }

    public static int extractFluidPurity(FluidStack stack) {
        if (stack == null || stack.isEmpty() || !stack.is(Fluids.WATER)) {
            return TeapotWaterBoilingRules.PURITY_UNKNOWN;
        }
        return TeapotWaterBoilingRules.clampWaterPurity(WaterFluids.purity(stack));
    }

    public static FluidStack stampFluidPurity(FluidStack stack, int purity) {
        if (stack == null || stack.isEmpty() || !stack.is(Fluids.WATER) || purity < 0) {
            return stack;
        }
        WaterFluids.stamp(stack, TeapotWaterBoilingRules.clampWaterPurity(purity));
        return stack;
    }

    public static boolean withinTeapotTake(int purity, BooleanSupplier action) {
        Integer previous = TAKING_TEAPOT_WATER.get();
        TAKING_TEAPOT_WATER.set(TeapotWaterBoilingRules.clampWaterPurity(purity));
        try {
            return action.getAsBoolean();
        } finally {
            if (previous == null) {
                TAKING_TEAPOT_WATER.remove();
            } else {
                TAKING_TEAPOT_WATER.set(previous);
            }
        }
    }

    public static void stampTakenContainer(ItemStack stack) {
        Integer purity = TAKING_TEAPOT_WATER.get();
        if (purity == null || stack == null || stack.isEmpty()) {
            return;
        }
        int clamped = TeapotWaterBoilingRules.clampWaterPurity(purity);
        if (DirtyWaterCompat.purityAvailable()) {
            WaterItemPurity.write(stack, clamped);
            return;
        }
        if (stack.is(Items.WATER_BUCKET)) {
            CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            tag.putInt(TAG_PURITY, clamped);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
    }

    public static int readWorldWaterPurity(Level level, BlockPos pos) {
        return DirtyWaterSourceRules.readWorldWaterPurity(level, pos);
    }

    public static boolean withinScoopPurity(int purity, BooleanSupplier action) {
        Integer previous = SCOOPING_WORLD_WATER.get();
        SCOOPING_WORLD_WATER.set(purity < 0 ? TeapotWaterBoilingRules.PURITY_DIRTY
                : TeapotWaterBoilingRules.clampWaterPurity(purity));
        try {
            return action.getAsBoolean();
        } finally {
            if (previous == null) {
                SCOOPING_WORLD_WATER.remove();
            } else {
                SCOOPING_WORLD_WATER.set(previous);
            }
        }
    }

    public static int currentScoopPurityOrDefault() {
        Integer purity = SCOOPING_WORLD_WATER.get();
        return purity == null ? TeapotWaterBoilingRules.PURITY_DIRTY
                : TeapotWaterBoilingRules.clampWaterPurity(purity);
    }

    /**
     * Persists the scooped water purity into a teapot item's {@code BLOCK_ENTITY_DATA} tag.
     * Non-water fluids never keep a stale purity value.
     */
    public static void writeScoopedPurity(CompoundTag tag, boolean water, int purity) {
        if (tag == null) {
            return;
        }
        if (water) {
            tag.putInt(TeapotWaterBoilingRules.TAG_WATER_PURITY,
                    TeapotWaterBoilingRules.clampWaterPurity(purity));
        } else {
            tag.remove(TeapotWaterBoilingRules.TAG_WATER_PURITY);
        }
    }

    /**
     * Reads the water purity stored in a teapot item's {@code BLOCK_ENTITY_DATA} tag.
     * Unknown/missing values fall back to {@link TeapotWaterBoilingRules#PURITY_DIRTY}.
     */
    public static int readItemWaterPurity(CompoundTag blockEntityTag) {
        if (blockEntityTag == null || !blockEntityTag.contains(TeapotWaterBoilingRules.TAG_WATER_PURITY)) {
            return TeapotWaterBoilingRules.PURITY_DIRTY;
        }
        return TeapotWaterBoilingRules.clampWaterPurity(
                blockEntityTag.getInt(TeapotWaterBoilingRules.TAG_WATER_PURITY));
    }

    /**
     * A teapot item whose {@code Status} is non-zero (cooking/finished) must fail before
     * {@code pickupBlock}, otherwise it would consume a world water source and then fail to fill.
     * Missing {@code Status} is treated as 0 (idle), matching KC's own {@code getInt} default.
     */
    public static boolean shouldFailUseBeforeScoop(CompoundTag blockEntityTag) {
        return blockEntityTag != null && blockEntityTag.getInt("Status") != 0;
    }

    /**
     * Whether the item tooltip should append the inherited purity suffix: only an idle teapot
     * ({@code Status == 0}) holding {@code minecraft:water} carries a meaningful water purity.
     */
    public static boolean shouldShowInheritedPurityInHover(CompoundTag blockEntityTag) {
        return blockEntityTag != null
                && blockEntityTag.getInt("Status") == 0
                && TeapotWaterBoilingRules.WATER_FLUID_ID.toString().equals(blockEntityTag.getString("TeaFluidId"));
    }

    /** Lazy holder so YAT classes are only linked when YAT is loaded. */
    private static final class YatFluidBridge {
        private static boolean hasPurity(FluidStack stack) {
            return dev.minhnh.yetanotherthirst.compat.FluidPurityHelper.hasPurity(stack);
        }

        private static int getPurity(FluidStack stack) {
            return dev.minhnh.yetanotherthirst.compat.FluidPurityHelper.getPurity(stack);
        }
    }

    private TeapotWaterPurityBridge() {
    }
}
