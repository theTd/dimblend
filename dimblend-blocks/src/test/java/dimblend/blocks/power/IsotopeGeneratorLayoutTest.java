package dimblend.blocks.power;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dimblend.blocks.power.isotope.IsotopeGeneratorLayout;
import dimblend.blocks.power.isotope.IsotopeGeneratorLayout.Port;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;

/**
 * 同位素发电机 3×3×3 纯几何布局自检：part 编号编码/反解、核心反推、4 个端口、候选核心位、
 * 渲染包围盒与放置空间检查。
 */
class IsotopeGeneratorLayoutTest {

    // ------------------------------------------------------------------ 基本编码

    @Test
    void constantsMatchDesign() {
        assertEquals(27, IsotopeGeneratorLayout.PART_COUNT);
        assertEquals(13, IsotopeGeneratorLayout.CENTER_PART, "中心 = (0+1)*9+(0+1)*3+(0+1) = 13");
        assertEquals(2, IsotopeGeneratorLayout.PLACEMENT_SHIFT);
        assertEquals(27, IsotopeGeneratorLayout.allCells(BlockPos.ZERO).size());
        assertEquals(26, IsotopeGeneratorLayout.structuralParts().size());
        assertFalse(IsotopeGeneratorLayout.structuralParts().contains(IsotopeGeneratorLayout.CENTER_PART),
                "中心不出现结构块");
    }

