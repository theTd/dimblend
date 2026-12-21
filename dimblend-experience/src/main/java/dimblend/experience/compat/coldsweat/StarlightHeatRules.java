package dimblend.experience.compat.coldsweat;

import java.util.List;

/**
 * 永恒星光（Eternal Starlight 0.9.0）方块热源的纯规则：目标方块 id 清单与热泉石「附近有水」判定。
 *
 * <p><b>用户需求（批次 1221，决策 #5 锁定）</b>：熔融星泉岩、热泉石（建筑砖不算，仅附近有水才生效）、
 * 星核矿石（仅 2 种石头类：阴沉石 + 虚空石；恒冰/霾冰里的 2 种明确排除），发热量一律等同篝火（见
 * {@link ColdSweatHeatSources#CAMPFIRE_EQUIVALENT}）。</p>
 *
 * <p><b>全类零 Minecraft / Cold Sweat 依赖</b>：单测不需要 {@code Bootstrap.bootStrap()}，
 * Cold Sweat 缺席时也能初始化。真正的方块状态读取在 {@link StarlightWaterGate}，
 * {@code BlockTemp} 的构造在 {@link ColdSweatHeatBlockTemps}。</p>
 */
public final class StarlightHeatRules {

    /** 永恒星光命名空间。 */
    public static final String NAMESPACE = "eternal_starlight";

    // ---------------------------------------------------------------- 熔融星泉岩

    /** 熔融星泉岩本体（{@code StellagmiteBlock}，lightLevel 12）。 */
    public static final String MOLTEN_STELLAGMITE_ID = "eternal_starlight:molten_stellagmite";

    /** 熔融星泉岩台阶（{@code Stellagmite} 变体，lightLevel 12）。 */
    public static final String MOLTEN_STELLAGMITE_SLAB_ID = "eternal_starlight:molten_stellagmite_slab";

    /** 熔融星泉岩楼梯（{@code Stellagmite} 变体，lightLevel 12）。 */
    public static final String MOLTEN_STELLAGMITE_STAIRS_ID = "eternal_starlight:molten_stellagmite_stairs";

    /** 熔融星泉岩墙（{@code Stellagmite} 变体，lightLevel 12）。 */
    public static final String MOLTEN_STELLAGMITE_WALL_ID = "eternal_starlight:molten_stellagmite_wall";

    /**
     * 熔融星泉岩本体 + 3 个同源 {@code Stellagmite} 变体（台阶/楼梯/墙）：全部无条件发热。
     *
     * <p>ES 自己负责状态切换（{@code Stellagmite#updateShape}：相邻有水或自身含水 → 立刻冷却成普通
     * {@code stellagmite} 变体，相邻有熔岩 → 重新熔融），所以只按注册 id 挂热源即可自动跟随：
     * 冷却后 id 变了自动不热，重新熔融后自动恢复发热。</p>
     */
    public static final List<String> MOLTEN_STELLAGMITE_IDS = List.of(
            MOLTEN_STELLAGMITE_ID,
            MOLTEN_STELLAGMITE_SLAB_ID,
            MOLTEN_STELLAGMITE_STAIRS_ID,
            MOLTEN_STELLAGMITE_WALL_ID);

    // ---------------------------------------------------------------- 热泉石

    /** 热泉石本体（{@code ThermalSpringstoneBlock}）：唯一有冒泡/加热机制的一块。 */
    public static final String THERMAL_SPRINGSTONE_ID = "eternal_starlight:thermal_springstone";

    /**
     * 仅热泉石本体；建筑砖/台阶/楼梯/墙全部不注册。
     *
     * <p>与 {@link #EXCLUDED_THERMAL_SPRINGSTONE_IDS} 互斥（单测锁定）。</p>
     */
    public static final List<String> THERMAL_SPRINGSTONE_IDS = List.of(THERMAL_SPRINGSTONE_ID);

    /**
     * 明确排除的热泉石变体（全是普通建材 Block/Slab/Stair/Wall，没有本体的冒泡/加热机制）。
     * 单测用它锁定「不得被注册进热源」。
     */
    public static final List<String> EXCLUDED_THERMAL_SPRINGSTONE_IDS = List.of(
            "eternal_starlight:thermal_springstone_slab",
            "eternal_starlight:thermal_springstone_stairs",
            "eternal_starlight:thermal_springstone_wall",
            "eternal_starlight:thermal_springstone_bricks",
            "eternal_starlight:thermal_springstone_brick_slab",
            "eternal_starlight:thermal_springstone_brick_stairs",
            "eternal_starlight:thermal_springstone_brick_wall");

    // ---------------------------------------------------------------- 星核矿石

