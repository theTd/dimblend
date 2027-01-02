package dimblend.worldgen;

import dimblend.api.RegionOverrides;
import java.util.List;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

public final class BandLayout {
    public static final int SURFACE_WEIGHT = BandLaneAssigner.SURFACE_WEIGHT;

    private enum Lane {
        SURFACE,
        UNDERGROUND,
        NETHER,
        END,
        AETHER,
        TWILIGHT,
        STARLIGHT,
        OTHERSIDE,
        VOIDSCAPE,
        MOD
    }

    private final List<ChunkGenerator> delegates;
    private final Lane[] lanes;
    private final byte[] kinds;
    private final BandLaneAssigner assigner;

    public BandLayout(List<ChunkGenerator> delegates, long seed) {
        this.delegates = delegates;
        this.lanes = classify(delegates);
        requireLane(Lane.SURFACE);
        requireLane(Lane.UNDERGROUND);
        requireLane(Lane.NETHER);
        requireLane(Lane.END);
        this.kinds = kindsOf(this.lanes);
        this.assigner = new BandLaneAssigner(this.kinds, seed);
    }

    public long seed() {
        return this.assigner.seed();
    }

    /**
     * Delegate that generates {@code region}. A region another mod forced to
     * {@link dimblend.api.RegionOverrides.Override#END_BARREN} resolves to the first End delegate
     * regardless of the seeded draw, so boundary walls/gates ({@link #sameLaneAcrossBoundary}),
     * the no-structure zone, lane pushes, depot sites and reward-wagon lookups all see the
     * forced End. The seeded assignment is still walked first, so the assigner's sequential
     * cache stays complete for every region.
     */
    public int delegateIndex(int region) {
        return BarrenRegionGeneration.delegateIndexFor(this.kinds, region, this.assigner.delegateIndex(region));
    }

    public ChunkGenerator delegate(int region) {
        return this.delegates.get(this.delegateIndex(region));
    }

    /** True when {@code region} resolves to a Twilight Forest lane (respecting region overrides). */
    public boolean isTwilightRegion(int region) {
        return this.lanes[this.delegateIndex(region)] == Lane.TWILIGHT;
    }

    public static int regionOfBlockX(int blockX, int bandSize) {
        return Math.floorDiv(blockX, bandSize);
    }

    /**
     * Lane name of the region one step farther from spawn than {@code region} when that
     * neighbor is known without leaking the seeded draw: a forced {@link
     * dimblend.api.RegionOverrides.Override#END_BARREN} (its real lane, "end"), a fixed
     * 0–21/32–33 lane, or the forced closer of a freshly opened surface run. Null when it
     * is a random draw — the HUD shows "未知" then.
     */
    @javax.annotation.Nullable
    public String scriptedOutwardLaneName(int region) {
        int next = region + (region < 0 ? -1 : 1);
        if (RegionOverrides.isBarren(next)) {
            // Delegating through delegateIndex keeps the lane name in one place: an overridden
            // region resolves to the first End delegate.
            return laneName(this.delegates.get(this.delegateIndex(next)));
        }
        int index = this.assigner.scriptedOutwardDelegate(region);
        return index < 0 ? null : laneName(this.delegates.get(index));
    }

    /**
     * True when blockX is a region-boundary column (local X == 0) and both adjacent regions
     * share a {@link #laneName} identity, e.g. spawn-adjacent 0/1 (both surface), 5/6
     * (both underground), or 11/12 (both nether). Twilight vs starlight (or aether vs
     * voidscape, …) still count as different lanes. Same-name boundaries get no
     * partition wall, no warp gate, and no {@link RegionBoundaryNoStructureZone}
     * — see {@link RegionBoundaryWall}.
     */
    public boolean sameLaneAcrossBoundary(int blockX, int bandSize) {
        if (Math.floorMod(blockX, bandSize) != 0) {
            return false;
        }
        int region = regionOfBlockX(blockX, bandSize);
        return laneName(this.delegate(region - 1)).equals(laneName(this.delegate(region)));
    }

    public static boolean isSurfaceOverworld(ChunkGenerator delegate) {
        return laneOf(delegate) == Lane.SURFACE;
    }

    /**
     * Fixed-script delegate for {@code region}, used before the seeded layout exists (or when
     * it never will, e.g. {@link RotatingBiomeSource} with no generator bound). Forced
     * {@link RegionOverrides.Override#END_BARREN} regions resolve to the first End delegate
     * here too, so a biome query that runs before the layout is built still sees the override.
     */
    public static int fixedDelegateIndex(int region, List<ChunkGenerator> delegates) {
        Lane[] lanes = classify(delegates);
        if (RegionOverrides.isBarren(region)) {
            int end = firstOf(lanes, Lane.END);
            if (end >= 0) {
                return end;
            }
        }
        Lane lane = fixedLane(Math.abs(region));
        int index = firstOf(lanes, lane == null ? Lane.SURFACE : lane);
        if (index < 0) {
            index = firstOf(lanes, Lane.SURFACE);
        }
        return index >= 0 ? index : 0;
    }

