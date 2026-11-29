package dimblend.worldgen;

/**
 * Noise-envelope translation for {@link YShiftedDensity}. Both edges follow {@code yOffset},
 * so a positive offset lifts the whole terrain window and a negative one drops it; the source
 * terrain then sits {@code yOffset} blocks off its own ground and never needs the generator to
 * invent ground below it.
 *
 * <p>The floor moving with a positive offset is load-bearing, not cosmetic: the source
 * dimension's own {@code min_y} is where its terrain starts (Twilight Forest's
 * {@code -32}, i.e. the last section above its bedrock layer). Keeping {@code minY} at 0 and
 * only growing {@code height} makes vanilla fill the gap with
 * {@code NoiseBasedChunkGenerator}'s {@code defaultBlock} and then
 * {@link YShiftedNoiseChunkGenerator}'s own bedrock cap — a solid stone/bedrock slab from the
 * level floor up to the shifted source floor, i.e. bedrock at Y=32 instead of -64…-59.
 * Snapping both edges to 16-block sections is what
 * {@link net.minecraft.world.level.levelgen.NoiseSettings} requires.
 */
public final class YShiftWindow {
    private YShiftWindow() {
    }

    public static int minY(int sourceMinY, int yOffset) {
        return Math.floorDiv(sourceMinY + yOffset, 16) * 16;
    }

    public static int height(int sourceMinY, int sourceHeight, int yOffset) {
        int minY = minY(sourceMinY, yOffset);
        int maxY = sourceMinY + sourceHeight + Math.max(0, yOffset);
        maxY = (maxY + 15) / 16 * 16;
        return maxY - minY;
    }
}
