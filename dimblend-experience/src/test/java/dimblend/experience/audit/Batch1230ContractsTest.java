package dimblend.experience.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.compat.copycat.CopycatParticleResolver;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * 批次 1230 几何与粒子契约自检：
 * 1) 套壳小齿轮内缩无轴模型在 360° 任意旋转角下所有顶点距轴心距离严格小于 7.95px（套壳内壁），杜绝穿模；
 * 2) CopycatParticleResolver 在无 Minecraft 启动 / 缺可选模组时安全返回且无异常。
 */
class Batch1230ContractsTest {

    @Test
    void trimmedEncasedShaftlessCogwheelStaysStrictlyInsideCasingInnerWall() throws Exception {
        String resource = "assets/dimblend_experience/models/block/encased_shaftless_cogwheel.json";
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(in, "Missing model asset: " + resource);
            JsonObject root = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            JsonArray elements = root.getAsJsonArray("elements");
            assertNotNull(elements);
            assertEquals(6, elements.size(), "must keep all 6 shaftless cogwheel elements");

            double maxRadius = 0.0D;
            for (JsonElement elem : elements) {
                JsonObject box = elem.getAsJsonObject();
                JsonArray from = box.getAsJsonArray("from");
                JsonArray to = box.getAsJsonArray("to");
                double x0 = from.get(0).getAsDouble();
                double y0 = from.get(1).getAsDouble();
                double z0 = from.get(2).getAsDouble();
                double x1 = to.get(0).getAsDouble();
                double y1 = to.get(1).getAsDouble();
                double z1 = to.get(2).getAsDouble();

                assertTrue(y0 >= 6.0D && y1 <= 10.0D, "axial thickness must stay inside [6..10] casing cutout");
                for (double x : new double[] { x0, x1 }) {
                    for (double z : new double[] { z0, z1 }) {
                        double dx = x - 8.0D;
                        double dz = z - 8.0D;
                        double r = Math.hypot(dx, dz);
                        if (r > maxRadius) {
                            maxRadius = r;
                        }
                    }
                }
            }
            // 套壳方块内壁位于 [0.05..15.95]（距中心 7.95px）；齿尖旋转最大半径必须 < 7.95px
            assertTrue(maxRadius > 7.5D, "cogwheel teeth should still fill the casing window visually: " + maxRadius);
            assertTrue(maxRadius < 7.95D,
                    "all rotating corners must stay strictly inside 7.95px inner casing wall (got " + maxRadius + ")");
        }
    }

    @Test
    void copycatParticleResolverHandlesNullAndHeadlessSafely() {
        assertTrue(CopycatParticleResolver.RESOLVE_DISGUISE);
        assertNull(CopycatParticleResolver.resolveDisguise(null, null, null));
        assertNull(CopycatParticleResolver.copycatBaseFallbackState(),
                "headless JUnit without ModList returns null safely");
    }
}
