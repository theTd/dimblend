package dimblend.experience.compat.cookery;

import javax.annotation.Nullable;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * Pure state-machine rules for boiling plain water inside Kaleidoscope Cookery's teapot into
 * {@code dimblend_experience:hot_kettle} (raw/spring water, purity 1 or 2) or
 * {@code dimblend_experience:muddy_hot_kettle} (dirty water, purity 0).
 */
public final class TeapotWaterBoilingRules {

    /** 12 seconds total boil time at 20 ticks/s. */
    public static final int BOIL_TICKS = 240;
    /** Matches {@code TeapotBlockEntity#tick}'s 23-tick status-0 cadence. */
    public static final int TICK_INTERVAL = 23;

    public static final ResourceLocation WATER_FLUID_ID = ResourceLocation.withDefaultNamespace("water");
    public static final ResourceLocation EMPTY_FLUID_ID = ResourceLocation.withDefaultNamespace("empty");

    public static final int PURITY_UNKNOWN = -1;
    public static final int PURITY_DIRTY = 0;
    public static final int PURITY_RAW = 1;
    public static final int PURITY_SPRING = 2;
    public static final int PURITY_PURIFIED = 3;

    public static final String TAG_WATER_PURITY = "DimBlendWaterPurity";
    public static final String TAG_BOILING_WATER = "DimBlendBoilingWater";

    public enum KettleOutcome {
        NONE,
        MUDDY_HOT_KETTLE,
        HOT_KETTLE
    }

    public record BoilStep(boolean boiling, int nextTick, KettleOutcome completed) {
    }

    public static boolean isWater(@Nullable ResourceLocation fluidId) {
        return WATER_FLUID_ID.equals(fluidId);
    }

    public static int clampStoredPurity(int purity) {
        if (purity < 0) {
            return PURITY_UNKNOWN;
        }
        return Math.min(purity, PURITY_PURIFIED);
    }

    public static int clampWaterPurity(int purity) {
        return Math.max(PURITY_DIRTY, Math.min(PURITY_PURIFIED, purity));
    }

    /**
     * Plain water boiling only runs when the teapot is idle ({@code status == 0}), holds
     * {@code minecraft:water}, has no tea ingredient, sits on an active heat source, and has
     * water purity in {@code {0, 1, 2}} (already-purified {@code 3} does not boil again).
     */
    public static boolean canBoilWater(
            int status,
            @Nullable ResourceLocation teaFluidId,
            boolean inputEmpty,
            boolean hasHeatSource,
            int waterPurity) {
        return status == 0
                && isWater(teaFluidId)
                && inputEmpty
                && hasHeatSource
                && waterPurity >= PURITY_DIRTY
                && waterPurity <= PURITY_SPRING;
    }

    public static KettleOutcome outcomeForPurity(int waterPurity) {
        return switch (waterPurity) {
            case PURITY_DIRTY -> KettleOutcome.MUDDY_HOT_KETTLE;
            case PURITY_RAW, PURITY_SPRING -> KettleOutcome.HOT_KETTLE;
            default -> KettleOutcome.NONE;
        };
    }

    /**
     * Advances one 23-tick boiling interval. Pauses/resets if heat is lost, a tea ingredient is
     * added, water is removed, or purity is already purified.
     */
    public static BoilStep step(
            boolean currentlyBoiling,
            int currentTick,
            int status,
            @Nullable ResourceLocation teaFluidId,
            boolean inputEmpty,
            boolean hasHeatSource,
            int waterPurity) {
        if (!canBoilWater(status, teaFluidId, inputEmpty, hasHeatSource, waterPurity)) {
            if (currentlyBoiling) {
                return new BoilStep(false, -1, KettleOutcome.NONE);
            }
            return new BoilStep(false, currentTick, KettleOutcome.NONE);
        }
        if (!currentlyBoiling) {
            return new BoilStep(true, BOIL_TICKS, KettleOutcome.NONE);
        }
        int remaining = currentTick - TICK_INTERVAL;
        if (remaining <= 0) {
            return new BoilStep(false, -1, outcomeForPurity(waterPurity));
        }
        return new BoilStep(true, remaining, KettleOutcome.NONE);
    }

    /**
     * Builds the replacement hot kettle block state preserving {@code FACING}, {@code WATERLOGGED},
     * and {@code VARIANT} (0..2) from the teapot block state.
     */
    @Nullable
    public static BlockState buildKettleBlockState(BlockState teapotState, KettleOutcome outcome) {
        HotKettleBlock block = switch (outcome) {
            case HOT_KETTLE -> HotKettleBlocks.HOT_KETTLE.get();
            case MUDDY_HOT_KETTLE -> HotKettleBlocks.MUDDY_HOT_KETTLE.get();
            case NONE -> null;
        };
        if (block == null) {
            return null;
        }
        BlockState state = block.defaultBlockState();
        if (teapotState.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            Direction facing = teapotState.getValue(BlockStateProperties.HORIZONTAL_FACING);
            state = state.setValue(HotKettleBlock.FACING, facing);
        }
        if (teapotState.hasProperty(BlockStateProperties.WATERLOGGED)) {
            state = state.setValue(HotKettleBlock.WATERLOGGED, teapotState.getValue(BlockStateProperties.WATERLOGGED));
        }
        Property<?> variantProp = teapotState.getBlock().getStateDefinition().getProperty("variant");
        if (variantProp instanceof IntegerProperty intProp && teapotState.hasProperty(intProp)) {
            int variant = Math.max(HotKettleBlock.COMMON,
                    Math.min(HotKettleBlock.CHAINED, teapotState.getValue(intProp)));
            state = state.setValue(HotKettleBlock.VARIANT, variant);
        }
        return state;
    }

    private TeapotWaterBoilingRules() {
    }
}
