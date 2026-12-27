package dimblend.worldgen;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.QuartPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.GenerationStep.Carving;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.ProtoChunkTicks;
import dimblend.DimBlendRegistries;
import dimblend.mixin.ProtoChunkTicksAccessor;

public final class SlicedOverworldChunkGenerator extends ChunkGenerator {
    /**
     * Surface-lane panshi plug: at or below this target Y every stone/deepslate block
     * becomes {@code dimblend:panshi}. Above it the conversion fades out linearly over
     * {@link #SURFACE_PANSHI_BELOW_Y}+1 .. {@link #SURFACE_PANSHI_FADE_TOP}-1, like the
     * vanilla deepslate vertical gradient; at or above the fade top it is plain stone again.
     * Air, fluids, bedrock, ores and structures are preserved so caves stay walkable.
     */
    static final int SURFACE_PANSHI_BELOW_Y = 32;
    /** Exclusive top of the four-layer panshi → stone fade band: y=33..35 are graded, y≥36 is stone. */
    static final int SURFACE_PANSHI_FADE_TOP = 36;
    /** SplitMix64 salt mixed into {@link Mth#getSeed(int, int, int)} for the fade roll. */
    private static final long SURFACE_PANSHI_FADE_SALT = 0x9E3779B97F4A7C15L;

