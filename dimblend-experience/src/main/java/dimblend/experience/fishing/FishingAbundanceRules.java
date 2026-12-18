package dimblend.experience.fishing;

import java.util.Set;
import java.util.function.IntUnaryOperator;
import javax.annotation.Nullable;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;

/**
 * Pure rules for the fishing water-abundance mechanic.
 *
 * <p>Each chunk stores an abundance value capped at {@link #MAX_CHUNK_ABUNDANCE}; the
 * 5-chunk cross (center plus N/S/E/W neighbours) caps at {@link #MAX_CROSS_SUM}. A catch
 * increments the landing chunk until it reaches 4, then spills over to one random
 * neighbour that is still below 4. When the whole cross is full, fishing in that spot
 * stops producing bites entirely.</p>
 */
public final class FishingAbundanceRules {
    /** Single chunk cap (user locked: each chunk caps at 4). */
    public static final int MAX_CHUNK_ABUNDANCE = 4;
    /** Cross cap: center + 4 cardinal neighbours = 5 * 4. */
    public static final int MAX_CROSS_SUM = MAX_CHUNK_ABUNDANCE * 5;

    /** Eternal Starlight fish are not in {@code #minecraft:fishes}, so they need an explicit whitelist. */
    public static final Set<ResourceLocation> EXTRA_FISH_IDS = Set.of(
            ResourceLocation.parse("eternal_starlight:rookfish"),
            ResourceLocation.parse("eternal_starlight:rookfish_air_sac"),
            ResourceLocation.parse("eternal_starlight:luminofish"),
            ResourceLocation.parse("eternal_starlight:luminaris"));

    public enum IncrementTarget {
        CENTER(0, 0),
        NORTH(0, -1),
        SOUTH(0, 1),
        EAST(1, 0),
        WEST(-1, 0),
        NONE(0, 0);

        private final int chunkXOffset;
        private final int chunkZOffset;

        IncrementTarget(int chunkXOffset, int chunkZOffset) {
            this.chunkXOffset = chunkXOffset;
            this.chunkZOffset = chunkZOffset;
        }

        public int chunkXOffset() {
            return chunkXOffset;
        }

        public int chunkZOffset() {
            return chunkZOffset;
        }
    }

    private FishingAbundanceRules() {
    }

    /** Percentage shown in the action bar for a 5-chunk cross sum. */
    public static int abundancePercent(int sum) {
        if (sum >= 20) {
            return 0;
        }
        if (sum >= 16) {
            return 20;
        }
        if (sum >= 12) {
            return 40;
        }
        if (sum >= 8) {
            return 60;
        }
        if (sum >= 4) {
            return 80;
        }
        return 100;
    }

    /**
     * Choose which chunk receives the next +1: the center while it is below 4, otherwise
     * one uniformly random neighbour that is still below 4, otherwise {@link IncrementTarget#NONE}.
     * Candidate order for selection is NORTH, SOUTH, EAST, WEST.
     */
    public static IncrementTarget pickIncrementTarget(int center, int north, int south, int east, int west,
                                                      IntUnaryOperator nextInt) {
        if (center < MAX_CHUNK_ABUNDANCE) {
            return IncrementTarget.CENTER;
        }
        IncrementTarget[] candidates = new IncrementTarget[4];
        int count = 0;
        if (north < MAX_CHUNK_ABUNDANCE) {
            candidates[count++] = IncrementTarget.NORTH;
        }
        if (south < MAX_CHUNK_ABUNDANCE) {
            candidates[count++] = IncrementTarget.SOUTH;
        }
        if (east < MAX_CHUNK_ABUNDANCE) {
            candidates[count++] = IncrementTarget.EAST;
        }
        if (west < MAX_CHUNK_ABUNDANCE) {
            candidates[count++] = IncrementTarget.WEST;
        }
        if (count == 0) {
            return IncrementTarget.NONE;
        }
        int index = nextInt.applyAsInt(count);
        if (index < 0 || index >= count) {
            index = 0;
        }
        return candidates[index];
    }

    /**
     * Abundance fed to {@link #pickIncrementTarget} for one chunk of the landing cross. Unloaded chunks
     * ({@code loaded == false}) are reported as already full so a catch never picks a chunk that cannot be
     * written and silently drops the {@code +1}; display/block-sum paths keep using the raw {@code 0}.
     */
    public static int incrementAbundanceFor(boolean loaded, int storedAbundance) {
        if (!loaded) {
            return MAX_CHUNK_ABUNDANCE;
        }
        return Math.clamp(storedAbundance, 0, MAX_CHUNK_ABUNDANCE);
    }

    /** True when the drop list contains at least one fish (vanilla tag or 4 Eternal Starlight fish). */
    public static boolean isFishDrop(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        if (stack.is(ItemTags.FISHES)) {
            return true;
        }
        return isExtraFishId(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    public static boolean isExtraFishId(@Nullable ResourceLocation id) {
        return id != null && EXTRA_FISH_IDS.contains(id);
    }
}