    /**
     * Fixed lane for distance |region| from spawn. Null = random pool.
     * Script is 0–21 plus 32–33; positive and negative sides mirror the same sequence.
     */
    @javax.annotation.Nullable
    private static Lane fixedLane(int distance) {
        return switch (BandLaneAssigner.fixedKind(distance)) {
            case BandLaneAssigner.SURFACE -> Lane.SURFACE;
            case BandLaneAssigner.UNDERGROUND -> Lane.UNDERGROUND;
            case BandLaneAssigner.NETHER -> Lane.NETHER;
            case BandLaneAssigner.END -> Lane.END;
            case BandLaneAssigner.AETHER -> Lane.AETHER;
            case BandLaneAssigner.TWILIGHT -> Lane.TWILIGHT;
            case BandLaneAssigner.STARLIGHT -> Lane.STARLIGHT;
            case BandLaneAssigner.OTHERSIDE -> Lane.OTHERSIDE;
            case BandLaneAssigner.VOIDSCAPE -> Lane.VOIDSCAPE;
            default -> null;
        };
    }

    private static int firstOf(Lane[] lanes, Lane lane) {
        for (int i = 0; i < lanes.length; i++) {
            if (lanes[i] == lane) {
                return i;
            }
        }
        return -1;
    }

    public static boolean isTwilight(ChunkGenerator delegate) {
        if (delegate instanceof YShiftedNoiseChunkGenerator shifted) {
            return shifted.sourceSettingsKey()
                    .map(key -> "twilightforest".equals(key.location().getNamespace()))
                    .orElse(false);
        }
        ResourceLocation settings = noiseSettings(delegate);
        return settings != null && "dimblend".equals(settings.getNamespace()) && settings.getPath().contains("twilight");
    }

    /**
     * Peel dimblend wrappers so lane identity sees the source generator
     * ({@code voidscape:void} inside {@code dimblend:y_shifted}, overworld inside a slice).
     * Does not unwrap {@link YShiftedNoiseChunkGenerator}: that <em>is</em> the Twilight
     * delegate, and its settings holder is a runtime-only direct value.
     */
    public static ChunkGenerator unwrap(ChunkGenerator delegate) {
        if (delegate instanceof YShiftedChunkGenerator shifted) {
            return unwrap(shifted.inner());
        }
        if (delegate instanceof SlicedOverworldChunkGenerator sliced) {
            return unwrap(sliced.inner());
        }
        return delegate;
    }

    /** Voidscape void islands use bedrock as terrain; corridor must carve through it. */
    public static boolean isVoidscape(ChunkGenerator delegate) {
        ResourceLocation id = identity(delegate);
        return id != null && "voidscape".equals(id.getNamespace());
    }

    /**
     * Stable lane name for a delegate, used by /dimblend find tab completion and lookup.
     * surface / underground / nether / end / twilight / starlight or the settings/codec namespace
     */
    public static String laneName(ChunkGenerator delegate) {
        if (delegate instanceof SlicedOverworldChunkGenerator sliced) {
            return sliced.slice() == OverworldSlice.SURFACE ? "surface" : "underground";
        }
        if (isTwilight(delegate)) {
            return "twilight";
        }
        ResourceLocation id = identity(delegate);
        if (id == null) {
            return "mod";
        }
        String namespace = id.getNamespace();
        if ("minecraft".equals(namespace)) {
            return switch (id.getPath()) {
                case "overworld" -> "surface";
                case "nether" -> "nether";
                case "end" -> "end";
                default -> "mod";
            };
        }
        if ("dimblend".equals(namespace)) {
            return "twilight";
        }
        if ("eternal_starlight".equals(namespace)) {
            return "starlight";
        }
        return namespace;
    }

    /**
     * Prefer noise-settings key when available; otherwise the registered chunk-generator
     * type name. Non-noise delegates (Eternal Starlight, Voidscape) only expose the latter.
     */
    @javax.annotation.Nullable
    private static ResourceLocation identity(ChunkGenerator delegate) {
        if (delegate instanceof YShiftedChunkGenerator shifted) {
            ResourceLocation stored = shifted.sourceIdentity();
            if (stored != null) {
                return stored;
            }
        }
        delegate = unwrap(delegate);
        ResourceLocation settings = noiseSettings(delegate);
        if (settings != null) {
            return settings;
        }
        return delegate.getTypeNameForDataFixer().map(ResourceKey::location).orElse(null);
    }

    public boolean touchesSurfaceTwilightSeam(int blockX, int bandSize) {
        return this.surfaceTwilightSeamWeight(blockX, bandSize) >= 0.0f;
    }

