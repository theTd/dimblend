package dimblend.experience.compat.tacz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * TaCZ 弹药响度（批次 1220，Q7 = raw_tooltip_half_then_cap）纯函数规则 + 三语 tooltip 键契约。
 */
class TaczAmmoLoudnessRulesTest {

    private static final String TOOLTIP_KEY = "tooltip.dimblend_experience.ammo_loudness";

    @Test
    void rawLoudnessMatchesTheLiveGunpackRecipes() {
        // 玩家点名的三例：.45 = 43、.308 = 107、.50BMG = 534。
        assertEquals(43, TaczAmmoLoudnessRules.rawLoudness(2, 30), "tacz:45acp 2/30");
        assertEquals(107, TaczAmmoLoudnessRules.rawLoudness(10, 60), "tacz:308 10/60");
        assertEquals(534, TaczAmmoLoudnessRules.rawLoudness(20, 24), "tacz:50bmg 20/24");
        // 测试简报点名的另外两例：12g = 214、rpg_rocket = 2560。
        assertEquals(214, TaczAmmoLoudnessRules.rawLoudness(6, 18), "tacz:12g 6/18");
        assertEquals(2560, TaczAmmoLoudnessRules.rawLoudness(12, 3), "tacz:rpg_rocket 12/3");
    }

    @Test
    void rawLoudnessCoversEveryDefaultPackAndCreateArmorerRecipe() {
        // tacz_default_gun 24 条（factpack-r3 A4 表格）。
        int[][] defaultPack = {
                {6, 18, 214}, {2, 100, 13}, {10, 60, 107}, {6, 32, 120}, {8, 18, 285}, {6, 48, 80},
                {9, 6, 960}, {7, 36, 125}, {2, 30, 43}, {2, 48, 27}, {10, 32, 200}, {7, 36, 125},
                {20, 24, 534}, {3, 45, 43}, {3, 45, 43}, {2, 48, 27}, {3, 40, 48}, {5, 40, 80},
                {2, 45, 29}, {3, 35, 55}, {8, 60, 86}, {6, 48, 80}, {2, 50, 26}, {12, 3, 2560}};
        for (int[] row : defaultPack) {
            assertEquals(row[2], TaczAmmoLoudnessRules.rawLoudness(row[0], row[1]),
                    "gunpowder=" + row[0] + " output=" + row[1]);
        }
        // Create Armorer 5 条（火药材料是空标签 #forge:gunpowder，但数量仍按配方 count 计）。
        int[][] armorer = {{12, 12, 640}, {2, 60, 22}, {2, 8, 160}, {3, 32, 60}, {3, 60, 32}};
        for (int[] row : armorer) {
            assertEquals(row[2], TaczAmmoLoudnessRules.rawLoudness(row[0], row[1]),
                    "create_armorer gunpowder=" + row[0] + " output=" + row[1]);
        }
    }

    @Test
    void integerFormulaIsExactlyTheCeilFloatFormula() {
        for (int gunpowder = 1; gunpowder <= 40; gunpowder++) {
            for (int output = 1; output <= 100; output++) {
                int expected = (int) Math.ceil(((gunpowder * 10.0D) / output) * 64.0D);
                assertEquals(expected, TaczAmmoLoudnessRules.rawLoudness(gunpowder, output),
                        "g=" + gunpowder + " o=" + output);
            }
        }
    }

    @Test
    void rawLoudnessIsZeroWhenGunpowderOrOutputIsNonPositive() {
        assertEquals(0, TaczAmmoLoudnessRules.rawLoudness(0, 30), "0 gunpowder -> 0 (melee_weapon 口径)");
        assertEquals(0, TaczAmmoLoudnessRules.rawLoudness(-1, 30));
        assertEquals(0, TaczAmmoLoudnessRules.rawLoudness(2, 0));
        assertEquals(0, TaczAmmoLoudnessRules.rawLoudness(2, -5));
        assertEquals(0, TaczAmmoLoudnessRules.rawLoudness(0, 0));
    }

