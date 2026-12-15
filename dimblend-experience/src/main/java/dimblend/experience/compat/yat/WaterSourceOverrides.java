package dimblend.experience.compat.yat;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import java.util.Arrays;
import java.util.stream.IntStream;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;

/** Immutable sorted entries: biased world Y (12 bits), local Z/X (4 each), grade (2). */
public final class WaterSourceOverrides {
    public static final int ABSENT = -1;
    public static final WaterSourceOverrides EMPTY = new WaterSourceOverrides(new int[0]);
    public static final Codec<WaterSourceOverrides> CODEC = Codec.INT_STREAM.comapFlatMap(
            stream -> {
                try {
                    return DataResult.success(decode(stream.toArray()));
                } catch (IllegalArgumentException e) {
                    return DataResult.error(e::getMessage);
                }
            }, data -> Arrays.stream(data.entries));
    public static final StreamCodec<FriendlyByteBuf, WaterSourceOverrides> STREAM_CODEC = StreamCodec.of(
            (buf, data) -> buf.writeVarIntArray(data.entries),
            buf -> decode(buf.readVarIntArray(1 << 20)));

    private final int[] entries;

    private WaterSourceOverrides(int[] entries) {
        this.entries = entries;
    }

    private static WaterSourceOverrides decode(int[] entries) {
        int previous = -1;
        for (int entry : entries) {
            if (entry < 0 || entry >= (1 << 22) || (entry & 3) == 3 || (entry >> 2) <= previous) {
                throw new IllegalArgumentException("Invalid or unordered water source override");
            }
            previous = entry >> 2;
        }
        return new WaterSourceOverrides(entries);
    }

    public static int key(int x, int y, int z) {
        return ((y + 2048) << 8) | ((z & 15) << 4) | (x & 15);
    }

    static WaterSourceOverrides springs(IntStream keys) {
        return decode(keys.sorted().map(key -> (key << 2) | 2).toArray());
    }

    public boolean isEmpty() {
        return entries.length == 0;
    }

    public int get(int key) {
        int index = Arrays.binarySearch(entries, key << 2);
        if (index < 0) index = ~index;
        return index < entries.length && (entries[index] >> 2) == key ? entries[index] & 3 : ABSENT;
    }

    public WaterSourceOverrides with(int key, int grade) {
        if (key < 0 || key >= (1 << 20) || grade < ABSENT || grade > 2) {
            throw new IllegalArgumentException("Invalid water source override");
        }
        int old = get(key);
        if (old == grade) return this;
        int index = Arrays.binarySearch(entries, key << 2);
        if (index < 0) index = ~index;
        int size = entries.length + (old == ABSENT ? 1 : 0) - (grade == ABSENT ? 1 : 0);
        if (size == 0) return EMPTY;
        int[] updated = new int[size];
        System.arraycopy(entries, 0, updated, 0, index);
        int tail = index + (old == ABSENT ? 0 : 1);
        if (grade != ABSENT) updated[index++] = (key << 2) | grade;
        System.arraycopy(entries, tail, updated, index, entries.length - tail);
        return new WaterSourceOverrides(updated);
    }
}
