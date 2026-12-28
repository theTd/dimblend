package dimblend.blocks.power.isotope;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;

/**
 * 同位素发电机 3×3×3 多方块的纯几何布局（不接触世界对象，全部可用单测验证）。
 *
 * <h2>坐标约定</h2>
 * <ul>
 *   <li>核心（{@code isotope_generator}）位于 3×3×3 中心；其余 26 格为结构块（{@code isotope_generator_structural}），
 *       自下而上逐层、同层内按 z 再按 x 的确定顺序编号；</li>
 *   <li>{@code part = (dy + 1) * 9 + (dz + 1) * 3 + (dx + 1)}，其中 {@code dx,dy,dz ∈ [-1,1]}；
 *       中心 {@code (0,0,0)} 对应 {@link #CENTER_PART} = 13（该格永远放核心，不出现结构块）；</li>
 *   <li>反解：{@code dx = part % 3 - 1}、{@code dz = (part / 3) % 3 - 1}、{@code dy = part / 9 - 1}；</li>
 *   <li>放置时以「点击方块 + 点击面方向 × 2」为核心位（{@link #candidateCore(BlockPos, Direction)}），
 *       即玩家把 3×3×3 整体贴在点击面的外侧；</li>
 *   <li>4 个能量端口位于下层（{@code dy = -1}）四个侧面的正中格：北 part 1、南 part 7、西 part 3、东 part 5，
 *       分别沿 {@code NORTH/SOUTH/WEST/EAST} 向外输出。</li>
 * </ul>
 */
public final class IsotopeGeneratorLayout {
    /** 结构块/核心总数：3×3×3。 */
    public static final int PART_COUNT = 27;
    /** 核心所在 part 编号（{@code (0+1)*9 + (0+1)*3 + (0+1)}）。 */
    public static final int CENTER_PART = 13;
    /** 放置时核心相对点击格沿点击面法向的偏移格数（2 = 整个 3×3×3 都在点击面外侧）。 */
    public static final int PLACEMENT_SHIFT = 2;

    /** 一个端口定义：结构块相对核心的偏移 + 该格对外（远离核心）的方向。 */
    public record Port(int part, Direction outward, int dx, int dy, int dz) {
        /** 相对核心的位移。 */
        public BlockPos offset() {
            return new BlockPos(dx, dy, dz);
        }

        /** 核心位置 + 偏移 = 该端口结构块的位置。 */
        public BlockPos cellPos(BlockPos corePos) {
            return corePos.offset(dx, dy, dz);
        }

        /** 由核心位置推出该端口向外的相邻方块（实际推送目标所在格）。 */
        public BlockPos targetPos(BlockPos corePos) {
            return corePos.offset(dx + outward.getStepX(), dy + outward.getStepY(), dz + outward.getStepZ());
        }
    }

    public static final Port PORT_NORTH = new Port(1, Direction.NORTH, 0, -1, -1);
    public static final Port PORT_SOUTH = new Port(7, Direction.SOUTH, 0, -1, 1);
    public static final Port PORT_WEST = new Port(3, Direction.WEST, -1, -1, 0);
    public static final Port PORT_EAST = new Port(5, Direction.EAST, 1, -1, 0);

    /** 4 个端口的固定顺序：北、南、西、东。 */
    public static final List<Port> PORTS = List.of(PORT_NORTH, PORT_SOUTH, PORT_WEST, PORT_EAST);

    private static final BlockPos[] CELL_OFFSETS = new BlockPos[PART_COUNT];
    private static final int[] OFFSET_TO_PART = new int[PART_COUNT];

    static {
        for (int part = 0; part < PART_COUNT; part++) {
            int dx = dx(part);
            int dy = dy(part);
            int dz = dz(part);
            CELL_OFFSETS[part] = new BlockPos(dx, dy, dz);
            OFFSET_TO_PART[(dy + 1) * 9 + (dz + 1) * 3 + (dx + 1)] = part;
        }
    }

    private IsotopeGeneratorLayout() {
    }

    /** part 编号 → 相对核心的 dx（-1..1）。 */
    public static int dx(int part) {
        return part % 3 - 1;
    }

    /** part 编号 → 相对核心的 dz（-1..1）。 */
    public static int dz(int part) {
        return (part / 3) % 3 - 1;
    }

    /** part 编号 → 相对核心的 dy（-1..1）。 */
    public static int dy(int part) {
        return part / 9 - 1;
    }

    /** 相对核心的偏移（dx,dy,dz）→ part 编号；越界返回 -1。 */
    public static int partAt(int dx, int dy, int dz) {
        if (dx < -1 || dx > 1 || dy < -1 || dy > 1 || dz < -1 || dz > 1) {
            return -1;
        }
        return (dy + 1) * 9 + (dz + 1) * 3 + (dx + 1);
    }