    /** 阴沉石星核矿石（{@code #c:ores/starcore}）。 */
    public static final String GRIMSTONE_STARCORE_ORE_ID = "eternal_starlight:grimstone_starcore_ore";

    /** 虚空石星核矿石（{@code #c:ores/starcore}）。 */
    public static final String VOIDSTONE_STARCORE_ORE_ID = "eternal_starlight:voidstone_starcore_ore";

    /** 恒冰星核矿石（{@code #c:ores/starcore}）。 */
    public static final String ETERNAL_ICE_STARCORE_ORE_ID = "eternal_starlight:eternal_ice_starcore_ore";

    /** 霾冰星核矿石（{@code #c:ores/starcore}）。 */
    public static final String HAZE_ICE_STARCORE_ORE_ID = "eternal_starlight:haze_ice_starcore_ore";

    /** ES 0.9.0 全部 4 种星核矿石（{@code #c:ores/starcore} 全集）。 */
    public static final List<String> STARCORE_ORES_ALL_IDS = List.of(
            GRIMSTONE_STARCORE_ORE_ID,
            VOIDSTONE_STARCORE_ORE_ID,
            ETERNAL_ICE_STARCORE_ORE_ID,
            HAZE_ICE_STARCORE_ORE_ID);

    /** 仅 2 种石头类星核矿石（阴沉石 + 虚空石），不含恒冰/霾冰里的两种。 */
    public static final List<String> STARCORE_ORES_STONE_IDS = List.of(
            GRIMSTONE_STARCORE_ORE_ID,
            VOIDSTONE_STARCORE_ORE_ID);

    /**
     * 决策 #5 明确排除的 2 种冰类星核矿石（恒冰 + 霾冰）：不得注册进任何热源清单。
     * 单测用它锁定「只有石头类 2 种发热」。
     */
    public static final List<String> EXCLUDED_STARCORE_IDS = List.of(
            ETERNAL_ICE_STARCORE_ORE_ID,
            HAZE_ICE_STARCORE_ORE_ID);

    /** 存储方块口径（星核块 + 炽热星核块），未采用。 */
    public static final List<String> STARCORE_STORAGE_BLOCK_IDS = List.of(
            "eternal_starlight:starcore_block",
            "eternal_starlight:blazing_starcore_block");

    /**
     * 当前生效的星核热源清单：决策 #5 = 仅 2 种石头类星核矿石（阴沉石 + 虚空石）。
     * 恒冰/霾冰的 {@link #EXCLUDED_STARCORE_IDS} 不发热。
     */
    public static final List<String> STARCORE_HEAT_SOURCE_IDS = STARCORE_ORES_STONE_IDS;

    // ---------------------------------------------------------------- 热泉石「附近有水」判定

    /**
     * 热泉石「附近有水」的判定口径（决策页 {@code thermal_springstone_water_rule}）。
     *
     * <ul>
     *   <li>{@link #ADJACENT_6}（默认）——6 面相邻任一格含 {@code FluidTags.WATER}；
     *       温泉池底与池壁贴水都生效，最多 6 次邻格流体采样。</li>
     *   <li>{@link #ABOVE_WATER_SOURCE}——仅正上方一格为水源（{@code FluidTags.WATER} 且
     *       {@code isSource()}，与 ES 原版热泉石起气泡柱的触发条件对齐），每格 1 次查询。</li>
     *   <li>{@link #CUBE_3X3X3}——3×3×3 邻域（除自身 26 格）任一格含 {@code FluidTags.WATER}，
     *       最宽松但最多 26 次查询。</li>
     * </ul>
     *
     * <p>三种模式共同的短路条件：热泉石自身流体为 {@code FluidTags.WATER}（含水）直接成立。</p>
     */
    public enum WaterProximityMode {
        ADJACENT_6,
        ABOVE_WATER_SOURCE,
        CUBE_3X3X3
    }

    /** 当前生效的判定口径；决策页若改选其它两项，只改这一行。 */
    public static final WaterProximityMode WATER_PROXIMITY_MODE = WaterProximityMode.ADJACENT_6;

    /** 单个邻格的流体采样结果（三态）。 */
    public enum WaterKind {
        NONE,
        FLOWING,
        SOURCE;

        public boolean isWater() {
            return this != NONE;
        }
    }

    /**
     * 区块是否已加载（生产实现是 {@code level::hasChunk}）。
     *
     * <p><b>必须只读、绝不加载区块</b>：温度扫描每 40 tick 会对玩家周围 7 格范围内的每个方块跑一遍。</p>
     */
    @FunctionalInterface
    public interface ChunkLoadedTest {
        boolean isLoaded(int chunkX, int chunkZ);
    }

