package dimblend.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 地表 lane 磐石→石头的四层窄过渡（y≤32 恒磐石、y=33..35 线性概率、y≥36 恒石头）。
 * 判定必须是纯坐标函数：不依赖调用顺序，否则塞子/收尾/基柱三处会给出不同结果。
 */
class PanshiTransitionTest {

    @Test
    void isDeterministicForTheSameCoordinate() {
        for (int x = -40; x <= 40; x += 7) {
            for (int y = 32; y <= 36; y++) {
                for (int z = -40; z <= 40; z += 9) {
                    boolean first = SlicedOverworldChunkGenerator.isSurfacePanshiAt(x, y, z);
                    boolean second = SlicedOverworldChunkGenerator.isSurfacePanshiAt(x, y, z);
                    assertEquals(first, second, "roll changed for " + x + "," + y + "," + z);
                }
            }
        }
    }

    @Test
    void atOrBelowY32IsAlwaysPanshi() {
        for (int y : new int[] {-64, -63, -1, 0, 1, 16, 31, 32}) {
            for (int i = 0; i < 500; i++) {
                int x = i * 37 - 4000;
                int z = i * 53 - 6000;
                assertTrue(
                        SlicedOverworldChunkGenerator.isSurfacePanshiAt(x, y, z),
                        "y=" + y + " at " + x + "," + z);
            }
        }
    }

    @Test
    void atOrAboveY36IsAlwaysStone() {
        for (int y : new int[] {36, 37, 40, 63, 64, 320}) {
            for (int i = 0; i < 500; i++) {
                int x = i * 37 - 4000;
                int z = i * 53 - 6000;
                assertFalse(
                        SlicedOverworldChunkGenerator.isSurfacePanshiAt(x, y, z),
                        "y=" + y + " at " + x + "," + z);
            }
        }
    }

    @Test
    void fadeBandRatiosMatchTheFourLayerGradient() {
        int samples = 10_000;
        double[] expected = {0.75, 0.50, 0.25};
        for (int layer = 0; layer < 3; layer++) {
            int y = 33 + layer;
            int hits = 0;
            for (int i = 0; i < samples; i++) {
                int x = i % 100 - 50;
                int z = i / 100 - 50;
                if (SlicedOverworldChunkGenerator.isSurfacePanshiAt(x * 16 + 1234, y, z * 16 - 4321)) {
                    hits++;
                }
            }
            double ratio = hits / (double) samples;
            assertTrue(
                    Math.abs(ratio - expected[layer]) <= 0.03,
                    "y=" + y + " panshi ratio " + ratio + " expected " + expected[layer] + " ±0.03");
            assertTrue(hits > 0 && hits < samples, "y=" + y + " must mix both outcomes");
        }
    }
}
