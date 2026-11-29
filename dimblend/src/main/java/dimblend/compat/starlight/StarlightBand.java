package dimblend.compat.starlight;

import dimblend.DimBlendRegistries;
import dimblend.worldgen.BandIndex;
import dimblend.worldgen.BandLayout;
import dimblend.worldgen.RotatingChunkGenerator;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;

/**
 * Runtime predicates for the Eternal Starlight latitude inside {@code dimblend:rotating}.
 *
 * <p>The server answers from the seeded {@link BandLayout}: a column is starlight iff its delegate
 * generator's {@link BandLayout#laneName} is {@code "starlight"}. That is the same identity chunk
 * generation uses, so a band boundary and a weather boundary can never drift apart. The client has
 * no generator, so it falls back to the biome namespace {@code eternal_starlight} — the same
 * convention {@code RotatingDimensionEffects} uses to pick ES's sky.
 *
 * <p>Never treats the whole rotating dimension as starlight: nether/overworld/twilight bands keep
 * their own weather (or none), and only ES's real {@code eternal_starlight:starlight} dimension is
 * ever "outside" this helper.
 */
public final class StarlightBand {
    public static final String BIOME_NAMESPACE = "eternal_starlight";
    public static final String LANE_NAME = "starlight";

    private StarlightBand() {
    }

    public static boolean isRotating(LevelAccessor level) {
        return level instanceof Level world && world.dimension() == DimBlendRegistries.ROTATING_LEVEL;
    }

    public static boolean isStarlightBiome(Holder<Biome> biome) {
        return biome.unwrapKey()
                .map(key -> BIOME_NAMESPACE.equals(key.location().getNamespace()))
                .orElse(false);
    }

    /** Server-side, seed-accurate answer for one world column. */
    public static boolean isStarlightColumn(LevelAccessor level, int blockX) {
        if (!(level instanceof ServerLevel server) || server.dimension() != DimBlendRegistries.ROTATING_LEVEL) {
            return false;
        }
        ChunkGenerator generator = server.getChunkSource().getGenerator();
        if (!(generator instanceof RotatingChunkGenerator rotating)) {
            return false;
        }
        return LANE_NAME.equals(BandLayout.laneName(rotating.delegateForBlockX(blockX)));
    }

    /**
     * True when {@code pos} is on the rotating starlight lane. Server: band layout; client: biome
     * namespace (no generator is available there).
     */
    public static boolean isStarlightPos(LevelAccessor level, BlockPos pos) {
        if (level instanceof ServerLevel server && server.dimension() == DimBlendRegistries.ROTATING_LEVEL) {
            return isStarlightColumn(server, pos.getX());
        }
        return isRotating(level) && isStarlightBiome(level.getBiome(pos));
    }

    /** Configured band width of the rotating level, or the default when the generator is absent. */
    public static int bandSize(@Nullable LevelAccessor level) {
        if (level instanceof ServerLevel server) {
            ChunkGenerator generator = server.getChunkSource().getGenerator();
            if (generator instanceof RotatingChunkGenerator rotating) {
                return rotating.bandSize();
            }
        }
        return BandIndex.DEFAULT_BAND_SIZE;
    }

    /** Forward (+X) progress through the band that contains {@code x}, in {@code [0, 1]}. */
    public static double progress(LevelAccessor level, double x) {
        return StarlightWeatherRules.progress(x, bandSize(level));
    }
}
