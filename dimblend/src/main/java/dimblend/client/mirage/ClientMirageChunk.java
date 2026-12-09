package dimblend.client.mirage;

import com.mojang.logging.LogUtils;
import dimblend.mirage.MirageChunkKey;
import dimblend.mirage.MirageChunkPayload;
import dimblend.mirage.MirageSectionCodec;
import java.util.Arrays;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.slf4j.Logger;

/** Decoded column data plus its render-thread mesh and scheduling state. */
public final class ClientMirageChunk {
    static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final Logger LOGGER = LogUtils.getLogger();

    private final MirageChunkKey key;
    private final int minSectionY;
    private final int sectionCount;
    private final BlockState[][] palettes;
    private final short[][] indices;
    private final byte[][] emissive;
    private final short[] heightmap;
    private final int[] bakeOrder;
    private final Holder<Biome>[] biomePalette;
    private final short[] biomeIndices;

    private final MirageBakeQueue.Revision revision = new MirageBakeQueue.Revision();
    private volatile boolean released;
    private MirageSectionMesh mesh;
    private byte[][] bakedLight;

    @SuppressWarnings("unchecked")
    private ClientMirageChunk(MirageChunkPayload payload, MirageSectionCodec.ChunkData data,
                              Registry<Biome> biomes) {
        this.key = payload.key();
        this.minSectionY = data.minSectionY();
        this.sectionCount = data.sectionCount();
        this.palettes = new BlockState[this.sectionCount][];
        this.indices = new short[this.sectionCount][];
        this.emissive = new byte[this.sectionCount][];
        this.biomeIndices = data.biomeIndices();
        this.biomePalette = (Holder<Biome>[]) new Holder<?>[data.biomePalette().length];
        for (int i = 0; i < this.biomePalette.length; i++) {
            this.biomePalette[i] = biomes.getHolder(data.biomePalette()[i]).orElse(null);
        }
        this.heightmap = new short[MirageSectionCodec.HEIGHTMAP_ENTRIES];
        if (payload.heightmap().length == this.heightmap.length) {
            System.arraycopy(payload.heightmap(), 0, this.heightmap, 0, this.heightmap.length);
        } else {
            Arrays.fill(this.heightmap, (short) getMinBuildHeight());
        }
        for (MirageSectionCodec.Section section : data.sections()) {
            int index = section.sectionIndex();
            BlockState[] palette = new BlockState[section.palette().length];
            for (int i = 0; i < palette.length; i++) {
                BlockState state = Block.BLOCK_STATE_REGISTRY.byId(section.palette()[i]);
                palette[i] = state == null ? AIR : state;
            }
            this.palettes[index] = palette;
            this.indices[index] = section.indices();
        }
        // Match the old ascending section draw order within each column, including translucent quads.
        this.bakeOrder = java.util.stream.IntStream.range(0, this.sectionCount)
                .filter(index -> this.palettes[index] != null).toArray();
        readEmissive(payload.emissive());
    }

    /** Runs on the decoder using the level's frozen biome registry. */
    @Nullable
    static ClientMirageChunk decode(MirageChunkPayload payload, Registry<Biome> biomes) {
        try {
            return new ClientMirageChunk(payload, MirageSectionCodec.decodeRaw(payload.sections()), biomes);
        } catch (RuntimeException malformed) {
            LOGGER.warn("[bandrift] dropping malformed mirage chunk {}: {}",
                    payload.key(), malformed.getMessage());
            return null;
        }
    }

    private void readEmissive(int[] packedLights) {
        for (int packed : packedLights) {
            int localY = (packed >>> 12) & 0xFFFF;
            int sectionIndex = localY >> 4;
            int light = packed & 15;
            if (light == 0 || sectionIndex >= this.sectionCount) continue;
            byte[] section = this.emissive[sectionIndex];
            if (section == null) {
                section = new byte[MirageSectionLight.SECTION_BLOCKS];
                this.emissive[sectionIndex] = section;
            }
            section[MirageSectionLight.index((packed >>> 8) & 15, localY & 15, (packed >>> 4) & 15)] =
                    (byte) light;
        }
    }

    public MirageChunkKey key() { return this.key; }
    public int getHeight() { return this.sectionCount << 4; }
    public int getMinBuildHeight() { return this.minSectionY << 4; }
    int maxY() { return getMinBuildHeight() + getHeight(); }
    public int chunkX() { return this.key.chunkX(); }
    public int chunkZ() { return this.key.chunkZ(); }
    public int sectionCount() { return this.sectionCount; }
    public boolean isReleased() { return this.released; }
    int[] bakeOrder() { return this.bakeOrder; }

    boolean containsY(int y) { return getMinBuildHeight() <= y && y < maxY(); }
    int sectionIndex(int y) { return (y >> 4) - this.minSectionY; }

    BlockState localState(int x, int y, int z) {
        if (!containsY(y)) return AIR;
        int section = sectionIndex(y);
        BlockState[] palette = this.palettes[section];
        if (palette == null) return AIR;
        int index = this.indices[section][MirageSectionLight.index(x & 15, y & 15, z & 15)];
        return index >= 0 && index < palette.length ? palette[index] : AIR;
    }

    int surface(int x, int z) {
        return this.heightmap[((z & 15) << 4) | (x & 15)];
    }

    int emissiveAt(int x, int y, int z) {
        if (!containsY(y)) return 0;
        byte[] section = this.emissive[sectionIndex(y)];
        return section == null ? 0 : section[MirageSectionLight.index(x & 15, y & 15, z & 15)] & 15;
    }

    public boolean hasBiomes() {
        return this.biomePalette.length > 0
                && this.biomeIndices.length == this.sectionCount * MirageSectionCodec.BIOME_CELLS_PER_SECTION;
    }

    @Nullable
    Holder<Biome> localBiome(int qx, int qy, int qz) {
        int section = (qy >> 2) - this.minSectionY;
        if (!hasBiomes() || section < 0 || section >= this.sectionCount) return null;
        int cell = (section << 6) | ((qy & 3) << 4) | ((qz & 3) << 2) | (qx & 3);
        int index = this.biomeIndices[cell];
        return index >= 0 && index < this.biomePalette.length ? this.biomePalette[index] : null;
    }

    // The methods below are render-thread-only. Workers receive immutable column inputs and light
    // arrays captured at submission; they don't read the currently installed mesh or light.
    MirageBakeQueue.Revision revision() { return this.revision; }

    boolean ready() {
        return !this.released && (this.bakeOrder.length == 0 || this.mesh != null);
    }

    @Nullable
    MirageSectionMesh mesh() { return this.mesh; }

    @Nullable
    byte[][] bakedLight() { return this.bakedLight; }

    void install(MirageSectionMesh replacement, byte[][] light, Consumer<MirageSectionMesh> dispose) {
        if (this.mesh != null) dispose.accept(this.mesh);
        this.mesh = replacement;
        this.bakedLight = light;
    }

    void release(Consumer<MirageSectionMesh> dispose) {
        this.released = true;
        if (this.mesh != null) dispose.accept(this.mesh);
        this.mesh = null;
        this.bakedLight = null;
    }
}
