package dimblend.experience.compat.cdg;

import java.util.Objects;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

public final class PumpjackPipeSweep {
    private static final String ANCHORED_KEY = "DimBlendAnchored";
    private static final String CURSOR_KEY = "DimBlendPipeSweepY";
    private static final int MAX_ALREADY_CONVERTED_PER_TICK = 8;

    public enum Segment {
        PIPE, OIL_PIPE, DEPOSIT, GAP
    }

    private boolean anchored;
    private Integer nextY;

    public boolean isAnchored() {
        return anchored;
    }

    public boolean isSweeping() {
        return nextY != null;
    }

    public void onExtraction(int pumpY) {
        anchored = true;
        // Recheck completed columns on subsequent strokes. Keep the cursor of any ongoing sweep.
        if (!isSweeping()) {
            nextY = pumpY - 1;
        }
    }

    public boolean tick(int minY, IntFunction<Segment> inspect, IntPredicate replace) {
        Integer previous = nextY;
        for (int i = 0; i < MAX_ALREADY_CONVERTED_PER_TICK && nextY != null; i++) {
            if (nextY < minY) {
                nextY = null;
                break;
            }
            Segment segment = inspect.apply(nextY);
            if (segment == Segment.OIL_PIPE) {
                nextY--;
                continue;
            }
            if (segment == Segment.DEPOSIT) {
                nextY = null;
            } else if (segment == Segment.PIPE && replace.test(nextY)) {
                nextY--;
            }
            break;
        }
        return !Objects.equals(previous, nextY);
    }

    public void write(CompoundTag tag) {
        tag.putBoolean(ANCHORED_KEY, anchored);
        if (nextY != null) {
            tag.putInt(CURSOR_KEY, nextY);
        } else {
            tag.remove(CURSOR_KEY);
        }
    }

    public void read(CompoundTag tag, int pumpY) {
        anchored = tag.getBoolean(ANCHORED_KEY);
        nextY = anchored && tag.contains(CURSOR_KEY, Tag.TAG_INT)
                ? Math.min(tag.getInt(CURSOR_KEY), pumpY - 1) : null;
    }
}
