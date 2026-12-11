package dimblend.experience.compat.sable;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.advancement.DblAdvancements;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 「回到未来」的纯逻辑与数据契约：阈值边界（39.4 严格大于、NaN/无穷、三维斜向）走纯函数，
 * 进度 JSON 与中英文文案走 classpath 资源解析，不需要启动 Minecraft。
 */
class SableSpeedAdvancementTest {

    private static final String ADVANCEMENT_PATH =
            "data/dimblend_experience/advancement/dbl/back_to_the_future.json";
    private static final String ZH_CN_PATH = "assets/dimblend_experience/lang/zh_cn.json";
    private static final String EN_US_PATH = "assets/dimblend_experience/lang/en_us.json";

    @Test
    void thresholdIsStrictlyAbove39Point4MetersPerSecond() {
        assertFalse(SableSpeedAdvancement.exceedsThreshold(0.0D), "0 m/s is far below the threshold");
        assertFalse(SableSpeedAdvancement.exceedsThreshold(39.3999D), "39.3999 m/s must stay below");
        assertFalse(SableSpeedAdvancement.exceedsThreshold(39.4D), "39.4 m/s itself must not unlock (strict >)");
        assertTrue(SableSpeedAdvancement.exceedsThreshold(39.4001D), "39.4001 m/s is above the threshold");
        assertTrue(SableSpeedAdvancement.exceedsThreshold(40.0D), "40 m/s is above the threshold");
        assertTrue(SableSpeedAdvancement.exceedsThreshold(88.0D), "the sky is the limit");
        assertFalse(SableSpeedAdvancement.exceedsThreshold(-40.0D), "a negative speed is never above the threshold");
    }

    @Test
    void thresholdRejectsNonFiniteSpeeds() {
        assertFalse(SableSpeedAdvancement.exceedsThreshold(Double.NaN), "NaN must never unlock");
        assertFalse(SableSpeedAdvancement.exceedsThreshold(Double.POSITIVE_INFINITY),
                "an infinite reading must never unlock");
        assertFalse(SableSpeedAdvancement.exceedsThreshold(Double.NEGATIVE_INFINITY),
                "negative infinity must never unlock");
    }

    @Test
    void threeDimensionalVelocityUsesItsMagnitude() {
        // 23 * sqrt(3) = 39.837 m/s：每个分量都低于阈值，合成的模长却已过线。
        assertTrue(SableSpeedAdvancement.exceedsThreshold(23.0D, 23.0D, 23.0D),
                "a diagonal 39.837 m/s body must unlock");
        assertFalse(SableSpeedAdvancement.exceedsThreshold(22.0D, 22.0D, 22.0D),
                "22 * sqrt(3) = 38.105 m/s stays below the threshold");
        assertFalse(SableSpeedAdvancement.exceedsThreshold(39.0D, 0.0D, 0.0D), "39 m/s along X stays below");
        assertTrue(SableSpeedAdvancement.exceedsThreshold(0.0D, -40.0D, 0.0D),
                "the magnitude ignores the sign of each component");
        assertFalse(SableSpeedAdvancement.exceedsThreshold(Double.NaN, 0.0D, 0.0D),
                "a NaN component must never unlock");
        assertFalse(SableSpeedAdvancement.exceedsThreshold(Double.POSITIVE_INFINITY, 0.0D, 0.0D),
                "an infinite component must never unlock");
    }

