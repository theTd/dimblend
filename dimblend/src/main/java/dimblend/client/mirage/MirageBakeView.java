package dimblend.client.mirage;

import dimblend.mirage.MirageChunkKey;
import java.util.function.BiFunction;
import javax.annotation.Nullable;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.lighting.LevelLightEngine;

/** A worker-owned view of immutable mirage data and copied real terrain at the seam. */
final class MirageBakeView implements BlockAndTintGetter, MirageSectionLight.Sampler {
    private final ClientMirageChunk column;
    private final ClientMirageChunk[] neighbors = new ClientMirageChunk[9];
    private final byte[][][] neighborLight = new byte[9][][];
    private final RealColumn[] real = new RealColumn[9];
    private final Holder<Biome> fallbackBiome;
    private final BiomeManager biomeManager;
    private final float[] shades = new float[6];
    private final float flatShade;
    private final int blendRadius;
    private final boolean hasSkyLight;

    private final BlockPos.MutableBlockPos scratch = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos tintSample = new BlockPos.MutableBlockPos();
    private final byte[][] light;
    private MirageSectionLight.Scratch lightScratch;

    /** Capture on the render thread. No level, real chunk or cache-map references escape it. */
    MirageBakeView(ClientMirageChunk column, ClientLevel level, int blendRadius,
                   BiFunction<Integer, Integer, ClientMirageChunk> lookup) {
        this.column = column;
        this.blendRadius = blendRadius;
        this.light = new byte[column.sectionCount()][];
        this.biomeManager = level.getBiomeManager().withDifferentSource(this::noiseBiome);
        this.fallbackBiome = level.getUncachedNoiseBiome(0, 0, 0);
        this.hasSkyLight = level.dimensionType().hasSkyLight();
        this.flatShade = level.getShade(Direction.UP, false);
        for (Direction direction : Direction.values()) {
            this.shades[direction.ordinal()] = level.getShade(direction, true);
        }

        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                int index = (dz + 1) * 3 + dx + 1;
                int cx = column.chunkX() + dx;
                int cz = column.chunkZ() + dz;
                ClientMirageChunk sibling = null;
                if (index == 4) {
                    sibling = column;
                } else if (dx == 0 || dz == 0) {
                    sibling = lookup.apply(cx, cz);
                    if (sibling != null) this.neighborLight[index] = sibling.bakedLight();
                }
                this.neighbors[index] = sibling;

                boolean ownBand = realSide(cx << 2);
                boolean copyBlocks = sibling == null && ownBand;
                boolean copyBiomes = !column.hasBiomes() || (sibling != null
                        ? !sibling.hasBiomes() || index == 4 : ownBand);
                if (sibling == null || copyBiomes) {
                    this.real[index] = new RealColumn(level, cx, cz, copyBlocks, copyBiomes, sibling == null);
                }
            }
        }
    }

    void prepareLight(MirageSectionLight.Scratch scratch) {
        this.lightScratch = scratch;
    }

    byte[][] bakedLight() {
        return this.light;
    }

    void ensureLight(int sectionIndex) {
        if (this.light[sectionIndex] == null) {
            this.light[sectionIndex] = this.lightScratch.compute(this.column.chunkX() << 4,
                    getMinBuildHeight() + (sectionIndex << 4), this.column.chunkZ() << 4, this);
        }
    }

    private int indexOf(int chunkX, int chunkZ) {
        int dx = chunkX - this.column.chunkX();
        int dz = chunkZ - this.column.chunkZ();
        return Math.abs(dx) <= 1 && Math.abs(dz) <= 1 ? (dz + 1) * 3 + dx + 1 : -1;
    }

    private boolean realSide(int qx) {
        MirageChunkKey key = this.column.key();
        return MirageBiomeLookup.isRealSide(key.side(), key.slabX(), qx);
    }

    private BlockState stateAt(int x, int y, int z) {
        if (!this.column.containsY(y)) return ClientMirageChunk.AIR;
        int index = indexOf(x >> 4, z >> 4);
        ClientMirageChunk sibling = index < 0 ? null : this.neighbors[index];
        if (sibling != null) return sibling.localState(x, y, z);
        if (realSide(x >> 2)) {
            RealColumn input = index < 0 ? null : this.real[index];
            return input == null ? ClientMirageChunk.AIR : input.stateAt(x, y, z);
        }
        return this.column.localState(MirageBiomeLookup.clampBlock(x, this.column.chunkX()), y,
                MirageBiomeLookup.clampBlock(z, this.column.chunkZ()));
    }

    @Override
    public int lightBlock(int x, int y, int z) {
        BlockState state = stateAt(x, y, z);
        if (state.isAir()) return 0;
        this.scratch.set(x, y, z);
        return state.isSolidRender(this, this.scratch) ? 15
                : Math.clamp(state.getLightBlock(this, this.scratch), 0, 15);
    }

    private int peekLight(ClientMirageChunk input, int index, int x, int y, int z) {
        if (!input.containsY(y)) return -1;
        byte[][] sections = index == 4 ? this.light : this.neighborLight[index];
        byte[] packed = sections == null ? null : sections[input.sectionIndex(y)];
        return packed == null ? -1 : packed[MirageSectionLight.index(x & 15, y & 15, z & 15)] & 255;
    }

    private int realLight(int index, int x, int y, int z) {
        RealColumn input = index < 0 ? null : this.real[index];
        if (input == null) return this.hasSkyLight ? 0xF0 : 0;
        return input.packedLight(x, y, z, this.hasSkyLight);
    }

    @Override
    public int skySeed(int x, int y, int z) {
        if (!this.column.containsY(y)) return y >= this.column.maxY() ? 15 : 0;
        int index = indexOf(x >> 4, z >> 4);
        ClientMirageChunk sibling = index < 0 ? null : this.neighbors[index];
        if (sibling == null) return realLight(index, x, y, z) >> 4;
        if (!sibling.containsY(y)) return y >= sibling.maxY() ? 15 : 0;
        int packed = peekLight(sibling, index, x, y, z);
        return packed >= 0 ? packed >> 4 : y >= sibling.surface(x, z) ? 15 : 0;
    }

    @Override
    public int emission(int x, int y, int z) {
        if (!this.column.containsY(y)) return 0;
        int index = indexOf(x >> 4, z >> 4);
        ClientMirageChunk sibling = index < 0 ? null : this.neighbors[index];
        if (sibling == null) return realLight(index, x, y, z) & 15;
        if (!sibling.containsY(y)) return 0;
        int packed = peekLight(sibling, index, x, y, z);
        return packed >= 0 ? packed & 15
                : Math.max(sibling.emissiveAt(x, y, z), sibling.localState(x, y, z).getLightEmission());
    }

    private int directSkyLight(int x, int y, int z) {
        int index = indexOf(x >> 4, z >> 4);
        ClientMirageChunk sibling = index < 0 ? null : this.neighbors[index];
        if (sibling == null) return realLight(index, x, y, z) >> 4;
        if (!sibling.containsY(y)) return y >= sibling.maxY() ? 15 : 0;
        return Math.clamp(15 - (sibling.surface(x, z) - y), 0, 15);
    }

    private int packedLightAt(int x, int y, int z) {
        int index = indexOf(x >> 4, z >> 4);
        ClientMirageChunk sibling = index < 0 ? null : this.neighbors[index];
        if (sibling == null) return realLight(index, x, y, z);
        if (!sibling.containsY(y)) return y >= sibling.maxY() ? 0xF0 : 0;
        int packed = peekLight(sibling, index, x, y, z);
        if (packed >= 0) return packed;
        int sky = directSkyLight(x, y, z);
        if (sky < 14) {
            sky = Math.max(sky, directSkyLight(x + 1, y, z) - 1);
            sky = Math.max(sky, directSkyLight(x - 1, y, z) - 1);
            sky = Math.max(sky, directSkyLight(x, y, z + 1) - 1);
            sky = Math.max(sky, directSkyLight(x, y, z - 1) - 1);
        }
        return (sky << 4) | sibling.emissiveAt(x, y, z);
    }

    private int brightness(int x, int y, int z, int shift) {
        int best = (packedLightAt(x, y, z) >> shift) & 15;
        if (best > 0 || lightBlock(x, y, z) < 15) return best;
        for (int axis = 0; axis < 3; axis++) {
            for (int sign = -1; sign <= 1; sign += 2) {
                int packed = packedLightAt(x + (axis == 0 ? sign : 0),
                        y + (axis == 1 ? sign : 0), z + (axis == 2 ? sign : 0));
                best = Math.max(best, (packed >> shift) & 15);
            }
        }
        return best;
    }

    @Override
    public BlockState getBlockState(BlockPos pos) {
        return stateAt(pos.getX(), pos.getY(), pos.getZ());
    }

    @Override
    public net.minecraft.world.level.material.FluidState getFluidState(BlockPos pos) {
        return getBlockState(pos).getFluidState();
    }

    @Nullable
    @Override
    public BlockEntity getBlockEntity(BlockPos pos) { return null; }

    @Nullable
    @Override
    public LevelLightEngine getLightEngine() { return null; }

    @Override
    public int getHeight() { return this.column.getHeight(); }

    @Override
    public int getMinBuildHeight() { return this.column.getMinBuildHeight(); }

    @Override
    public float getShade(Direction direction, boolean shaded) {
        return shaded ? this.shades[direction.ordinal()] : this.flatShade;
    }

    @Override
    public int getBrightness(LightLayer layer, BlockPos pos) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if (indexOf(x >> 4, z >> 4) == 4 && this.column.containsY(y)) {
            ensureLight(this.column.sectionIndex(y));
        }
        return brightness(x, y, z, layer == LightLayer.SKY ? 4 : 0);
    }

    @Override
    public int getRawBrightness(BlockPos pos, int amount) {
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        return Math.max(brightness(x, y, z, 4) - amount, brightness(x, y, z, 0));
    }

    private Holder<Biome> noiseBiome(int qx, int qy, int qz) {
        if (!this.column.hasBiomes()) return realBiome(qx, qy, qz);
        int index = indexOf(qx >> 2, qz >> 2);
        ClientMirageChunk sibling = index < 0 ? null : this.neighbors[index];
        if (sibling != null && sibling.hasBiomes()) {
            Holder<Biome> local = sibling.localBiome(qx, qy, qz);
            if (local != null) return local;
            return clampedBiome(sibling, qx, qy, qz);
        }
        if (realSide(qx)) return realBiome(qx, qy, qz);
        return clampedBiome(this.column, qx, qy, qz);
    }

    private Holder<Biome> clampedBiome(ClientMirageChunk input, int qx, int qy, int qz) {
        int x = MirageBiomeLookup.clampQx(qx, input.chunkX());
        int y = MirageBiomeLookup.clampQy(qy, input.getMinBuildHeight() >> 4, input.sectionCount());
        int z = MirageBiomeLookup.clampQz(qz, input.chunkZ());
        Holder<Biome> local = input.localBiome(x, y, z);
        return local != null ? local : realBiome(x, y, z);
    }

    private Holder<Biome> realBiome(int qx, int qy, int qz) {
        int index = indexOf(qx >> 2, qz >> 2);
        RealColumn input = index < 0 ? null : this.real[index];
        return input == null ? this.fallbackBiome : input.biomeAt(qx, qy, qz, this.fallbackBiome);
    }

    @Override
    public int getBlockTint(BlockPos pos, ColorResolver resolver) {
        int radius = this.blendRadius;
        if (radius == 0) {
            return resolver.getColor(this.biomeManager.getBiome(pos).value(), pos.getX(), pos.getZ());
        }
        int samples = (radius * 2 + 1) * (radius * 2 + 1);
        int red = 0, green = 0, blue = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                BlockPos sample = this.tintSample.set(pos.getX() + dx, pos.getY(), pos.getZ() + dz);
                int color = resolver.getColor(this.biomeManager.getBiome(sample).value(), sample.getX(), sample.getZ());
                red += (color >> 16) & 255;
                green += (color >> 8) & 255;
                blue += color & 255;
            }
        }
        return (red / samples) << 16 | (green / samples) << 8 | blue / samples;
    }

    private static final class RealColumn {
        private final int minSection;
        private final int minLightSection;
        private final PalettedContainer<BlockState>[] blocks;
        private final Holder<Biome>[] biomes;
        private final DataLayer[] sky;
        private final DataLayer[] blockLight;
        private final boolean[] skyFromAbove;

        @SuppressWarnings("unchecked")
        RealColumn(ClientLevel level, int cx, int cz, boolean copyBlocks, boolean copyBiomes, boolean copyLight) {
            this.minSection = level.getMinSection();
            LevelChunk chunk = (copyBlocks || copyBiomes) ? level.getChunkSource().getChunkNow(cx, cz) : null;
            int sections = chunk == null ? 0 : chunk.getSectionsCount();
            this.blocks = (PalettedContainer<BlockState>[]) new PalettedContainer<?>[copyBlocks ? sections : 0];
            this.biomes = (Holder<Biome>[]) new Holder<?>[copyBiomes ? sections * 64 : 0];
            for (int i = 0; i < sections; i++) {
                var section = chunk.getSection(i);
                if (copyBlocks && !section.hasOnlyAir()) this.blocks[i] = section.getStates().copy();
                if (copyBiomes) {
                    for (int cell = 0; cell < 64; cell++) {
                        this.biomes[(i << 6) | cell] = section.getNoiseBiome(cell & 3, cell >> 4, (cell >> 2) & 3);
                    }
                }
            }

            LevelLightEngine engine = level.getLightEngine();
            this.minLightSection = engine.getMinLightSection();
            int lightSections = copyLight ? engine.getLightSectionCount() : 0;
            this.sky = new DataLayer[lightSections];
            this.blockLight = new DataLayer[lightSections];
            this.skyFromAbove = new boolean[lightSections];
            var skyListener = engine.getLayerListener(LightLayer.SKY);
            var blockListener = engine.getLayerListener(LightLayer.BLOCK);
            DataLayer higherSky = null;
            for (int i = lightSections - 1; i >= 0; i--) {
                SectionPos section = SectionPos.of(cx, this.minLightSection + i, cz);
                DataLayer block = blockListener.getDataLayerData(section);
                if (block != null) this.blockLight[i] = block.copy();
                DataLayer skyLayer = skyListener.getDataLayerData(section);
                // Vanilla sky storage uses the bottom row of the next layer when a layer is absent.
                this.skyFromAbove[i] = skyLayer == null;
                if (skyLayer != null) higherSky = skyLayer.copy();
                this.sky[i] = higherSky;
            }
        }

        BlockState stateAt(int x, int y, int z) {
            int index = (y >> 4) - this.minSection;
            if (index < 0 || index >= this.blocks.length || this.blocks[index] == null) {
                return ClientMirageChunk.AIR;
            }
            return this.blocks[index].get(x & 15, y & 15, z & 15);
        }

        Holder<Biome> biomeAt(int qx, int qy, int qz, Holder<Biome> fallback) {
            if (this.biomes.length == 0) return fallback;
            int index = Math.clamp((qy >> 2) - this.minSection, 0, (this.biomes.length >> 6) - 1);
            int localY = Math.clamp(qy - ((index + this.minSection) << 2), 0, 3);
            return this.biomes[(index << 6) | (localY << 4) | ((qz & 3) << 2) | (qx & 3)];
        }

        int packedLight(int x, int y, int z, boolean hasSkyLight) {
            int index = (y >> 4) - this.minLightSection;
            int skyValue = hasSkyLight ? 15 : 0;
            int blockValue = 0;
            if (index >= 0 && index < this.sky.length && this.blockLight[index] != null) {
                blockValue = this.blockLight[index].get(x & 15, y & 15, z & 15);
            }
            if (this.sky.length > 0 && index < this.sky.length) {
                int skyIndex = Math.max(0, index);
                DataLayer skyLayer = this.sky[skyIndex];
                if (skyLayer != null) {
                    int localY = index < 0 || this.skyFromAbove[skyIndex] ? 0 : y & 15;
                    skyValue = skyLayer.get(x & 15, localY, z & 15);
                }
            }
            return (skyValue << 4) | blockValue;
        }
    }
}
