package dimblend.experience.compat.cookery;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.util.Arrays;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

/**
 * Per-chunk persistent remaining burn-time map for lit Kaleidoscope stoves.
 *
 * <p>Keys pack chunk-local coordinates into an {@code int}: biased world Y ({@code y + 2048},
 * 12+ bits), local Z (4 bits), local X (4 bits). Only entries with {@code remainingBurnTicks > 0}
 * are stored; empty chunks omit the attachment on save.</p>
 */
public final class StoveFuelChunkData {

    private static final int Y_BIAS = 2048;

    public static final Codec<StoveFuelChunkData> CODEC = Codec.INT_STREAM.comapFlatMap(
            stream -> {
                int[] raw = stream.toArray();
                if ((raw.length & 1) != 0) {
                    return DataResult.error(() -> "Odd number of ints in stove_fuel chunk data: " + raw.length);
                }
                StoveFuelChunkData data = new StoveFuelChunkData();
                for (int i = 0; i < raw.length; i += 2) {
                    int key = raw[i];
                    int ticks = raw[i + 1];
                    if (ticks > 0) {
                        data.entries.put(key, ticks);
                    }
                }
                return DataResult.success(data);
            },
            data -> data.encodeStream());

    private final Int2IntOpenHashMap entries;

    public StoveFuelChunkData() {
        this.entries = new Int2IntOpenHashMap();
        this.entries.defaultReturnValue(0);
    }

    public static int packLocalKey(BlockPos pos) {
        return packLocalKey(pos.getX(), pos.getY(), pos.getZ());
    }

    public static int packLocalKey(int worldX, int worldY, int worldZ) {
        return ((worldY + Y_BIAS) << 8) | ((worldZ & 15) << 4) | (worldX & 15);
    }

    public static BlockPos unpackWorldPos(ChunkPos chunkPos, int localKey) {
        int localX = localKey & 15;
        int localZ = (localKey >> 4) & 15;
        int worldY = (localKey >> 8) - Y_BIAS;
        return new BlockPos(chunkPos.getMinBlockX() + localX, worldY, chunkPos.getMinBlockZ() + localZ);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int size() {
        return entries.size();
    }

    public int get(BlockPos pos) {
        return entries.get(packLocalKey(pos));
    }

    public void set(BlockPos pos, int remainingTicks) {
        int key = packLocalKey(pos);
        if (remainingTicks <= 0) {
            entries.remove(key);
        } else {
            entries.put(key, remainingTicks);
        }
    }

    public boolean remove(BlockPos pos) {
        return entries.remove(packLocalKey(pos)) > 0;
    }

    /** Decrements stored burn time by 1; removes the entry when it reaches {@code <= 0}. */
    public int decrement(BlockPos pos) {
        int key = packLocalKey(pos);
        int current = entries.get(key);
        if (current <= 1) {
            entries.remove(key);
            return 0;
        }
        int next = current - 1;
        entries.put(key, next);
        return next;
    }

    public int[] keysCopy() {
        return entries.keySet().toIntArray();
    }

    private IntStream encodeStream() {
        if (entries.isEmpty()) {
            return IntStream.empty();
        }
        int[] packed = new int[entries.size() * 2];
        int i = 0;
        for (Int2IntMap.Entry entry : entries.int2IntEntrySet()) {
            int ticks = entry.getIntValue();
            if (ticks > 0) {
                packed[i++] = entry.getIntKey();
                packed[i++] = ticks;
            }
        }
        return i == packed.length ? Arrays.stream(packed) : Arrays.stream(packed, 0, i);
    }
}
