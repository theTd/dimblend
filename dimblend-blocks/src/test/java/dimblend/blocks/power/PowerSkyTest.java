package dimblend.blocks.power;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 批次 1229 B6 回归：SableVoidFit 在列车上方主世界写入的 {@code minecraft:structure_void}
 * 以及光源方块不得遮挡光伏发电板，而玻璃与实体方块仍严格视为遮挡。
 */
class PowerSkyTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void structureVoidAndLightDoNotObstructSolarSky() {
        assertTrue(PowerSky.isSkyTransparent(Blocks.AIR.defaultBlockState()));
        assertTrue(PowerSky.isSkyTransparent(Blocks.CAVE_AIR.defaultBlockState()));
        assertTrue(PowerSky.isSkyTransparent(Blocks.VOID_AIR.defaultBlockState()));
        assertTrue(PowerSky.isSkyTransparent(Blocks.STRUCTURE_VOID.defaultBlockState()),
                "SableVoidFit 写入的 structure_void 不得造成光伏板天域 6/0 跳变");
        assertTrue(PowerSky.isSkyTransparent(Blocks.LIGHT.defaultBlockState()));
        assertFalse(PowerSky.isSkyTransparent(Blocks.GLASS.defaultBlockState()), "玻璃仍严格遮挡");
        assertFalse(PowerSky.isSkyTransparent(Blocks.STONE.defaultBlockState()));
    }
}
