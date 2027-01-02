package dimblend.experience.compat.cdg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dimblend.experience.client.cdg.SilencerTooltipRules;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 小型 / 模块化柴油机消音器「排气受阻」与消音器 Shift 第二行描述的单测。 */
class CdgSilencerExhaustRulesTest {

    @Test
    void freshStartAndRestartWithSilencerStallsAt16RpmUntilRemoved() {
        // 1) 从停机态带消音器首次启动 -> 进入排气受阻
        boolean blocked = CdgSilencerExhaustRules.nextExhaustBlockedState(false, false, 0, true, true);
        assertTrue(blocked);
        assertFalse(CdgSilencerExhaustRules.shouldAdvanceRamp(blocked));
        assertEquals(16.0F, CdgSilencerExhaustRules.clampedBlockedSpeed(96.0F));
        assertEquals(12.0F, CdgSilencerExhaustRules.clampedBlockedSpeed(12.0F));

        // 2) 维持运转且消音器未卸 -> 保持受阻
        blocked = CdgSilencerExhaustRules.nextExhaustBlockedState(true, true, 0, true, true);
        assertTrue(blocked);

        // 3) 手动移除消音器 -> 立刻恢复正常、允许继续爬梯
        blocked = CdgSilencerExhaustRules.nextExhaustBlockedState(true, true, 0, true, false);
        assertFalse(blocked);
        assertTrue(CdgSilencerExhaustRules.shouldAdvanceRamp(blocked));

        // 4) 恢复正常后运转中再次装上消音器 -> 不会立刻卡死
        blocked = CdgSilencerExhaustRules.nextExhaustBlockedState(false, true, 80, true, true);
        assertFalse(blocked);

        // 5) 停机后解除受阻并复位，再带消音器重启 -> 再次进入排气受阻
        blocked = CdgSilencerExhaustRules.nextExhaustBlockedState(false, true, 80, false, true);
        assertFalse(blocked);
        blocked = CdgSilencerExhaustRules.nextExhaustBlockedState(false, false, 0, true, true);
        assertTrue(blocked);
    }

    @Test
    void legacyRunningSaveWithPositiveRampTicksDoesNotFalselyStall() {
        // 老存档缺失 wasRunning 字段读出 false，但 rampTicks > 0 说明本来在正常运转
        assertFalse(CdgSilencerExhaustRules.isStartingFromStopped(false, 400));
        assertFalse(CdgSilencerExhaustRules.nextExhaustBlockedState(false, false, 400, true, true));
    }

    @Test
    void goggleHintRespectsPistonDamagedPriority() {
        assertTrue(CdgSilencerExhaustRules.shouldShowExhaustBlockedGoggle(false, true));
        assertFalse(CdgSilencerExhaustRules.shouldShowExhaustBlockedGoggle(true, true));
        assertFalse(CdgSilencerExhaustRules.shouldShowExhaustBlockedGoggle(false, false));
    }

    @Test
    void engineStateCodecRoundTripsAndMigratesLegacyJson() {
        CdgEngineState state = new CdgEngineState(0, false, true, 1000, 1.0F, 0, false, 0, false, false, true, true);
        JsonElement encoded = CdgEngineState.CODEC.encodeStart(JsonOps.INSTANCE, state).getOrThrow();
        CdgEngineState decoded = CdgEngineState.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
        assertTrue(decoded.exhaustBlocked);
        assertTrue(decoded.wasRunning);

        // 移除新字段模拟旧存档
        JsonObject legacy = encoded.getAsJsonObject().deepCopy();
        legacy.remove("exhaustBlocked");
        legacy.remove("wasRunning");
        CdgEngineState migrated = CdgEngineState.CODEC.parse(JsonOps.INSTANCE, legacy).getOrThrow();
        assertFalse(migrated.exhaustBlocked);
        assertFalse(migrated.wasRunning);

        // 损坏与修复均应清空 exhaustBlocked / wasRunning
        decoded.markPistonDamaged();
        assertFalse(decoded.exhaustBlocked);
        assertFalse(decoded.wasRunning);
        decoded.exhaustBlocked = true;
        decoded.wasRunning = true;
        decoded.repairPiston();
        assertFalse(decoded.exhaustBlocked);
        assertFalse(decoded.wasRunning);
    }

    @Test
    void silencerTooltipRuleLangAndClientMixinRegistration() throws IOException {
        assertTrue(SilencerTooltipRules.shouldAppendSummaryLine2("item.createdieselgenerators.engine_silencer.tooltip"));
        assertFalse(SilencerTooltipRules.shouldAppendSummaryLine2("item.createdieselgenerators.engine_silencer"));
        assertFalse(SilencerTooltipRules.shouldAppendSummaryLine2("item.createdieselgenerators.engine_turbocharger.tooltip"));
        assertFalse(SilencerTooltipRules.shouldAppendSummaryLine2(null));

        for (String lang : List.of("zh_cn.json", "zh_tw.json", "en_us.json")) {
            Path p = Path.of("src/main/resources/assets/dimblend_experience/lang", lang);
            JsonObject obj = JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
            assertTrue(obj.has(CdgSilencerExhaustRules.EXHAUST_BLOCKED_HINT_KEY), lang);
            assertTrue(obj.has(SilencerTooltipRules.EXTRA_SUMMARY_LANG_KEY), lang);
        }

        JsonObject zhCn = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/assets/dimblend_experience/lang/zh_cn.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        assertEquals("排气受阻", zhCn.get(CdgSilencerExhaustRules.EXHAUST_BLOCKED_HINT_KEY).getAsString());
        assertEquals("但会阻止非大型柴油机顺利启动",
                zhCn.get(SilencerTooltipRules.EXTRA_SUMMARY_LANG_KEY).getAsString().replace("_", ""));

        JsonObject mixinsObj = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/dimblend_experience.mixins.json"), StandardCharsets.UTF_8))
                .getAsJsonObject();
        boolean inClient = false;
        for (JsonElement el : mixinsObj.getAsJsonArray("client")) {
            if ("client.compat.cdg.SilencerTooltipMixin".equals(el.getAsString())) {
                inClient = true;
            }
        }
        assertTrue(inClient, "SilencerTooltipMixin 必须在 client mixins 数组中");
    }
}