    @Test
    void partNumberEncodingRoundTripsForAllCells() {
        Set<Integer> seen = new HashSet<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    int part = IsotopeGeneratorLayout.partAt(dx, dy, dz);
                    assertEquals((dy + 1) * 9 + (dz + 1) * 3 + (dx + 1), part, "公式 (dy+1)*9+(dz+1)*3+(dx+1)");
                    assertTrue(part >= 0 && part < 27);
                    seen.add(part);
                    assertEquals(dx, IsotopeGeneratorLayout.dx(part), "dx = part%3-1");
                    assertEquals(dz, IsotopeGeneratorLayout.dz(part), "dz = (part/3)%3-1");
                    assertEquals(dy, IsotopeGeneratorLayout.dy(part), "dy = part/9-1");
                    assertEquals(new BlockPos(dx, dy, dz), IsotopeGeneratorLayout.cellOf(part));
                    assertEquals(new BlockPos(dx, dy, dz), IsotopeGeneratorLayout.offsetOf(part));
                }
            }
        }
        assertEquals(27, seen.size(), "27 格编号各不相同");
        assertEquals(13, IsotopeGeneratorLayout.partAt(0, 0, 0), "中心 part=13");
        assertEquals(-1, IsotopeGeneratorLayout.partAt(2, 0, 0), "越界返回 -1");
        assertEquals(-1, IsotopeGeneratorLayout.partAt(0, -2, 0));
        assertEquals(-1, IsotopeGeneratorLayout.partAtOffset(new BlockPos(0, 0, 5)));
        assertNull(IsotopeGeneratorLayout.offsetOf(-1));
        assertNull(IsotopeGeneratorLayout.offsetOf(27));
        assertThrows(IllegalArgumentException.class, () -> IsotopeGeneratorLayout.cellOf(-1));
        assertThrows(IllegalArgumentException.class, () -> IsotopeGeneratorLayout.cellOf(27));
    }

    @Test
    void corePositionRoundTripsForEveryPart() {
        BlockPos core = new BlockPos(100, 64, -30);
        assertEquals(core, IsotopeGeneratorLayout.cellPos(core, IsotopeGeneratorLayout.CENTER_PART), "核心格就是 part 13 的位置");
        Set<BlockPos> cells = new HashSet<>();
        for (int part = 0; part < IsotopeGeneratorLayout.PART_COUNT; part++) {
            BlockPos cell = IsotopeGeneratorLayout.cellPos(core, part);
            cells.add(cell);
            assertEquals(core, IsotopeGeneratorLayout.corePosOf(cell, part), "corePosOf(cellPos(core,part),part) == core");
            assertEquals(part, IsotopeGeneratorLayout.partAtOffset(cell.subtract(core)));
        }
        assertEquals(27, cells.size(), "27 格互不重叠");
        assertTrue(IsotopeGeneratorLayout.allCells(core).contains(core));
        Set<BlockPos> structural = new HashSet<>(IsotopeGeneratorLayout.structuralCells(core));
        assertEquals(26, structural.size());
        assertFalse(structural.contains(core), "26 个结构块不含核心");
    }

    // ------------------------------------------------------------------ 端口

    @Test
    void portsMatchDesignTable() {
        assertEquals(4, IsotopeGeneratorLayout.PORTS.size());
        assertEquals(List.of(1, 7, 3, 5), IsotopeGeneratorLayout.PORTS.stream().map(Port::part).toList(),
                "端口 part 顺序：北 1、南 7、西 3、东 5");

        Port north = IsotopeGeneratorLayout.PORT_NORTH;
        assertEquals(1, north.part());
        assertEquals(Direction.NORTH, north.outward());
        assertEquals(new BlockPos(0, -1, -1), north.offset());

        Port south = IsotopeGeneratorLayout.PORT_SOUTH;
        assertEquals(7, south.part());
        assertEquals(Direction.SOUTH, south.outward());
        assertEquals(new BlockPos(0, -1, 1), south.offset());

        Port west = IsotopeGeneratorLayout.PORT_WEST;
        assertEquals(3, west.part());
        assertEquals(Direction.WEST, west.outward());
        assertEquals(new BlockPos(-1, -1, 0), west.offset());

        Port east = IsotopeGeneratorLayout.PORT_EAST;
        assertEquals(5, east.part());
        assertEquals(Direction.EAST, east.outward());
        assertEquals(new BlockPos(1, -1, 0), east.offset());

        for (Port port : IsotopeGeneratorLayout.PORTS) {
            assertEquals(port.part(), IsotopeGeneratorLayout.partAt(port.dx(), port.dy(), port.dz()));
            assertEquals(port.offset(), IsotopeGeneratorLayout.cellOf(port.part()));
            assertEquals(port.outward(), IsotopeGeneratorLayout.portOutward(port.part()));
            assertEquals(port, IsotopeGeneratorLayout.portForPart(port.part()));
            assertTrue(IsotopeGeneratorLayout.isPortPart(port.part()));
            assertTrue(port.outward().getAxis().isHorizontal(), "4 个端口都是水平方向输出");
            assertEquals(-1, port.dy(), "端口都在下层（dy=-1）");
        }
    }

    @Test
    void nonPortPartsHaveNoOutwardDirection() {
        Set<Integer> portParts = Set.of(1, 3, 5, 7);
        for (int part = 0; part < IsotopeGeneratorLayout.PART_COUNT; part++) {
            if (!portParts.contains(part)) {
                assertNull(IsotopeGeneratorLayout.portOutward(part), "非端口 part=" + part);
                assertNull(IsotopeGeneratorLayout.portForPart(part), "非端口 part=" + part);
                assertFalse(IsotopeGeneratorLayout.isPortPart(part));
            }
        }
        assertNull(IsotopeGeneratorLayout.portOutward(-1));
        assertNull(IsotopeGeneratorLayout.portOutward(27));
    }

    @Test
    void portCellsAndTargetsLieOnLowerLayerSides() {
        BlockPos core = new BlockPos(0, 64, 0);
        assertEquals(new BlockPos(0, 63, -1), IsotopeGeneratorLayout.PORT_NORTH.cellPos(core));
        assertEquals(new BlockPos(0, 63, 1), IsotopeGeneratorLayout.PORT_SOUTH.cellPos(core));
        assertEquals(new BlockPos(-1, 63, 0), IsotopeGeneratorLayout.PORT_WEST.cellPos(core));
        assertEquals(new BlockPos(1, 63, 0), IsotopeGeneratorLayout.PORT_EAST.cellPos(core));
        // 对外推送目标 = 端口格沿外法向再外一格（整台机器 3×3×3 之外）
        assertEquals(new BlockPos(0, 63, -2), IsotopeGeneratorLayout.PORT_NORTH.targetPos(core));
        assertEquals(new BlockPos(0, 63, 2), IsotopeGeneratorLayout.PORT_SOUTH.targetPos(core));
        assertEquals(new BlockPos(-2, 63, 0), IsotopeGeneratorLayout.PORT_WEST.targetPos(core));
        assertEquals(new BlockPos(2, 63, 0), IsotopeGeneratorLayout.PORT_EAST.targetPos(core));
    }

    // ------------------------------------------------------------------ 放置 / 包围盒 / 空间检查

    @Test
    void candidateCoreShiftsTwoBlocksAlongClickedFace() {
        BlockPos clicked = new BlockPos(10, 64, 10);
        assertEquals(new BlockPos(10, 66, 10), IsotopeGeneratorLayout.candidateCore(clicked, Direction.UP));
        assertEquals(new BlockPos(10, 62, 10), IsotopeGeneratorLayout.candidateCore(clicked, Direction.DOWN));
        assertEquals(new BlockPos(10, 64, 8), IsotopeGeneratorLayout.candidateCore(clicked, Direction.NORTH));
        assertEquals(new BlockPos(10, 64, 12), IsotopeGeneratorLayout.candidateCore(clicked, Direction.SOUTH));
        assertEquals(new BlockPos(8, 64, 10), IsotopeGeneratorLayout.candidateCore(clicked, Direction.WEST));
        assertEquals(new BlockPos(12, 64, 10), IsotopeGeneratorLayout.candidateCore(clicked, Direction.EAST));
        // 向上放置时：被点击的方块正好是机器最底层的边界外一格（core.y-1 是底层）
        BlockPos core = IsotopeGeneratorLayout.candidateCore(clicked, Direction.UP);
        assertEquals(clicked.getY() + 1, core.getY() - 1, "3×3×3 底层的下方 1 格就是被点击方块的高度（贴面放置）");
    }

    @Test
    void cubeAabbCoversExactlyThreeByThreeByThree() {
        BlockPos core = new BlockPos(5, 70, -2);
        AABB box = IsotopeGeneratorLayout.cubeAabb(core);
        assertEquals(4.0D, box.minX, 1.0E-9D);
        assertEquals(69.0D, box.minY, 1.0E-9D);
        assertEquals(-3.0D, box.minZ, 1.0E-9D);
        assertEquals(7.0D, box.maxX, 1.0E-9D);
        assertEquals(72.0D, box.maxY, 1.0E-9D);
        assertEquals(0.0D, box.maxZ, 1.0E-9D);
        assertEquals(3.0D, box.getXsize(), 1.0E-9D);
        assertEquals(3.0D, box.getYsize(), 1.0E-9D);
        assertEquals(3.0D, box.getZsize(), 1.0E-9D);
    }

    @Test
    void placementClearRequiresAll27CellsInHeightAndReplaceable() {
        BlockPos core = new BlockPos(0, 64, 0);
        Set<BlockPos> checked = new HashSet<>();
        assertTrue(IsotopeGeneratorLayout.isPlacementClear(core, -64, 320, pos -> {
            checked.add(pos);
            return true;
        }));
        assertEquals(27, checked.size(), "空间检查必须覆盖全部 27 格");
        assertEquals(IsotopeGeneratorLayout.allCells(core).stream().collect(java.util.stream.Collectors.toSet()), checked);

        // 任一格不可替换 → 不通过
        BlockPos blocked = new BlockPos(1, 65, 1);
        assertFalse(IsotopeGeneratorLayout.isPlacementClear(core, -64, 320, pos -> !pos.equals(blocked)));
        // 高度越界：核心在最低层时底层越界；在最高层时顶层越界
        assertFalse(IsotopeGeneratorLayout.isPlacementClear(new BlockPos(0, -64, 0), -64, 320, pos -> true));
        assertFalse(IsotopeGeneratorLayout.isPlacementClear(new BlockPos(0, 319, 0), -64, 320, pos -> true));
        // 贴边合法：底层正好在 minY，顶层正好在 maxY-1
        assertTrue(IsotopeGeneratorLayout.isPlacementClear(new BlockPos(0, -63, 0), -64, 320, pos -> true));
        assertTrue(IsotopeGeneratorLayout.isPlacementClear(new BlockPos(0, 318, 0), -64, 320, pos -> true));
        // 空指针保护
        assertFalse(IsotopeGeneratorLayout.isPlacementClear(null, -64, 320, pos -> true));
        assertNotNull(IsotopeGeneratorLayout.allCells(core));
    }
}