    @Test
    void silencerHalvesWithCeil() {
        assertEquals(534, TaczAmmoLoudnessRules.postSilencer(534, false));
        assertEquals(267, TaczAmmoLoudnessRules.postSilencer(534, true));
        assertEquals(43, TaczAmmoLoudnessRules.postSilencer(43, false));
        assertEquals(22, TaczAmmoLoudnessRules.postSilencer(43, true), "21.5 -> ceil 22");
        assertEquals(7, TaczAmmoLoudnessRules.postSilencer(13, true), "6.5 -> ceil 7");
        assertEquals(40, TaczAmmoLoudnessRules.postSilencer(80, true));
        assertEquals(54, TaczAmmoLoudnessRules.postSilencer(107, true), "53.5 -> ceil 54");
        assertEquals(107, TaczAmmoLoudnessRules.postSilencer(107, false));
        assertEquals(0, TaczAmmoLoudnessRules.postSilencer(0, true));
        assertEquals(0, TaczAmmoLoudnessRules.postSilencer(-5, false));
    }

    @Test
    void effectiveRadiusHalvesFirstThenCapsAtOneHundredTwentyEight() {
        // Q7 锁定顺序：postSilencer = ceil(raw*50%)（消音时），再 min(…, 128)。
        assertEquals(43, TaczAmmoLoudnessRules.effectiveRadius(43, false));
        assertEquals(22, TaczAmmoLoudnessRules.effectiveRadius(43, true));
        assertEquals(125, TaczAmmoLoudnessRules.effectiveRadius(125, false));
        assertEquals(128, TaczAmmoLoudnessRules.effectiveRadius(128, false));
        assertEquals(534, TaczAmmoLoudnessRules.rawLoudness(20, 24));
        assertEquals(128, TaczAmmoLoudnessRules.effectiveRadius(534, false), "534 -> cap 128");
        assertEquals(128, TaczAmmoLoudnessRules.effectiveRadius(534, true), "ceil(534*50%)=267 -> cap 128");
        assertEquals(100, TaczAmmoLoudnessRules.postSilencer(200, true));
        assertEquals(100, TaczAmmoLoudnessRules.effectiveRadius(200, true), "200*50%=100 < 128, no cap");
        assertEquals(128, TaczAmmoLoudnessRules.effectiveRadius(2560, false));
        assertEquals(128, TaczAmmoLoudnessRules.effectiveRadius(2560, true));
        assertEquals(100, TaczAmmoLoudnessRules.effectiveRadius(200, true));
        assertEquals(7, TaczAmmoLoudnessRules.effectiveRadius(13, true));
        assertEquals(0, TaczAmmoLoudnessRules.effectiveRadius(0, false));
    }