    @Test
    void advancementJsonKeepsParentFrameAndHiddenContract() throws IOException {
        JsonObject root = readResourceJson(ADVANCEMENT_PATH);

        assertEquals(DblAdvancements.ROOT_ID.toString(), root.get("parent").getAsString());
        assertFalse(root.has("neoforge:conditions"), "the DBL challenge loads without simulated");

        JsonObject display = root.getAsJsonObject("display");
        assertNotNull(display, "display section is required for the DBL challenge");
        assertEquals("challenge", display.get("frame").getAsString(), "史诗类成就 = challenge frame");
        assertFalse(display.get("hidden").getAsBoolean(), "the advancement is visible before unlocking");
        assertTrue(display.get("show_toast").getAsBoolean(), "unlocking must show a toast");
        assertTrue(display.get("announce_to_chat").getAsBoolean(), "unlocking must announce in chat");
        assertEquals("advancement.dimblend_experience.dbl.back_to_the_future.title",
                display.getAsJsonObject("title").get("translate").getAsString());
        assertEquals("advancement.dimblend_experience.dbl.back_to_the_future.desc",
                display.getAsJsonObject("description").get("translate").getAsString());
        assertEquals("minecraft:clock", display.getAsJsonObject("icon").get("id").getAsString(),
                "the icon is the DeLorean time machine clock");

        JsonObject criteria = root.getAsJsonObject("criteria");
        assertNotNull(criteria, "criteria is required");
        assertEquals(Set.of(SableSpeedAdvancement.CRITERION_KEY), criteria.keySet(),
                "the runtime awards exactly this criterion key");
        assertEquals("minecraft:impossible", criteria.getAsJsonObject(SableSpeedAdvancement.CRITERION_KEY)
                .get("trigger").getAsString(), "only the server-side award may complete it");

        assertFalse(root.has("requirements"), "the default requirements cover the sole criterion");
    }

    @Test
    void advancementIdMatchesTheShippedResourcePath() {
        assertEquals("dimblend_experience", SableSpeedAdvancement.ADVANCEMENT_ID.getNamespace());
        assertEquals("dbl/back_to_the_future", SableSpeedAdvancement.ADVANCEMENT_ID.getPath());
        assertEquals(DblAdvancements.BACK_TO_THE_FUTURE, SableSpeedAdvancement.ADVANCEMENT_ID);
        assertEquals(DblAdvancements.CRITERION_REACH_88_MPH, SableSpeedAdvancement.CRITERION_KEY);
        assertEquals("data/" + SableSpeedAdvancement.ADVANCEMENT_ID.getNamespace() + "/advancement/"
                + SableSpeedAdvancement.ADVANCEMENT_ID.getPath() + ".json", ADVANCEMENT_PATH);
    }

    @Test
    void isPlayerEligibleRequiresALiveNonSpectatorPlayer() {
        // die() 不会立刻把人从座位里摘下来：死亡乘客必须被资格判定挡住，否则会按载具速度误发。
        assertTrue(SableSpeedAdvancement.isPlayerEligible(true, false), "a live survival player is eligible");
        assertFalse(SableSpeedAdvancement.isPlayerEligible(false, false), "a dead rider must never unlock");
        assertFalse(SableSpeedAdvancement.isPlayerEligible(true, true), "a spectator must never unlock");
        assertFalse(SableSpeedAdvancement.isPlayerEligible(false, true),
                "a dead spectator must never unlock either");
    }

    @Test
    void chineseLangCarriesTheExactMovieLine() throws IOException {
        JsonObject zh = readResourceJson(ZH_CN_PATH);
        assertEquals("回到未来", zh.get("advancement.dimblend_experience.dbl.back_to_the_future.title").getAsString());
        assertEquals("当这宝贝达到88英里每小时……",
                zh.get("advancement.dimblend_experience.dbl.back_to_the_future.desc").getAsString());
    }

    @Test
    void englishLangCarriesTheExactMovieLine() throws IOException {
        JsonObject en = readResourceJson(EN_US_PATH);
        assertEquals("Back to the Future", en.get("advancement.dimblend_experience.dbl.back_to_the_future.title").getAsString());
        assertEquals("When this baby hits 88 miles per hour...",
                en.get("advancement.dimblend_experience.dbl.back_to_the_future.desc").getAsString());
    }

    private static JsonObject readResourceJson(String resourcePath) throws IOException {
        try (InputStream stream = SableSpeedAdvancementTest.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertNotNull(stream, "Missing classpath resource: " + resourcePath);
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
    }
}
