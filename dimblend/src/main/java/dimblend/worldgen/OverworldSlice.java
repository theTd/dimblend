package dimblend.worldgen;

import com.mojang.serialization.Codec;

public enum OverworldSlice {
    /**
     * Surface lane keeps the full overworld depth (source Y-64–320, offset 0).
     * No depth cut and no top/bottom bedrock seal; instead
     * {@link SlicedOverworldChunkGenerator} replaces stone/deepslate with
     * {@code dimblend:panshi}: always at or below Y32, a four-layer graded fade at
     * Y33..35 (coordinate-hash probability 75%/50%/25%), plain stone again from Y36 up.
     * Air, fluids, ores and structures are preserved.
     */
    SURFACE("surface", 0, -64, 320, false, false),
    /**
     * Underground lane keeps the lower half of the overworld depth: source Y −64..32 shifted up by
     * 64 to target Y 0..96, with a bedrock floor and a ceiling seal. The bottom seal (y = −1) is
     * always {@code Blocks.BEDROCK}. The top seal (y = 96) is 100% {@code dimblend:panshi} — never
     * bedrock and never air, so the ceiling stays closed — and the solid blocks directly below it
     * fade into panshi over the top five layers (y = 95..92 at 80% / 60% / 40% / 20%,
     * coordinate-hash scatter like vanilla's nether-roof bedrock); below that (y ≤ 91) the lane is
     * untouched. See {@link SlicedOverworldChunkGenerator#undergroundCeilingPanshiChance}.
     */
    UNDERGROUND("underground", 64, -64, 32, true, true);

    public static final Codec<OverworldSlice> CODEC = Codec.STRING.xmap(OverworldSlice::byName, OverworldSlice::serializedName);

    private final String serializedName;
    private final int yOffset;
    private final int sourceMinY;
    private final int sourceMaxExclusiveY;
    private final boolean bottomBedrock;
    private final boolean topBedrock;

    OverworldSlice(
            String serializedName,
            int yOffset,
            int sourceMinY,
            int sourceMaxExclusiveY,
            boolean bottomBedrock,
            boolean topBedrock
    ) {
        this.serializedName = serializedName;
        this.yOffset = yOffset;
        this.sourceMinY = sourceMinY;
        this.sourceMaxExclusiveY = sourceMaxExclusiveY;
        this.bottomBedrock = bottomBedrock;
        this.topBedrock = topBedrock;
    }

    public String serializedName() {
        return this.serializedName;
    }

    public int yOffset() {
        return this.yOffset;
    }

    public int sourceMinY() {
        return this.sourceMinY;
    }

    public int sourceMaxExclusiveY() {
        return this.sourceMaxExclusiveY;
    }
    public boolean bottomBedrock() {
        return this.bottomBedrock;
    }

    public boolean topBedrock() {
        return this.topBedrock;
    }

    public int toSourceY(int targetY) {
        return targetY - this.yOffset;
    }

    public int toTargetY(int sourceY) {
        return sourceY + this.yOffset;
    }

    public boolean containsSourceY(int sourceY) {
        return sourceY >= this.sourceMinY && sourceY < this.sourceMaxExclusiveY;
    }

    public int targetMinY() {
        return this.toTargetY(this.sourceMinY);
    }

    public int targetMaxExclusiveY() {
        return this.toTargetY(this.sourceMaxExclusiveY);
    }

    public boolean isSealY(int targetY) {
        return (this.bottomBedrock && targetY == this.targetMinY() - 1)
                || (this.topBedrock && targetY == this.targetMaxExclusiveY());
    }

    /**
     * Only meaningful when {@link #bottomBedrock()} or {@link #topBedrock()} is
     * true; for a seal-free slice (e.g. SURFACE) this returns an out-of-world
     * Y that {@link #isSealY(int)} never matches, so callers must not treat it
     * as a floor level.
     */
    public int sealY() {
        return this.topBedrock ? this.targetMaxExclusiveY() : this.targetMinY() - 1;
    }

    public static OverworldSlice byName(String name) {
        for (OverworldSlice slice : values()) {
            if (slice.serializedName.equals(name)) {
                return slice;
            }
        }
        throw new IllegalArgumentException("unknown overworld slice: " + name);
    }
}