    @Test
    void onlyUnsilencedShotsAboveOneHundredTwentyEightTriggerNeutralAggro() {
        assertTrue(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(534, false), ".50BMG unsilenced");
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(534, true), "silenced never triggers");
        assertTrue(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(2560, false), "rpg_rocket unsilenced");
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(2560, true), "silenced rocket (1280) never triggers");
        assertTrue(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(214, false), "12g");
        assertTrue(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(129, false));
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(128, false), "exactly 128 does not trigger");
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(125, false), ".45_70 / .50ae");
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(107, false), ".308");
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(43, false), ".45");
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(200, true), "silenced .500mag");
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(0, false));
    }

    @Test
    void scaledRawLoudnessAtDefaultFiftyPercentMatchesAgreedExamples() {
        assertEquals(50, TaczAmmoLoudnessRules.DEFAULT_LOUDNESS_PERCENT);
        assertEquals(0, TaczAmmoLoudnessRules.MIN_LOUDNESS_PERCENT);
        assertEquals(200, TaczAmmoLoudnessRules.MAX_LOUDNESS_PERCENT);

        // Handoff Q4 verification table at default 50%:
        assertEquals(22, TaczAmmoLoudnessRules.scaledRawLoudness(43, 50), ".45 at 50% -> ceil(21.5)=22");
        assertEquals(54, TaczAmmoLoudnessRules.scaledRawLoudness(107, 50), ".308 at 50% -> ceil(53.5)=54");
        assertEquals(107, TaczAmmoLoudnessRules.scaledRawLoudness(214, 50), "12g at 50% -> exact 107");
        assertEquals(267, TaczAmmoLoudnessRules.scaledRawLoudness(534, 50), ".50BMG at 50% -> exact 267");
        assertEquals(1280, TaczAmmoLoudnessRules.scaledRawLoudness(2560, 50), "rpg_rocket at 50% -> exact 1280");

        // Boundary percents & clamping:
        assertEquals(0, TaczAmmoLoudnessRules.scaledRawLoudness(534, 0), "0% disables loudness");
        assertEquals(0, TaczAmmoLoudnessRules.scaledRawLoudness(534, -25), "negative clamps to 0%");
        assertEquals(534, TaczAmmoLoudnessRules.scaledRawLoudness(534, 100), "100% identity");
        assertEquals(1068, TaczAmmoLoudnessRules.scaledRawLoudness(534, 200), "200% doubles raw loudness");
        assertEquals(1068, TaczAmmoLoudnessRules.scaledRawLoudness(534, 500), ">200% clamps to 200%");
        assertEquals(1, TaczAmmoLoudnessRules.scaledRawLoudness(1, 1), "ceil(0.01)=1");
        assertEquals(1, TaczAmmoLoudnessRules.scaledRawLoudness(100, 1), "exact 1");
        assertEquals(0, TaczAmmoLoudnessRules.scaledRawLoudness(0, 50));
        assertEquals(0, TaczAmmoLoudnessRules.scaledRawLoudness(-10, 50));
        assertEquals(Integer.MAX_VALUE, TaczAmmoLoudnessRules.scaledRawLoudness(Integer.MAX_VALUE, 200),
                "no int overflow on huge raw loudness");
    }

    @Test
    void silencerAppliesOnlyInOpenAirAndScaledOrderAppliesBeforeCap() {
        // Q2: silencer halves loudness ONLY in open air (openAir == true); indoors it has no effect.
        assertEquals(11, TaczAmmoLoudnessRules.postSilencer(22, true, true), "open air silenced");
        assertEquals(22, TaczAmmoLoudnessRules.postSilencer(22, true, false), "indoors silenced -> unchanged");
        assertEquals(22, TaczAmmoLoudnessRules.postSilencer(22, false, true), "open air unsilenced");
        assertEquals(22, TaczAmmoLoudnessRules.postSilencer(22, false, false), "indoors unsilenced");

        // Full pipeline at default 50% (raw -> scaled -> open-air silencer -> cap 128):
        // .45 (43 -> 22): open-air silenced 11, indoors silenced 22.
        assertEquals(22, TaczAmmoLoudnessRules.effectiveRadius(43, 50, false, true));
        assertEquals(11, TaczAmmoLoudnessRules.effectiveRadius(43, 50, true, true));
        assertEquals(22, TaczAmmoLoudnessRules.effectiveRadius(43, 50, true, false));

        // 12g (214 -> 107 <= 128): no longer triggers distant neutral aggro at 50%!
        assertEquals(107, TaczAmmoLoudnessRules.effectiveRadius(214, 50, false, true));
        assertEquals(54, TaczAmmoLoudnessRules.effectiveRadius(214, 50, true, true));
        assertEquals(107, TaczAmmoLoudnessRules.effectiveRadius(214, 50, true, false));
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(214, 50, false, true));
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(214, 50, false, false));

        // .50BMG (534 -> 267 > 128): still caps at 128 and keeps distant neutral aggro unsilenced,
        // open-air silencer suppresses distant neutral aggro, indoors silencer does NOT suppress it.
        assertEquals(128, TaczAmmoLoudnessRules.effectiveRadius(534, 50, false, true));
        assertEquals(128, TaczAmmoLoudnessRules.effectiveRadius(534, 50, true, true), "ceil(267/2)=134 -> cap 128");
        assertEquals(128, TaczAmmoLoudnessRules.effectiveRadius(534, 50, true, false));
        assertTrue(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(534, 50, false, true));
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(534, 50, true, true),
                "open air silencer suppresses distant neutral aggro");
        assertTrue(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(534, 50, false, false));
        assertTrue(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(534, 50, true, false),
                "indoors silencer does NOT suppress distant neutral aggro");

        // 0% multiplier -> zero radius and never triggers distant neutral aggro.
        assertEquals(0, TaczAmmoLoudnessRules.effectiveRadius(2560, 0, false, true));
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(2560, 0, false, true));
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(2560, 0, false, false));

        // 200% multiplier pushes .308 (107 -> 214 > 128) across the distant neutral threshold.
        assertEquals(128, TaczAmmoLoudnessRules.effectiveRadius(107, 200, false, true));
        assertEquals(107, TaczAmmoLoudnessRules.effectiveRadius(107, 200, true, true));
        assertTrue(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(107, 200, false, true));
        assertFalse(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(107, 200, true, true));
        assertTrue(TaczAmmoLoudnessRules.triggersNearestNeutralAggro(107, 200, true, false));
    }

    @Test
    void gunpowderTagPathMatchesBothConventionAndEmptyForgeTags() {
        assertTrue(TaczAmmoLoudnessRules.isGunpowderTagPath("gunpowder"), "#forge:gunpowder (empty tag)");
        assertTrue(TaczAmmoLoudnessRules.isGunpowderTagPath("gunpowders"), "#c:gunpowders");
        assertTrue(TaczAmmoLoudnessRules.isGunpowderTagPath("GunPowder"));
        assertTrue(TaczAmmoLoudnessRules.isGunpowderTagPath("my_gunpowder_tag"));
        assertFalse(TaczAmmoLoudnessRules.isGunpowderTagPath("ingots"));
        assertFalse(TaczAmmoLoudnessRules.isGunpowderTagPath(""));
        assertFalse(TaczAmmoLoudnessRules.isGunpowderTagPath(null));
    }

    @Test
    void gunpowderUnitsCountsItemMatchOrEmptyTagByName() {
        // 普通标签 c:gunpowders → ingredient.test(gunpowder) == true。
        assertEquals(2, TaczAmmoLoudnessRules.gunpowderUnits(2, true, List.of()));
        // 空标签 #forge:gunpowder：物品测试 false（整合包里无人定义该标签），按标签路径仍识别。
        assertEquals(2, TaczAmmoLoudnessRules.gunpowderUnits(2, false, List.of("gunpowder")));
        assertEquals(12, TaczAmmoLoudnessRules.gunpowderUnits(12, false, List.of("gunpowder")));
        // 非火药标签且物品不匹配 → 0。
        assertEquals(0, TaczAmmoLoudnessRules.gunpowderUnits(5, false, List.of("ingots", "dusts")));
        assertEquals(0, TaczAmmoLoudnessRules.gunpowderUnits(5, false, List.of()));
        assertEquals(0, TaczAmmoLoudnessRules.gunpowderUnits(5, false, null));
        // 数量非正 → 0。
        assertEquals(0, TaczAmmoLoudnessRules.gunpowderUnits(0, true, List.of("gunpowder")));
        assertEquals(0, TaczAmmoLoudnessRules.gunpowderUnits(-3, true, List.of()));
        // 同一配方多火药项求和。
        assertEquals(5, TaczAmmoLoudnessRules.totalGunpowder(2, 0, 3, -4));
        assertEquals(0, TaczAmmoLoudnessRules.totalGunpowder());
        assertEquals(0, TaczAmmoLoudnessRules.totalGunpowder((int[]) null));
    }

    @Test
    void duplicateRecipesForOneAmmoKeepTheLoudest() {
        assertEquals(107, TaczAmmoLoudnessRules.mergeRecipeLoudness(43, 107));
        assertEquals(107, TaczAmmoLoudnessRules.mergeRecipeLoudness(107, 43));
        assertEquals(43, TaczAmmoLoudnessRules.mergeRecipeLoudness(43, 43));
        assertEquals(0, TaczAmmoLoudnessRules.mergeRecipeLoudness(-1, 0));
    }

    @Test
    void registryDegradesSafelyWhenManagerOrStackIsMissing() {
        TaczAmmoLoudnessRegistry.invalidate();
        assertFalse(TaczAmmoLoudnessRegistry.isTaczAmmo(null));
        assertNull(TaczAmmoLoudnessRegistry.ammoIdOf(null));
        assertEquals(0, TaczAmmoLoudnessRegistry.rawLoudnessFor(null, null));
        assertTrue(TaczAmmoLoudnessRegistry.tableFor(null).isEmpty());
    }

    @Test
    void tooltipKeyExistsInAllThreeLocalesWithLockedText() throws IOException {
        assertEquals("响度等级:%s", localized(TOOLTIP_KEY, "zh_cn"));
        assertEquals("響度等級:%s", localized(TOOLTIP_KEY, "zh_tw"));
        assertEquals("Loudness Level:%s", localized(TOOLTIP_KEY, "en_us"));
        String en = localized(TOOLTIP_KEY, "en_us");
        assertFalse(en.codePoints().anyMatch(cp -> cp >= 0x4E00 && cp <= 0x9FFF), "en_us 不能含 CJK");
        assertEquals("响度等级:534", String.format(localized(TOOLTIP_KEY, "zh_cn"), 534));
        assertEquals("Loudness Level:534", String.format(en, 534));
    }

    private static String localized(String key, String locale) throws IOException {
        String path = "assets/dimblend_experience/lang/" + locale + ".json";
        try (InputStream stream = TaczAmmoLoudnessRulesTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(stream, "classpath 上找不到 " + path);
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                assertTrue(json.has(key), path + " 缺 " + key);
                return json.get(key).getAsString();
            }
        }
    }
}