package dimblend.experience.worldgen;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import dimblend.experience.compat.bowls.BowlTestBootstrap;

/**
 * {@link McdNetherGrapevineCompat} 的"mcd 缺席时零行为变化"契约。
 *
 * <p>JUnit 环境不加载 mcd_d_nether，`BuiltInRegistries.BLOCK` 里没有那些方块，helper 必须
 * 原样返回 null（调用方保持原 allowed 谓词）。正向路径（真的把 hanging/fluff 并进扫描）
 * 只能在 mcd 在场的 GameTest 里验证，见 {@code McdGrapevineScanGameTests}。</p>
 */
class McdNetherGrapevineCompatTest {

    @BeforeAll
    static void bootstrap() {
        BowlTestBootstrap.initialize();
    }

    @Test
    void absentMcdCoverLeavesScanUnchanged() {
        assumeFalse(BuiltInRegistries.BLOCK.containsKey(
                ResourceLocation.fromNamespaceAndPath("mcd_d_nether", "warped_wart_hanging")));
        BlockPredicate allowed = BlockPredicate.matchesBlocks(Blocks.AIR, Blocks.NETHERRACK);

        assertNull(McdNetherGrapevineCompat.widenAllowedSearch(
                Direction.UP, BlockPredicate.matchesBlocks(Blocks.WARPED_WART_BLOCK), allowed));
        assertNull(McdNetherGrapevineCompat.widenAllowedSearch(
                Direction.UP, BlockPredicate.matchesBlocks(Blocks.NETHER_WART_BLOCK), allowed));
    }

    @Test
    void unrelatedScansAreNeverWidened() {
        assumeFalse(BuiltInRegistries.BLOCK.containsKey(
                ResourceLocation.fromNamespaceAndPath("mcd_d_nether", "warped_wart_hanging")));
        BlockPredicate allowed = BlockPredicate.matchesBlocks(Blocks.AIR, Blocks.NETHERRACK);
        BlockPredicate wart = BlockPredicate.matchesBlocks(Blocks.WARPED_WART_BLOCK);

        assertNull(McdNetherGrapevineCompat.widenAllowedSearch(Direction.DOWN, wart, allowed));
        assertNull(McdNetherGrapevineCompat.widenAllowedSearch(
                Direction.UP, BlockPredicate.matchesBlocks(Blocks.STONE), allowed));
        assertNull(McdNetherGrapevineCompat.widenAllowedSearch(Direction.UP, null, allowed));
    }
}
