package dimblend.experience.exploration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.exploration.CharmOfKeepingRules.DeathProtectionKind;
import dimblend.experience.exploration.CharmOfKeepingRules.ProtectionCandidate;
import dimblend.experience.exploration.CharmOfKeepingRules.ProtectionPriority;
import dimblend.experience.exploration.CharmOfKeepingRules.SlotLocation;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 暮色森林保管符咒 I/II/III 重做与死亡保护 UI 顺位的纯单测 + 契约测试。 */
class CharmOfKeepingRulesTest {

    @Test
    void deathProtectionKindsMatchSpec() {
        assertFalse(DeathProtectionKind.NONE.preservesExperience());
        assertFalse(DeathProtectionKind.NONE.preservesMaxHealth());
        assertFalse(DeathProtectionKind.NONE.producesTotemPowder());

        assertTrue(DeathProtectionKind.CHARM_OF_KEEPING_1.preservesExperience());
        assertFalse(DeathProtectionKind.CHARM_OF_KEEPING_1.preservesMaxHealth());
        assertFalse(DeathProtectionKind.CHARM_OF_KEEPING_1.producesTotemPowder());

        assertTrue(DeathProtectionKind.CHARM_OF_KEEPING_2.preservesExperience());
        assertTrue(DeathProtectionKind.CHARM_OF_KEEPING_2.preservesMaxHealth());
        assertFalse(DeathProtectionKind.CHARM_OF_KEEPING_2.producesTotemPowder());

        assertTrue(DeathProtectionKind.BACKPACK_TOTEM.preservesExperience());
        assertTrue(DeathProtectionKind.BACKPACK_TOTEM.preservesMaxHealth());
        assertTrue(DeathProtectionKind.BACKPACK_TOTEM.producesTotemPowder());
    }

    @Test
    void lockedPlayerDecisionsAreActive() {
        assertEquals(ProtectionPriority.TOTEM_CHARM2_CHARM1, CharmOfKeepingRules.ACTIVE_PRIORITY);
        assertFalse(CharmOfKeepingRules.PRESERVE_REGIONAL_COCKTAIL_ON_CHARM2);
    }

    @Test
    void uiVerticalOrderWinsFirstAndOption2BreaksSameRowTies() {
        // 1. Curios charm 栏：靠上的槽位（0）无条件优先于靠下的槽位（1）
        ProtectionCandidate charm2Top = new ProtectionCandidate(
                DeathProtectionKind.CHARM_OF_KEEPING_2, SlotLocation.CHARM_SLOT, 0);
        ProtectionCandidate totemLower = new ProtectionCandidate(
                DeathProtectionKind.BACKPACK_TOTEM, SlotLocation.CHARM_SLOT, 1);
        assertTrue(CharmOfKeepingRules.compareCandidates(
                charm2Top, totemLower, ProtectionPriority.TOTEM_CHARM2_CHARM1) < 0);

        ProtectionCandidate totemTop = new ProtectionCandidate(
                DeathProtectionKind.BACKPACK_TOTEM, SlotLocation.CHARM_SLOT, 0);
        ProtectionCandidate charm1Lower = new ProtectionCandidate(
                DeathProtectionKind.CHARM_OF_KEEPING_1, SlotLocation.CHARM_SLOT, 1);
        assertTrue(CharmOfKeepingRules.compareCandidates(
                totemTop, charm1Lower, ProtectionPriority.TOTEM_CHARM2_CHARM1) < 0);

        // 2. 主背包视觉行：第 1 排（9..17） > 第 2 排（18..26） > 第 3 排（27..35） > 快捷栏（0..8）
        assertEquals(0, CharmOfKeepingRules.mainInventoryVisualRow(9));
        assertEquals(0, CharmOfKeepingRules.mainInventoryVisualRow(17));
        assertEquals(1, CharmOfKeepingRules.mainInventoryVisualRow(18));
        assertEquals(2, CharmOfKeepingRules.mainInventoryVisualRow(27));
        assertEquals(3, CharmOfKeepingRules.mainInventoryVisualRow(0));
        assertEquals(3, CharmOfKeepingRules.mainInventoryVisualRow(8));

        // 2 级保管符咒在背包最上排（slot 12），图腾在底部快捷栏（slot 0） -> 2 级靠上优先消耗
        ProtectionCandidate charm2Row0 = new ProtectionCandidate(
                DeathProtectionKind.CHARM_OF_KEEPING_2, SlotLocation.MAIN_INVENTORY, 12);
        ProtectionCandidate totemHotbar = new ProtectionCandidate(
                DeathProtectionKind.BACKPACK_TOTEM, SlotLocation.MAIN_INVENTORY, 0);
        assertTrue(CharmOfKeepingRules.compareCandidates(
                charm2Row0, totemHotbar, ProtectionPriority.TOTEM_CHARM2_CHARM1) < 0);

        // 3. 同一行并列时走选项 2（图腾 -> 2 级 -> 1 级），即便图腾在该行更靠右
        ProtectionCandidate charm1Row0Left = new ProtectionCandidate(
                DeathProtectionKind.CHARM_OF_KEEPING_1, SlotLocation.MAIN_INVENTORY, 9);
        ProtectionCandidate charm2Row0Mid = new ProtectionCandidate(
                DeathProtectionKind.CHARM_OF_KEEPING_2, SlotLocation.MAIN_INVENTORY, 13);
        ProtectionCandidate totemRow0Right = new ProtectionCandidate(
                DeathProtectionKind.BACKPACK_TOTEM, SlotLocation.MAIN_INVENTORY, 17);
        List<ProtectionCandidate> sameRow = new ArrayList<>(List.of(charm1Row0Left, charm2Row0Mid, totemRow0Right));
        sameRow.sort((a, b) -> CharmOfKeepingRules.compareCandidates(a, b, ProtectionPriority.TOTEM_CHARM2_CHARM1));
        assertEquals(List.of(totemRow0Right, charm2Row0Mid, charm1Row0Left), sameRow);

        // 4. 跨区：Curios 栏 > 副手（保管符咒） > 主背包
        ProtectionCandidate charm1Offhand = new ProtectionCandidate(
                DeathProtectionKind.CHARM_OF_KEEPING_1, SlotLocation.OFFHAND, 0);
        assertTrue(CharmOfKeepingRules.compareCandidates(
                totemLower, charm1Offhand, ProtectionPriority.TOTEM_CHARM2_CHARM1) < 0);
        assertTrue(CharmOfKeepingRules.compareCandidates(
                charm1Offhand, charm2Row0, ProtectionPriority.TOTEM_CHARM2_CHARM1) < 0);
    }

