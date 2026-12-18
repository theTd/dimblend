package dimblend.experience.compat.cookery;

import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;

/**
 * Pure state-machine rules for boiling plain water inside Kaleidoscope Cookery's teapot.
 *
 * <p>Plain water boiling reuses KC's native {@code status = 1 (烹煮中) -> 2 (已完成)} state
 * machine so the floating status text, particles, sounds and boiling animation are identical to
 * brewing tea. The teapot block is not replaced on completion: picking the teapot up (or breaking
 * it, which routes through {@code getDrops()}) yields
 * {@code dimblend_experience:hot_kettle} (raw/spring water, purity 1 or 2) or
 * {@code dimblend_experience:muddy_hot_kettle} (dirty water, purity 0).</p>
 */
public final class TeapotWaterBoilingRules {

    /** 12 seconds total boil time at 20 ticks/s. */
    public static final int BOIL_TICKS = 240;
    /** Matches {@code TeapotBlockEntity#tick}'s 23-tick processing cadence. */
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
    public static final String TAG_WATER_BOILED = "DimBlendWaterBoiled";

    public enum KettleOutcome {
        NONE,
        MUDDY_HOT_KETTLE,
        HOT_KETTLE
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

    /** Water whose purity is dirty ({@code 0}) or unknown ({@code -1}, falls back to dirty). */
    public static boolean isDirtyWater(@Nullable ResourceLocation fluidId, int waterPurity) {
        return isWater(fluidId) && waterPurity <= PURITY_DIRTY;
    }

    /**
     * Whether an ingredient insertion must be refused because the teapot holds dirty water.
     * Only applies while idle with an empty ingredient slot and a non-empty held item; KC's own
     * {@code status != 0} checks cover the boiling/finished states.
     */
    public static boolean shouldRefuseIngredientForDirtyWater(
            int status,
            @Nullable ResourceLocation fluidId,
            boolean inputEmpty,
            boolean itemEmpty,
            int waterPurity) {
        return status == 0 && inputEmpty && !itemEmpty && isDirtyWater(fluidId, waterPurity);
    }

    /**
     * Plain water boiling only starts when the teapot is idle ({@code status == 0}), holds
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

    /** Native KC advanced water boiling to {@code status == 2} this tick: mark the water boiled. */
    public static boolean shouldCompleteWaterBoil(boolean boilingWater, int status, boolean inputEmpty) {
        return boilingWater && status == 2 && inputEmpty;
    }

    /**
     * Whether picking up / breaking the teapot should drop a hot kettle item instead of the
     * teapot. Uses the stage flags together with {@code status == 2} so contraption-driven
     * 1 -> 2 transitions (which skip the block entity's own tick tail) are covered too.
     */
    public static boolean shouldDropHotKettle(
            boolean boilingWater, boolean waterBoiled, int status, boolean inputEmpty) {
        return (boilingWater || waterBoiled) && status == 2 && inputEmpty;
    }

    /** Legacy save migration: an old boiling-water teapot had {@code status == 0}. */
    public static boolean shouldAdoptLegacyBoil(boolean boilingWater, int status) {
        return boilingWater && status == 0;
    }

    /** Empty buckets / any fluid container must not extract liquid before the kettle is taken. */
    public static boolean shouldBlockFluidRemoval(boolean boilingWater, boolean waterBoiled) {
        return boilingWater || waterBoiled;
    }

    private TeapotWaterBoilingRules() {
    }
}