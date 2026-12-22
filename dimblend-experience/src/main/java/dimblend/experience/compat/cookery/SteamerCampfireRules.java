package dimblend.experience.compat.cookery;

import net.minecraft.resources.ResourceLocation;

/**
 * Pure rules for the steamer campfire stove ({@code dimblend_experience:steamer_campfire}).
 *
 * <p>Water tank: 1500 mB, insert-only, <b>manual right-click only</b> — no block fluid handler
 * capability is registered, so pipes / pumps / taps can never fill it. A portable container holding
 * {@code amountMb} of water is accepted only when the remaining free space can swallow the whole
 * amount ({@code 1500 - currentWaterMb >= amountMb}, i.e. {@code currentWaterMb + amountMb <= 1500}),
 * mirroring Create's basin-style strict space gate and never overflowing/wasting water. Water
 * bucket (1000 mB) therefore only pours while {@code currentWaterMb <= 500}; water bottle / bowls /
 * muddy hot kettle (250 mB) while {@code <= 1250}; hot kettle (750 mB) while {@code <= 750}.</p>
 *
 * <p>While {@code lit=true} (not smoldering) the tank consumes 1 mB every 20 ticks (1 mB/s); when
 * extinguished or smoldering the counter never advances and no water is consumed.</p>
 */
public final class SteamerCampfireRules {

    public static final ResourceLocation BLOCK_ID =
            ResourceLocation.fromNamespaceAndPath("dimblend_experience", "steamer_campfire");
    public static final String BLOCK_ID_STRING = BLOCK_ID.toString();
    public static final String COOKERY_STEAMER_ID = "kaleidoscope_cookery:steamer";
    public static final String COOKERY_STOCKPOT_ID = "kaleidoscope_cookery:stockpot";

    public static final int WATER_CAPACITY_MB = 1500;
    /** Upper bound used when probing a generic {@code IFluidHandlerItem} container. */
    public static final int MAX_WATER_MB = WATER_CAPACITY_MB;
    public static final int WATER_TICK_INTERVAL = 20;
    public static final int WATER_CONSUMPTION_MB_PER_INTERVAL = 1;
    /** Purity 0 is dirty water and is rejected; raw water is 1. */
    public static final int MIN_WATER_PURITY = TeapotWaterBoilingRules.PURITY_RAW;
    /** Removing the steamer above keeps the converted stove with its water and fuel. */
    public static final boolean KEEP_CONVERTED_ON_STEAMER_REMOVE = true;
    /** Decision #6 option 2: manual right-click pouring only; no fluid handler capability is exposed. */
    public static final boolean ALLOW_PIPE_WATER_INSERT = false;

    public static final int WATER_BUCKET_MB = 1000;
    public static final int POTION_MB = 250;
    public static final int YAT_BOWL_MB = 250;
    public static final int HOT_KETTLE_MB = 750;
    public static final int MUDDY_HOT_KETTLE_MB = 250;

    public static final String KEY_TOO_DIRTY = "tip.dimblend_experience.steamer_campfire.too_dirty";
    public static final String KEY_WATER = "jade.dimblend_experience.steamer_campfire.water";
    public static final String KEY_WATER_EMPTY = "jade.dimblend_experience.steamer_campfire.water_empty";

    public static final String WATER_BUCKET_ITEM_ID = "minecraft:water_bucket";
    public static final String BUCKET_ITEM_ID = "minecraft:bucket";
    public static final String GLASS_BOTTLE_ITEM_ID = "minecraft:glass_bottle";
    public static final String POTION_ITEM_ID = "minecraft:potion";
    public static final String YAT_TERRACOTTA_WATER_BOWL_ID = "yet_another_thirst:terracotta_water_bowl";
    public static final String YAT_TERRACOTTA_BOWL_ID = "yet_another_thirst:terracotta_bowl";
    public static final String YAT_WOODEN_WATER_BOWL_ID = "yet_another_thirst:wooden_water_bowl";
    public static final String WOODEN_BOWL_ITEM_ID = "minecraft:bowl";
    public static final String HOT_KETTLE_ID = "dimblend_experience:hot_kettle";
    public static final String MUDDY_HOT_KETTLE_ID = "dimblend_experience:muddy_hot_kettle";

    public enum FillDecision {
        ACCEPT,
        REJECT_DIRTY,
        /** Tank is already at 1500 mB. */
        REJECT_FULL,
        /** Free space is smaller than the container's amount (would overflow/waste water). */
        REJECT_INSUFFICIENT_SPACE,
        REJECT_NONE
    }

    public record TickResult(int waterMb, int tickCounter, boolean changed) {
        public boolean waterChanged(int previousWaterMb) {
            return this.waterMb != previousWaterMb;
        }
    }

    /**
     * Whether an active stove state (lit or smoldering) must be extinguished by rain or water
     * directly above it. Covers both {@code lit=true} (flames) and {@code smoldering=true}.
     */
    public static boolean shouldExtinguishInRain(boolean lit, boolean smoldering) {
        return lit || smoldering;
    }