    public float surfaceTwilightSeamWeight(int blockX, int bandSize) {
        int region = regionOfBlockX(blockX, bandSize);
        int local = Math.floorMod(blockX, bandSize);
        int here = this.delegateIndex(region);
        if (local < BandIndex.SEAM_WIDTH) {
            int west = this.delegateIndex(region - 1);
            if (isSurfaceTwilightPair(here, west)) {
                float u = local / (BandIndex.SEAM_WIDTH * 2.0f) + 0.5f;
                return smooth(isSurfaceOverworld(this.delegates.get(here)) ? u : 1.0f - u);
            }
        }
        if (local >= bandSize - BandIndex.SEAM_WIDTH) {
            int east = this.delegateIndex(region + 1);
            if (isSurfaceTwilightPair(here, east)) {
                float u = (local - (bandSize - BandIndex.SEAM_WIDTH)) / (BandIndex.SEAM_WIDTH * 2.0f);
                return smooth(isSurfaceOverworld(this.delegates.get(here)) ? 1.0f - u : u);
            }
        }
        return -1.0f;
    }

    public int surfaceDelegateForSeam(int blockX, int bandSize) {
        return this.pairDelegate(blockX, bandSize, true);
    }

    public int twilightDelegateForSeam(int blockX, int bandSize) {
        return this.pairDelegate(blockX, bandSize, false);
    }

    private int pairDelegate(int blockX, int bandSize, boolean surface) {
        int region = regionOfBlockX(blockX, bandSize);
        int a = this.delegateIndex(region);
        int local = Math.floorMod(blockX, bandSize);
        int b = local < BandIndex.SEAM_WIDTH ? this.delegateIndex(region - 1) : this.delegateIndex(region + 1);
        boolean aSurface = isSurfaceOverworld(this.delegates.get(a));
        return surface == aSurface ? a : b;
    }

    private boolean isSurfaceTwilightPair(int a, int b) {
        ChunkGenerator left = this.delegates.get(a);
        ChunkGenerator right = this.delegates.get(b);
        return isSurfaceOverworld(left) && isTwilight(right) || isTwilight(left) && isSurfaceOverworld(right);
    }

    private static float smooth(float u) {
        u = Math.max(0.0f, Math.min(1.0f, u));
        return u * u * (3.0f - 2.0f * u);
    }

    private void requireLane(Lane lane) {
        if (firstLane(lane) < 0) {
            throw new IllegalStateException("rotating delegates missing " + lane);
        }
    }

    private int firstLane(Lane lane) {
        for (int i = 0; i < this.lanes.length; i++) {
            if (this.lanes[i] == lane) {
                return i;
            }
        }
        return -1;
    }

    private static byte[] kindsOf(Lane[] lanes) {
        byte[] kinds = new byte[lanes.length];
        for (int i = 0; i < lanes.length; i++) {
            kinds[i] = switch (lanes[i]) {
                case SURFACE -> BandLaneAssigner.SURFACE;
                case UNDERGROUND -> BandLaneAssigner.UNDERGROUND;
                case NETHER -> BandLaneAssigner.NETHER;
                case END -> BandLaneAssigner.END;
                case AETHER -> BandLaneAssigner.AETHER;
                case TWILIGHT -> BandLaneAssigner.TWILIGHT;
                case STARLIGHT -> BandLaneAssigner.STARLIGHT;
                case OTHERSIDE -> BandLaneAssigner.OTHERSIDE;
                case VOIDSCAPE -> BandLaneAssigner.VOIDSCAPE;
                case MOD -> BandLaneAssigner.MOD;
            };
        }
        return kinds;
    }

    private static Lane[] classify(List<ChunkGenerator> delegates) {
        Lane[] lanes = new Lane[delegates.size()];
        for (int i = 0; i < delegates.size(); i++) {
            lanes[i] = laneOf(delegates.get(i));
        }
        return lanes;
    }

    private static Lane laneOf(ChunkGenerator delegate) {
        return switch (laneName(delegate)) {
            case "surface" -> Lane.SURFACE;
            case "underground" -> Lane.UNDERGROUND;
            case "nether" -> Lane.NETHER;
            case "end" -> Lane.END;
            case "aether" -> Lane.AETHER;
            case "twilight" -> Lane.TWILIGHT;
            case "starlight" -> Lane.STARLIGHT;
            case "deeperdarker" -> Lane.OTHERSIDE;
            case "voidscape" -> Lane.VOIDSCAPE;
            default -> Lane.MOD;
        };
    }

    private static ResourceLocation noiseSettings(ChunkGenerator delegate) {
        delegate = unwrap(delegate);
        if (!(delegate instanceof NoiseBasedChunkGenerator noise)) {
            return null;
        }
        return noise.generatorSettings().unwrapKey().map(key -> key.location()).orElse(null);
    }
}