    /** 相对核心偏移（BlockPos）→ part 编号；不在 3×3×3 内返回 -1。 */
    public static int partAtOffset(BlockPos offset) {
        return partAt(offset.getX(), offset.getY(), offset.getZ());
    }

    /** part 编号 → 相对核心的偏移（返回新 BlockPos）；越界返回 {@code null}。 */
    @Nullable
    public static BlockPos offsetOf(int part) {
        if (part < 0 || part >= PART_COUNT) {
            return null;
        }
        return CELL_OFFSETS[part];
    }

    /** part 编号 → 相对核心的偏移；越界抛 {@link IllegalArgumentException}。 */
    public static BlockPos cellOf(int part) {
        if (part < 0 || part >= PART_COUNT) {
            throw new IllegalArgumentException("part out of range: " + part);
        }
        return CELL_OFFSETS[part];
    }

    /** 结构块所在位置 → 核心位置 = 该格 - 相对偏移 =「格 - ((part%3-1), (part/9-1), (part/3%3-1))」。 */
    public static BlockPos corePosOf(BlockPos cellPos, int part) {
        BlockPos offset = cellOf(part);
        return cellPos.subtract(offset);
    }

    /** 核心位置 + part → 该 part 的绝对坐标。 */
    public static BlockPos cellPos(BlockPos corePos, int part) {
        return corePos.offset(cellOf(part));
    }

    /** 26 个结构块（全部非中心 part）编号，升序。 */
    public static List<Integer> structuralParts() {
        List<Integer> parts = new ArrayList<>(PART_COUNT - 1);
        for (int part = 0; part < PART_COUNT; part++) {
            if (part != CENTER_PART) {
                parts.add(part);
            }
        }
        return List.copyOf(parts);
    }

    /** 26 个结构块绝对坐标（核心位置给定），顺序 = {@link #structuralParts()} 升序。 */
    public static List<BlockPos> structuralCells(BlockPos corePos) {
        List<BlockPos> cells = new ArrayList<>(PART_COUNT - 1);
        for (int part = 0; part < PART_COUNT; part++) {
            if (part != CENTER_PART) {
                cells.add(corePos.offset(CELL_OFFSETS[part]));
            }
        }
        return List.copyOf(cells);
    }

    /** 构成 3×3×3 的全部 27 格坐标（含核心）。 */
    public static List<BlockPos> allCells(BlockPos corePos) {
        List<BlockPos> cells = new ArrayList<>(PART_COUNT);
        for (int part = 0; part < PART_COUNT; part++) {
            cells.add(corePos.offset(CELL_OFFSETS[part]));
        }
        return List.copyOf(cells);
    }

    /** part 是否对应某个能量端口。 */
    public static boolean isPortPart(int part) {
        return portOutward(part) != null;
    }

    /** part 对应的对外方向；非端口返回 {@code null}。 */
    @Nullable
    public static Direction portOutward(int part) {
        for (Port port : PORTS) {
            if (port.part() == part) {
                return port.outward();
            }
        }
        return null;
    }

    /** 指定 part 的端口定义；非端口返回 {@code null}。 */
    @Nullable
    public static Port portForPart(int part) {
        for (Port port : PORTS) {
            if (port.part() == part) {
                return port;
            }
        }
        return null;
    }

    /** 从「点击的方块位置 + 点击的面」推出核心位置：{@code clickedPos.relative(clickedFace, 2)}。 */
    public static BlockPos candidateCore(BlockPos clickedPos, Direction clickedFace) {
        return clickedPos.relative(clickedFace, PLACEMENT_SHIFT);
    }

    /** 3×3×3 整体的世界包围盒（核心位 + 4 个角格，膨胀 0 格正好覆盖 27 格）。 */
    public static AABB cubeAabb(BlockPos corePos) {
        return new AABB(corePos).inflate(1.0D);
    }

    /**
     * 放置空间检查：27 格全部在 {@code [minY, maxY)} 的世界高度内、且每格当前状态可被替换
     * （空气、草、雪、水等；基岩/已有方块/容器/结构块本身都不可替换）。
     */
    public static boolean isPlacementClear(BlockPos corePos, int minY, int maxY, Predicate<BlockPos> canBeReplaced) {
        if (corePos == null || canBeReplaced == null) {
            return false;
        }
        for (int part = 0; part < PART_COUNT; part++) {
            BlockPos cell = corePos.offset(CELL_OFFSETS[part]);
            if (cell.getY() < minY || cell.getY() >= maxY) {
                return false;
            }
            if (!canBeReplaced.test(cell)) {
                return false;
            }
        }
        return true;
    }
}