    /** Random ticks are only useful while lit (fuel tracking) or smoldering (rain extinguish). */
    public static boolean isRandomTickActive(boolean lit, boolean smoldering) {
        return lit || smoldering;
    }

    public static int clampWaterMb(int waterMb) {
        return Math.max(0, Math.min(WATER_CAPACITY_MB, waterMb));
    }

    public static int clampTickCounter(int tickCounter) {
        return Math.max(0, Math.min(WATER_TICK_INTERVAL - 1, tickCounter));
    }

    public static boolean hasWater(int waterMb) {
        return waterMb > 0;
    }

    public static boolean isWaterPurityUsable(int purity) {
        return purity >= MIN_WATER_PURITY;
    }

    /** Free space left in the 1500 mB tank. */
    public static int remainingSpaceMb(int currentMb) {
        return WATER_CAPACITY_MB - clampWaterMb(currentMb);
    }

    /** Whether pouring {@code amountMb} into a tank at {@code currentMb} is strictly lossless. */
    public static boolean hasRoomFor(int currentMb, int amountMb) {
        return amountMb > 0 && amountMb <= remainingSpaceMb(currentMb);
    }

    /**
     * Strict full-amount space gate (like Create's Item Drain): water is only accepted when the
     * tank's remaining free space can hold every mB the container offers — never a partial pour.
     */
    public static FillDecision decideFill(int currentMb, int amountMb, int purity) {
        if (amountMb <= 0) {
            return FillDecision.REJECT_NONE;
        }
        if (!isWaterPurityUsable(purity)) {
            return FillDecision.REJECT_DIRTY;
        }
        int current = clampWaterMb(currentMb);
        if (current >= WATER_CAPACITY_MB) {
            return FillDecision.REJECT_FULL;
        }
        if (!hasRoomFor(current, amountMb)) {
            return FillDecision.REJECT_INSUFFICIENT_SPACE;
        }
        return FillDecision.ACCEPT;
    }

    /** Amount actually stored when pouring {@code amountMb} into a tank at {@code currentMb} (clamped at 1500). */
    public static int addedMb(int currentMb, int amountMb) {
        int current = clampWaterMb(currentMb);
        int amount = Math.max(0, amountMb);
        return Math.max(0, Math.min(WATER_CAPACITY_MB, current + amount) - current);
    }

    /**
     * Legacy pipe-fill gate kept only so the unregistered {@code SteamerCampfireFluidHandler} still
     * compiles; decision #6 option 2 disables pipe insertion entirely ({@link #ALLOW_PIPE_WATER_INSERT}
     * is {@code false}), so this always answers {@link FillDecision#REJECT_NONE}.
     */
    public static FillDecision decidePipeFill(int currentMb, int amountMb, int purity) {
        if (!ALLOW_PIPE_WATER_INSERT) {
            return FillDecision.REJECT_NONE;
        }
        return decideFill(currentMb, amountMb, purity);
    }

    /**
     * Advances the water consumption counter by one tick. While extinguished, smoldering, or
     * empty, neither the counter nor the water level changes.
     */
    public static TickResult tickWater(int waterMb, boolean lit, boolean smoldering, int tickCounter) {
        int water = clampWaterMb(waterMb);
        int counter = clampTickCounter(tickCounter);
        if (!lit || smoldering || water <= 0) {
            return new TickResult(water, counter, false);
        }
        int next = counter + 1;
        if (next >= WATER_TICK_INTERVAL) {
            return new TickResult(Math.max(0, water - WATER_CONSUMPTION_MB_PER_INTERVAL), 0, true);
        }
        return new TickResult(water, next, true);
    }

    /**
     * Whether using {@code heldItemId} on {@code targetBlockId} converts the block into this stove.
     * Plain vanilla campfire + cookery stockpot (not sneaking, so cooking/sneak interactions stay
     * untouched); soul campfires never convert.
     */
    public static boolean shouldConvertCampfireWithStockpot(
            String targetBlockId, String heldItemId, boolean sneaking) {
        if (sneaking) {
            return false;
        }
        return CookwareHeatRules.isPlainCampfire(targetBlockId)
                && COOKERY_STOCKPOT_ID.equals(heldItemId);
    }

    /** Only {@code minecraft:campfire} is a valid source; anything else normalises to it. */
    public static String normalizeSourceCampfireId(String sourceCampfireId) {
        return CookwareHeatRules.CAMPFIRE_ID;
    }

    public static boolean shouldRestoreCampfireOnSteamerRemoved() {
        return !KEEP_CONVERTED_ON_STEAMER_REMOVE;
    }

    public static boolean isWaterLineEmpty(int waterMb) {
        return clampWaterMb(waterMb) <= 0;
    }

    private SteamerCampfireRules() {
    }
}