    @Test
    void priorityOrderingSelectsSingleWinnerWithoutDoubleConsumption() {
        assertEquals(DeathProtectionKind.BACKPACK_TOTEM,
                CharmOfKeepingRules.chooseDeathProtection(
                        ProtectionPriority.TOTEM_CHARM2_CHARM1, true, true, true));
        assertEquals(DeathProtectionKind.CHARM_OF_KEEPING_2,
                CharmOfKeepingRules.chooseDeathProtection(
                        ProtectionPriority.TOTEM_CHARM2_CHARM1, true, false, true));
        assertEquals(DeathProtectionKind.CHARM_OF_KEEPING_1,
                CharmOfKeepingRules.chooseDeathProtection(
                        ProtectionPriority.TOTEM_CHARM2_CHARM1, false, false, true));
        assertEquals(DeathProtectionKind.NONE,
                CharmOfKeepingRules.chooseDeathProtection(
                        ProtectionPriority.TOTEM_CHARM2_CHARM1, false, false, false));

        assertFalse(CharmOfKeepingRules.shouldPreserveRegionalCocktail(
                DeathProtectionKind.CHARM_OF_KEEPING_2, false));
        assertTrue(CharmOfKeepingRules.shouldPreserveRegionalCocktail(
                DeathProtectionKind.CHARM_OF_KEEPING_2, true));
        assertFalse(CharmOfKeepingRules.shouldPreserveRegionalCocktail(
                DeathProtectionKind.CHARM_OF_KEEPING_1, true));
    }

    @Test
    void charm3ConvertsToFourCharm2WithOverflowSafety() {
        assertEquals(0, CharmOfKeepingRules.convertCharm3Count(-5));
        assertEquals(0, CharmOfKeepingRules.convertCharm3Count(0));
        assertEquals(4, CharmOfKeepingRules.convertCharm3Count(1));
        assertEquals(16, CharmOfKeepingRules.convertCharm3Count(4));
        assertEquals(256, CharmOfKeepingRules.convertCharm3Count(64));
        assertEquals(Integer.MAX_VALUE, CharmOfKeepingRules.convertCharm3Count(Integer.MAX_VALUE));
    }

    @Test
    void charmLangKeysAndMixinRegistrationExist() throws IOException {
        for (String lang : List.of("zh_cn.json", "zh_tw.json", "en_us.json")) {
            Path p = Path.of("src/main/resources/assets/dimblend_experience/lang", lang);
            JsonObject obj = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
            assertTrue(obj.has("item.dimblend_experience.supplement.charm_of_keeping_1"), lang);
            assertTrue(obj.has("item.dimblend_experience.supplement.charm_of_keeping_2"), lang);
            assertTrue(obj.has("item.dimblend_experience.supplement.charm_of_keeping_3"), lang);
            String desc1 = obj.get("item.dimblend_experience.supplement.charm_of_keeping_1").getAsString();
            String desc2 = obj.get("item.dimblend_experience.supplement.charm_of_keeping_2").getAsString();
            assertFalse(desc1.contains("不再保留物品") || desc1.contains("不再保存物品") || desc1.contains("no longer keeps items"),
                    lang + " charm_of_keeping_1 must omit no-longer-keeps-items suffix: " + desc1);
            assertFalse(desc2.contains("不再保留物品") || desc2.contains("不再保存物品") || desc2.contains("no longer keeps items"),
                    lang + " charm_of_keeping_2 must omit no-longer-keeps-items suffix: " + desc2);
        }
        JsonObject zhCn = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/assets/dimblend_experience/lang/zh_cn.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        assertEquals("死亡时消耗，保留全部经验",
                zhCn.get("item.dimblend_experience.supplement.charm_of_keeping_1").getAsString());
        assertEquals("死亡时消耗，保留全部经验和生命值上限",
                zhCn.get("item.dimblend_experience.supplement.charm_of_keeping_2").getAsString());
        String mixinsJson = Files.readString(
                Path.of("src/main/resources/dimblend_experience.mixins.json"), StandardCharsets.UTF_8);
        assertTrue(mixinsJson.contains("\"compat.twilightforest.TwilightCharmOfKeepingMixin\""));
        String pluginSource = Files.readString(
                Path.of("src/main/java/dimblend/experience/mixin/DimBlendMixinPlugin.java"), StandardCharsets.UTF_8);
        assertTrue(pluginSource.contains("TwilightCharmOfKeepingMixin"));
        assertTrue(pluginSource.contains("twilightforest.events.CharmEvents"));
    }
}