    /**
     * 读取世界坐标 (blockX, blockY, blockZ) 的流体采样。
     *
     * <p><b>只允许在 {@link ChunkLoadedTest#isLoaded} 通过之后被调用</b>——判定函数
     * {@link #hasNearbyWater} 已经负责在每次查询前先做区块守卫，实现里不得再直接碰未加载区块。</p>
     */
    @FunctionalInterface
    public interface WaterAt {
        WaterKind waterAt(int blockX, int blockY, int blockZ);
    }

    /** 6 个面相邻偏移：东、西、上、下、南、北。 */
    private static final int[][] ADJACENT_6_OFFSETS = {
            {1, 0, 0}, {-1, 0, 0},
            {0, 1, 0}, {0, -1, 0},
            {0, 0, 1}, {0, 0, -1}
    };

    /**
     * 纯判定：热泉石所处方块是否满足「附近有水」。
     *
     * <p><b>区块守卫顺序</b>：对每个候选邻格先算世界坐标，再以 {@code (nx >> 4, nz >> 4)}
     * （算术右移，负坐标同口径）询问 {@code chunkLoaded}，未加载直接跳过、<b>绝不调用
     * {@code waterAt}</b>。只有已加载的格子才会被读取流体状态——这样温度扫描永远不会同步
     * 加载/生成区块。</p>
     *
     * @param mode        判定口径（{@code null} 按默认 {@link #WATER_PROXIMITY_MODE}）
     * @param selfWater   自身流体是否为 {@code FluidTags.WATER}（含水）
     * @param blockX      热泉石世界坐标 X
     * @param blockY      热泉石世界坐标 Y
     * @param blockZ      热泉石世界坐标 Z
     * @param chunkLoaded 区块已加载查询（禁止加载区块）
     * @param waterAt     格子流体采样（仅在区块已加载后被调用）
     */
    public static boolean hasNearbyWater(WaterProximityMode mode, boolean selfWater,
                                         int blockX, int blockY, int blockZ,
                                         ChunkLoadedTest chunkLoaded, WaterAt waterAt) {
        if (selfWater) {
            return true;
        }
        WaterProximityMode effective = mode == null ? WATER_PROXIMITY_MODE : mode;
        return switch (effective) {
            case ADJACENT_6 -> anyWaterAdjacent6(blockX, blockY, blockZ, chunkLoaded, waterAt);
            case ABOVE_WATER_SOURCE -> isWaterSource(blockX, blockY + 1, blockZ, chunkLoaded, waterAt);
            case CUBE_3X3X3 -> anyWaterCube3x3x3(blockX, blockY, blockZ, chunkLoaded, waterAt);
        };
    }

    private static boolean anyWaterAdjacent6(int blockX, int blockY, int blockZ,
                                             ChunkLoadedTest chunkLoaded, WaterAt waterAt) {
        for (int[] offset : ADJACENT_6_OFFSETS) {
            if (isWater(blockX + offset[0], blockY + offset[1], blockZ + offset[2], chunkLoaded, waterAt)) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyWaterCube3x3x3(int blockX, int blockY, int blockZ,
                                             ChunkLoadedTest chunkLoaded, WaterAt waterAt) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dy == 0 && dz == 0) {
                        continue;
                    }
                    if (isWater(blockX + dx, blockY + dy, blockZ + dz, chunkLoaded, waterAt)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 单格采样：先区块守卫，未加载一律按无水处理（绝不调用 {@code waterAt}）。 */
    private static WaterKind sampleLoaded(int blockX, int blockY, int blockZ,
                                          ChunkLoadedTest chunkLoaded, WaterAt waterAt) {
        int chunkX = blockX >> 4;
        int chunkZ = blockZ >> 4;
        if (!chunkLoaded.isLoaded(chunkX, chunkZ)) {
            return WaterKind.NONE;
        }
        WaterKind kind = waterAt.waterAt(blockX, blockY, blockZ);
        return kind == null ? WaterKind.NONE : kind;
    }

    private static boolean isWater(int blockX, int blockY, int blockZ,
                                   ChunkLoadedTest chunkLoaded, WaterAt waterAt) {
        return sampleLoaded(blockX, blockY, blockZ, chunkLoaded, waterAt).isWater();
    }

    private static boolean isWaterSource(int blockX, int blockY, int blockZ,
                                         ChunkLoadedTest chunkLoaded, WaterAt waterAt) {
        return sampleLoaded(blockX, blockY, blockZ, chunkLoaded, waterAt) == WaterKind.SOURCE;
    }

    private StarlightHeatRules() {
    }
}