    /**
     * Underground-lane ceiling treatment: the top seal ({@code sealY = 96}) is 100% panshi (never
     * bedrock, never air), and the solid blocks below it fade into panshi over this many layers,
     * mimicking vanilla's nether-roof bedrock scatter: {@code sealY-1 = 80%}, {@code sealY-2 = 60%},
     * {@code sealY-3 = 40%}, {@code sealY-4 = 20%}, below that 0%. The bottom seal ({@code y = -1})
     * stays bedrock.
     */
    static final int UNDERGROUND_CEILING_PANSHI_DEPTH = 5;
    /** SplitMix64 salt for the underground ceiling scatter; never shared with the surface fade. */
    private static final long UNDERGROUND_CEILING_PANSHI_SALT = 0xD1B54A32D192ED03L;
    public static final MapCodec<SlicedOverworldChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            ChunkGenerator.CODEC.fieldOf("inner").forGetter(generator -> generator.inner),
            OverworldSlice.CODEC.fieldOf("slice").forGetter(generator -> generator.slice)
    ).apply(instance, SlicedOverworldChunkGenerator::parse));

    private final ChunkGenerator inner;
    private final OverworldSlice slice;

    /** JSON entry point. The underground slice keeps the delegate's own biome source untouched. */
    public static SlicedOverworldChunkGenerator parse(ChunkGenerator inner, OverworldSlice slice) {
        return new SlicedOverworldChunkGenerator(inner, slice);
    }

    private SlicedOverworldChunkGenerator(ChunkGenerator inner, OverworldSlice slice) {
        super(slice.yOffset() == 0 ? inner.getBiomeSource() : new SlicedOverworldBiomeSource(inner.getBiomeSource(), slice));
        this.inner = inner;
        this.slice = slice;
    }

    public ChunkGenerator inner() {
        return this.inner;
    }

    public OverworldSlice slice() {
        return this.slice;
    }

    /**
     * Whether the surface lane places panshi at the given world coordinate.
     *
     * <p>Pure function of the coordinate: {@code y ≤ 32} is always panshi, {@code y ≥ 36} is
     * always stone, and {@code y = 33..35} convert with probability
     * {@code (36 − y) / 4} (0.75 / 0.50 / 0.25). All three generation call sites (plug,
     * seal and base column) share this predicate so blocks and heightmaps can never disagree.
     * It deliberately has no {@code RandomState} dependency: the decoration-time seal cannot
     * reach one, and a call-order independent roll keeps results identical across threads,
     * reloads and chunk order.
     */
    static boolean isSurfacePanshiAt(int x, int y, int z) {
        if (y <= SURFACE_PANSHI_BELOW_Y) {
            return true;
        }
        if (y >= SURFACE_PANSHI_FADE_TOP) {
            return false;
        }
        double chance = (SURFACE_PANSHI_FADE_TOP - y) / (double) (SURFACE_PANSHI_FADE_TOP - SURFACE_PANSHI_BELOW_Y);
        return surfacePanshiRoll(x, y, z) < chance;
    }

    private static double surfacePanshiRoll(int x, int y, int z) {
        return splitMix64Roll(Mth.getSeed(x, y, z), SURFACE_PANSHI_FADE_SALT);
    }

    /**
     * Chance that a block at {@code y} in the underground ceiling band becomes panshi:
     * {@code 1.0} at {@code sealY}, then {@code 0.8 / 0.6 / 0.4 / 0.2} at {@code sealY-1..sealY-4},
     * and {@code 0.0} for every other Y (vanilla nether-roof style five-layer downward fade).
     */
    static double undergroundCeilingPanshiChance(int y, int sealY) {
        int depthBelowSeal = sealY - y;
        if (depthBelowSeal < 0 || depthBelowSeal >= UNDERGROUND_CEILING_PANSHI_DEPTH) {
            return 0.0;
        }
        return (UNDERGROUND_CEILING_PANSHI_DEPTH - depthBelowSeal) / (double) UNDERGROUND_CEILING_PANSHI_DEPTH;
    }

    /**
     * Pure coordinate predicate for the underground ceiling scatter. {@code sealY} is always panshi
     * (chance 1.0), the four layers below roll a deterministic SplitMix64 hash of {@code (x, y, z)}
     * with a dedicated salt, and everything else is false. No {@code RandomState}, no shared random
     * and no call-order dependence: blocks, the base column and every re-seal agree.
     */
    static boolean isUndergroundCeilingPanshiAt(int x, int y, int z, int sealY) {
        double chance = undergroundCeilingPanshiChance(y, sealY);
        if (chance >= 1.0) {
            return true;
        }
        if (chance <= 0.0) {
            return false;
        }
        return splitMix64Roll(Mth.getSeed(x, y, z), UNDERGROUND_CEILING_PANSHI_SALT) < chance;
    }

    /**
     * 地下顶棚散落（y=92..95）的替换资格：非空气、非流体、没有方块实体、且能遮挡（实心）。
     * 矿道里的火把、铁轨、蜘蛛网等非遮挡方块，以及箱子、刷怪笼等方块实体一律保留。
     */
    static boolean isUndergroundCeilingScatterEligible(BlockState current) {
        return !current.isAir()
                && current.getFluidState().isEmpty()
                && !current.hasBlockEntity()
                && current.canOcclude();
    }

    /**
     * 地下顶棚散落带（sealY 下方 1..4 层，即 y=92..95）内的某个坐标是否把 {@code current} 换成磐石：
     * 先卡带，再判替换资格（实心、非流体、无方块实体），最后过纯坐标哈希。
     */
    static boolean isUndergroundCeilingPanshiReplacement(int x, int y, int z, int sealY, BlockState current) {
        return y < sealY
                && y > sealY - UNDERGROUND_CEILING_PANSHI_DEPTH
                && isUndergroundCeilingScatterEligible(current)
                && isUndergroundCeilingPanshiAt(x, y, z, sealY);
    }

    /** SplitMix64 finalizer turning a position seed and a salt into a uniform roll in {@code [0, 1)}. */
    private static double splitMix64Roll(long seed, long salt) {
        long bits = seed ^ salt;
        bits ^= bits >>> 30;
        bits *= 0xbf58476d1ce4e5b9L;
        bits ^= bits >>> 27;
        bits *= 0x94d049bb133111ebL;
        bits ^= bits >>> 31;
        return (bits >>> 11) * 0x1.0p-53;
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    @Override
    public void createStructures(
            RegistryAccess access,
            ChunkGeneratorStructureState state,
            StructureManager structures,
            ChunkAccess chunk,
            StructureTemplateManager templates
    ) {
        this.inner.createStructures(access, state, structures, chunk, templates);
    }

    @Override
    public void createReferences(WorldGenLevel level, StructureManager structures, ChunkAccess chunk) {
        this.inner.createReferences(level, structures, chunk);
    }

    @Override
    public CompletableFuture<ChunkAccess> createBiomes(
            RandomState randomState,
            Blender blender,
            StructureManager structureManager,
            ChunkAccess chunk
    ) {
        return this.inner.createBiomes(randomState, blender, structureManager, chunk);
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(
            Blender blender,
            RandomState randomState,
            StructureManager structureManager,
            ChunkAccess chunk
    ) {
        return this.inner.fillFromNoise(blender, randomState, structureManager, chunk);
    }

    @Override
    public void buildSurface(WorldGenRegion level, StructureManager structureManager, RandomState randomState, ChunkAccess chunk) {
        this.inner.buildSurface(level, structureManager, randomState, chunk);
    }

    @Override
    public void applyCarvers(
            WorldGenRegion level,
            long seed,
            RandomState randomState,
            BiomeManager biomeManager,
            StructureManager structureManager,
            ChunkAccess chunk,
            Carving step
    ) {
        this.inner.applyCarvers(level, seed, randomState, biomeManager, structureManager, chunk, step);
        if (this.slice == OverworldSlice.SURFACE) {
            // 磐石塞子落在 carvers 末尾（2026-12-12 改）。原来放在 applyBiomeDecoration 的装饰前：
            // 那只保护了「本区块自己的装饰」，邻居区块的天然安山岩/闪长岩/花岗岩矿脉是在邻居的
            // FEATURES 阶段写进本区块的，那时本区块的装饰前塞子早已跑完，y<32 的表面格被这些
            // 天然岩脉占了。
            //
            // CARVERS 是「所有邻居都已完成」的最后一个全局阶段：Vanilla 的 ChunkStatus 依赖里
            // FEATURES 只要求 8 邻域 CARVERS（ChunkStatusTasks#generateCarvers 每区块跑一次），
            // 所以任何区块进入 FEATURES 之前，本区块（以及它的所有邻居）都已经跑完这里；
            // 而本区块在 CARVERS 之后再没有任何阶段会写 y<32 的天然岩脉。
            this.plugSurfaceSlice(chunk);
        }
    }

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        if (this.slice == OverworldSlice.SURFACE) {
            // 磐石已在 applyCarvers 末尾塞好，装饰阶段只保留收尾安全网：结构/其它 feature 在
            // y<32 留下的生石头照样收成磐石。seal 只认 STONE/DEEPSLATE——矿脉换出来的安山岩
            // 与天然安山岩都必须留着。
            this.inner.applyBiomeDecoration(level, chunk, structures);
            this.sealSlice(chunk);
            this.reprimeHeightmaps(chunk);
            return;
        }
        UndergroundTrees.decorate(level, () -> this.inner.applyBiomeDecoration(level, chunk, structures));
        this.relocateSlice(level, chunk);
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion level) {
        if (this.slice == OverworldSlice.SURFACE) {
            this.inner.spawnOriginalMobs(level);
        }
    }

    @Override
    public int getMinY() {
        return this.inner.getMinY();
    }

    @Override
    public int getGenDepth() {
        return this.inner.getGenDepth();
    }

    @Override
    public int getSeaLevel() {
        return this.inner.getSeaLevel();
    }

    @Override
    public int getBaseHeight(int x, int z, Types type, LevelHeightAccessor height, RandomState randomState) {
        if (this.slice != OverworldSlice.SURFACE) {
            return this.columnBaseHeight(x, z, type, height, randomState);
        }
        int minY = height.getMinBuildHeight();
        int targetMin = this.slice.targetMinY();
        int targetMaxExclusive = this.slice.targetMaxExclusiveY();
        int mapped = this.inner.getBaseHeight(x, z, type, height, randomState);
        if (mapped > targetMaxExclusive) {
            mapped = targetMaxExclusive;
        }
        if (mapped < targetMin) {
            int sealY = this.slice.sealY();
            if (type.isOpaque().test(Blocks.BEDROCK.defaultBlockState()) && sealY >= minY) {
                return sealY + 1;
            }
            return minY;
        }
        return mapped;
    }

    private int columnBaseHeight(int x, int z, Types type, LevelHeightAccessor height, RandomState randomState) {
        NoiseColumn column = this.getBaseColumn(x, z, height, randomState);
        int minY = height.getMinBuildHeight();
        int maxY = height.getMaxBuildHeight() - 1;
        for (int y = maxY; y >= minY; y--) {
            BlockState state = column.getBlock(y);
            if (type.isOpaque().test(state)) {
                return y + 1;
            }
        }
        return minY;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor height, RandomState randomState) {
        NoiseColumn source = this.inner.getBaseColumn(x, z, height, randomState);
        int minY = height.getMinBuildHeight();
        int depth = height.getHeight();
        BlockState[] states = new BlockState[depth];
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState bedrock = Blocks.BEDROCK.defaultBlockState();
        for (int i = 0; i < depth; i++) {
            int targetY = minY + i;
            int sourceY = this.slice.toSourceY(targetY);
            BlockState state = this.slice.containsSourceY(sourceY) ? source.getBlock(sourceY) : air;
            states[i] = this.sealedState(x, targetY, z, state, bedrock, air);
        }
        return new NoiseColumn(minY, states);
    }

    @Override
    public void addDebugScreenInfo(List<String> info, RandomState randomState, BlockPos pos) {
        info.add("dimblend overworld slice=" + this.slice.serializedName() + " offset=" + this.slice.yOffset());
        this.inner.addDebugScreenInfo(info, randomState, pos.offset(0, -this.slice.yOffset(), 0));
    }

    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> lookup, RandomState randomState, long seed) {
        return this.inner.createState(lookup, randomState, seed);
    }

    private void relocateSlice(WorldGenLevel level, ChunkAccess chunk) {
        if (this.slice.yOffset() == 0) {
            this.sealSlice(chunk);
            this.reprimeHeightmaps(chunk);
            return;
        }
        int sourceMin = Math.max(this.slice.sourceMinY(), chunk.getMinBuildHeight());
        int sourceMaxExclusive = Math.min(this.slice.sourceMaxExclusiveY(), chunk.getMaxBuildHeight());
        if (sourceMin >= sourceMaxExclusive) {
            this.sealSlice(chunk);
            return;
        }
        int depth = sourceMaxExclusive - sourceMin;
        BlockState[][][] blocks = new BlockState[16][16][depth];
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                for (int dy = 0; dy < depth; dy++) {
                    int sourceY = sourceMin + dy;
                    blocks[lx][lz][dy] = chunk.getBlockState(cursor.set(minX + lx, sourceY, minZ + lz));
                }
            }
        }
        Holder<Biome>[][][] biomes = snapshotBiomes(chunk);
        HolderLookup.Provider provider = level.registryAccess();
        Set<BlockPos> bePositions = chunk.getBlockEntitiesPos();
        List<CompoundTag> beTags = new ArrayList<>();
        for (BlockPos pos : bePositions) {
            if (!this.slice.containsSourceY(pos.getY())) {
                continue;
            }
            CompoundTag tag = chunk.getBlockEntityNbtForSaving(pos, provider);
            if (tag != null) {
                beTags.add(tag);
            }
        }
        for (BlockPos pos : bePositions) {
            chunk.removeBlockEntity(pos);
        }
        if (chunk instanceof ProtoChunk protoChunk) {
            Iterator<CompoundTag> entityTags = protoChunk.getEntities().iterator();
            while (entityTags.hasNext()) {
                CompoundTag entityTag = entityTags.next();
                ListTag posTag = entityTag.getList("Pos", 6);
                if (posTag.size() == 3 && this.slice.containsSourceY(Mth.floor(posTag.getDouble(1)))) {
                    posTag.set(1, DoubleTag.valueOf(posTag.getDouble(1) + this.slice.yOffset()));
                } else {
                    entityTags.remove();
                }
            }
        }

        this.clearColumn(chunk, air());
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                for (int dy = 0; dy < depth; dy++) {
                    int targetY = this.slice.toTargetY(sourceMin + dy);
                    if (targetY < chunk.getMinBuildHeight() || targetY >= chunk.getMaxBuildHeight()) {
                        continue;
                    }
                    chunk.setBlockState(cursor.set(minX + lx, targetY, minZ + lz), blocks[lx][lz][dy], false);
                }
            }
        }
        for (CompoundTag tag : beTags) {
            int targetY = this.slice.toTargetY(tag.getInt("y"));
            if (targetY < chunk.getMinBuildHeight() || targetY >= chunk.getMaxBuildHeight()) {
                continue;
            }
            tag.putInt("y", targetY);
            chunk.setBlockEntityNbt(tag);
        }
        this.writeBiomes(chunk, biomes);
        this.shiftPostProcessing(chunk);
        this.shiftScheduledTicks(chunk);
        this.sealSlice(chunk);
        this.reprimeHeightmaps(chunk);
    }

    /**
     * Worldgen ticks (spring features schedule a fluid tick at the source Y) live in the proto
     * chunk's own tick containers; move them with the blocks so single-cell springs still start
     * flowing after relocation. See {@link SliceTickShift}.
     */
    private void shiftScheduledTicks(ChunkAccess chunk) {
        if (!(chunk instanceof ProtoChunk proto)) {
            return;
        }
        ProtoChunkTicksAccessor accessor = (ProtoChunkTicksAccessor) proto;
        int minY = chunk.getMinBuildHeight();
        int maxY = chunk.getMaxBuildHeight();
        accessor.dimblend$setBlockTicks(SliceTickShift.shifted(
                (ProtoChunkTicks<Block>) proto.getBlockTicks(), this.slice, minY, maxY));
        accessor.dimblend$setFluidTicks(SliceTickShift.shifted(
                (ProtoChunkTicks<Fluid>) proto.getFluidTicks(), this.slice, minY, maxY));
    }

    private Holder<Biome>[][][] snapshotBiomes(ChunkAccess chunk) {
        int quartX0 = QuartPos.fromBlock(chunk.getPos().getMinBlockX());
        int quartZ0 = QuartPos.fromBlock(chunk.getPos().getMinBlockZ());
        int minQuartY = QuartPos.fromBlock(chunk.getMinBuildHeight());
        int quartHeight = QuartPos.fromBlock(chunk.getHeight());
        Holder<Biome>[][][] biomes = new Holder[4][4][quartHeight];
        for (int qx = 0; qx < 4; qx++) {
            for (int qz = 0; qz < 4; qz++) {
                for (int qy = 0; qy < quartHeight; qy++) {
                    biomes[qx][qz][qy] = chunk.getNoiseBiome(quartX0 + qx, minQuartY + qy, quartZ0 + qz);
                }
            }
        }
        return biomes;
    }

    private void writeBiomes(ChunkAccess chunk, Holder<Biome>[][][] biomes) {
        int quartX0 = QuartPos.fromBlock(chunk.getPos().getMinBlockX());
        int quartZ0 = QuartPos.fromBlock(chunk.getPos().getMinBlockZ());
        int minQuartY = QuartPos.fromBlock(chunk.getMinBuildHeight());
        int quartHeight = biomes[0][0].length;
        int quartOffset = QuartPos.fromBlock(this.slice.yOffset());
        Holder<Biome> edge = biomes[0][0][0];
        LevelHeightAccessor height = chunk.getHeightAccessorForGeneration();
        for (int sectionY = height.getMinSection(); sectionY < height.getMaxSection(); sectionY++) {
            LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(sectionY));
            int sectionQuartY = QuartPos.fromSection(sectionY);
            section.fillBiomesFromNoise(
                    (qx, qy, qz, sampler) -> {
                        int sourceQuartY = qy - quartOffset;
                        int localY = sourceQuartY - minQuartY;
                        if (localY < 0 || localY >= quartHeight) {
                            return edge;
                        }
                        int localX = qx - quartX0;
                        int localZ = qz - quartZ0;
                        if (localX < 0 || localX >= 4 || localZ < 0 || localZ >= 4) {
                            return edge;
                        }
                        return biomes[localX][localZ][localY];
                    },
                    null,
                    quartX0,
                    sectionQuartY,
                    quartZ0
            );
        }
    }

    private void clearColumn(ChunkAccess chunk, BlockState air) {
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        int minY = chunk.getMinBuildHeight();
        int maxY = chunk.getMaxBuildHeight() - 1;
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                for (int y = minY; y <= maxY; y++) {
                    chunk.setBlockState(cursor.set(minX + lx, y, minZ + lz), air, false);
                }
            }
        }
    }

    /**
     * Surface-lane panshi plug. Every {@code STONE}/{@code DEEPSLATE} at or below
     * {@link #SURFACE_PANSHI_BELOW_Y}, plus the coordinate-hash fades in
     * {@code Y33..35} up to {@link #SURFACE_PANSHI_FADE_TOP}, becomes {@code dimblend:panshi}
     * at the end of {@code applyCarvers}, i.e. before any feature of any chunk can run.
     * Which cells convert is decided by {@link #isSurfacePanshiAt(int, int, int)}, the same
     * predicate the seal pass and base column use.
     *
     * <p>That is what lets {@link OrePileRules} tell the two kinds of igneous rock apart: mineral
     * piles (and the dirt / gravel / tuff blobs) get an extra panshi target and still place below
     * Y32, while natural {@code ore_andesite} / {@code ore_diorite} / {@code ore_granite} piles
     * never match panshi and simply fail there. Running it after carvers is what makes this
     * chunk-order independent: a neighbour's natural igneous vein decorates into this chunk during
     * <em>its</em> FEATURES step, which always comes after <em>this</em> chunk's CARVERS; had the
     * plug run in {@code applyBiomeDecoration} instead, the neighbour would have found plain stone
     * here and left its andesite behind. Post-pass {@link #sealSlice(ChunkAccess)} stays as the
     * late safety net; it must never match andesite or it would delete the ore-pile andesite.
     *
     * <p>Only stone and deepslate are touched: air, fluids, the bottom bedrock floor, structure
     * blocks and anything placed earlier keep their state.
     */
    private void plugSurfaceSlice(ChunkAccess chunk) {
        BlockState panshi = panshiState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        int bottomY = Math.max(chunk.getMinBuildHeight(), this.slice.targetMinY());
        int topY = Math.min(SURFACE_PANSHI_FADE_TOP, this.slice.targetMaxExclusiveY());
        for (int lx = 0; lx < 16; lx++) {
            int worldX = minX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int worldZ = minZ + lz;
                for (int y = bottomY; y < topY; y++) {
                    if (!isSurfacePanshiAt(worldX, y, worldZ)) {
                        continue;
                    }
                    cursor.set(worldX, y, worldZ);
                    BlockState current = chunk.getBlockState(cursor);
                    if (current.is(Blocks.STONE) || current.is(Blocks.DEEPSLATE)) {
                        chunk.setBlockState(cursor, panshi, false);
                    }
                }
            }
        }
    }

    private void sealSlice(ChunkAccess chunk) {
        BlockState air = air();
        BlockState bedrock = Blocks.BEDROCK.defaultBlockState();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        int minY = chunk.getMinBuildHeight();
        int maxY = chunk.getMaxBuildHeight() - 1;
        int targetMin = this.slice.targetMinY();
        int targetMaxExclusive = this.slice.targetMaxExclusiveY();
        int sealY = this.slice.sealY();
        for (int lx = 0; lx < 16; lx++) {
            int worldX = minX + lx;
            for (int lz = 0; lz < 16; lz++) {
                int worldZ = minZ + lz;
                for (int y = minY; y <= maxY; y++) {
                    cursor.set(worldX, y, worldZ);
                    BlockState current = chunk.getBlockState(cursor);
                    BlockState sealed = this.sealedState(
                            worldX, y, worldZ, current, bedrock, air, targetMin, targetMaxExclusive, sealY);
                    if (sealed != current) {
                        chunk.setBlockState(cursor, sealed, false);
                    }
                }
            }
        }
    }

    private BlockState sealedState(int worldX, int targetY, int worldZ, BlockState current, BlockState bedrock, BlockState air) {
        return this.sealedState(
                worldX,
                targetY,
                worldZ,
                current,
                bedrock,
                air,
                this.slice.targetMinY(),
                this.slice.targetMaxExclusiveY(),
                this.slice.sealY()
        );
    }

    private BlockState sealedState(
            int worldX,
            int targetY,
            int worldZ,
            BlockState current,
            BlockState bedrock,
            BlockState air,
            int targetMin,
            int targetMaxExclusive,
            int sealY
    ) {
        if (this.slice.isSealY(targetY)) {
            // 地下 lane 顶封（sealY=96）整层磐石、不留基岩也不留空气（顶棚仍 100% 封闭，不透光漏雨）；
            // 底封（y=-1）永远是基岩。
            if (this.slice == OverworldSlice.UNDERGROUND && targetY == this.slice.sealY()) {
                return panshiState();
            }
            return bedrock;
        }
        // 地下 lane 顶封下方五层（92..95）仿原版下界顶部基岩的向下散落渐变：只把实心非流体方块
        // 按纯坐标哈希换成磐石，空气/流体/结构保留；再往下（y<=91）不动。
        // 结构保留的闸门收紧为 isUndergroundCeilingScatterEligible：无方块实体（箱子/刷怪笼）且
        // 能遮挡（火把/铁轨/蜘蛛网等非实心方块不满足 canOcclude）才允许替换，矿道照明与轨道绝不被覆盖。
        if (this.slice == OverworldSlice.UNDERGROUND
                && isUndergroundCeilingPanshiReplacement(worldX, targetY, worldZ, this.slice.sealY(), current)) {
            return panshiState();
        }
        // 地表 lane 的 Y32 以下恒磐石、Y33..35 按坐标哈希渐变（与 plugSurfaceSlice 共用
        // isSurfacePanshiAt）：残留的石头/深板岩收尾成磐石。只认这两种——安山岩绝不能匹配，
        // 否则矿石换出来的安山岩和天然安山岩都会被误杀；泥土/沙砾/凝灰岩同理必须留着。
        if (this.slice == OverworldSlice.SURFACE
                && isSurfacePanshiAt(worldX, targetY, worldZ)
                && (current.is(Blocks.STONE) || current.is(Blocks.DEEPSLATE))) {
            return panshiState();
        }
        if (targetY < targetMin || targetY >= targetMaxExclusive) {
            return air;
        }
        return current;
    }

    /** 磐石的默认状态；{@code Blocks.BEDROCK} 的映射替身，注册完成后才可取。 */
    private static BlockState panshiState() {
        return DimBlendRegistries.PANSHI.get().defaultBlockState();
    }

    private void reprimeHeightmaps(ChunkAccess chunk) {
        EnumSet<Types> primed = EnumSet.noneOf(Types.class);
        for (Types type : Types.values()) {
            if (chunk.hasPrimedHeightmap(type)) {
                primed.add(type);
            }
        }
        if (!primed.isEmpty()) {
            Heightmap.primeHeightmaps(chunk, primed);
        }
    }

    private void shiftPostProcessing(ChunkAccess chunk) {
        if (!(chunk instanceof ProtoChunk proto)) {
            return;
        }
        it.unimi.dsi.fastutil.shorts.ShortList[] lists = proto.getPostProcessing();
        ChunkPos pos = proto.getPos();
        java.util.ArrayList<BlockPos> sourceMarks = new java.util.ArrayList<>();
        for (int sectionIndex = 0; sectionIndex < lists.length; sectionIndex++) {
            it.unimi.dsi.fastutil.shorts.ShortList source = lists[sectionIndex];
            if (source == null || source.isEmpty()) {
                continue;
            }
            int sectionY = chunk.getSectionYFromSectionIndex(sectionIndex);
            for (short packed : source.toShortArray()) {
                sourceMarks.add(ProtoChunk.unpackOffsetCoordinates(packed, sectionY, pos));
            }
            source.clear();
        }
        for (BlockPos sourcePos : sourceMarks) {
            int targetY = this.slice.toTargetY(sourcePos.getY());
            if (targetY < chunk.getMinBuildHeight() || targetY >= chunk.getMaxBuildHeight()) {
                continue;
            }
            proto.markPosForPostprocessing(new BlockPos(sourcePos.getX(), targetY, sourcePos.getZ()));
        }
    }

    private static BlockState air() {
        return Blocks.AIR.defaultBlockState();
    }
}
