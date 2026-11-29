package dimblend.compat.starlight;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.LongArrayTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Per-band "already had its guaranteed meteor shower" flags for {@code dimblend:rotating}.
 *
 * <p>Saved with the rotating level ({@code data/dimblend_starlight_weather.dat}) so a train that
 * leaves a band and comes back does not get a second guaranteed shower at the same 40% point, and
 * so a server restart does not re-arm a band the player already crossed.
 *
 * <p>Band indices are the same signed {@code floorDiv(x, bandSize)} values the HUD and
 * {@link StarlightWeatherRules} use; a negative band is a normal key, not an error.
 */
public final class StarlightMeteorGuarantees extends SavedData {
    private static final String FILE_ID = "dimblend_starlight_weather";
    private static final String BANDS_TAG = "guaranteed_bands";
    private static final SavedData.Factory<StarlightMeteorGuarantees> FACTORY =
            new SavedData.Factory<>(StarlightMeteorGuarantees::new, StarlightMeteorGuarantees::load, null);

    private final LongSet guaranteedBands = new LongOpenHashSet();

    public static StarlightMeteorGuarantees get(ServerLevel rotating) {
        return rotating.getDataStorage().computeIfAbsent(FACTORY, FILE_ID);
    }

    public boolean isGuaranteed(int band) {
        return this.guaranteedBands.contains(band);
    }

    public void markGuaranteed(int band) {
        if (this.guaranteedBands.add(band)) {
            this.setDirty();
        }
    }

    public int size() {
        return this.guaranteedBands.size();
    }

    private static StarlightMeteorGuarantees load(CompoundTag tag, HolderLookup.Provider registries) {
        StarlightMeteorGuarantees guarantees = new StarlightMeteorGuarantees();
        if (tag.contains(BANDS_TAG, Tag.TAG_LONG_ARRAY)) {
            for (long band : tag.getLongArray(BANDS_TAG)) {
                guarantees.guaranteedBands.add(band);
            }
        }
        return guarantees;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put(BANDS_TAG, new LongArrayTag(this.guaranteedBands.toLongArray()));
        return tag;
    }
}
