package dimblend.craft.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * Batch 1220 W6 (Phase 1 L10n) integrity checks for {@code lang_overrides/zh_cn.json}.
 */
class LanguageOverridesIntegrityTest {

    private static final Pattern BROKEN_PLACEHOLDER = Pattern.compile("%(?![%a-zA-Z]|\\d+\\$|[+\\-# 0,(]*\\d*(?:\\.\\d+)?[a-zA-Z])");

    @Test
    void zhCnParsesNonEmptyAndPreservesBaselineKeys() {
        Map<String, String> zhCn = LanguageOverrides.load("zh_cn");
        Map<String, String> enUs = LanguageOverrides.load("en_us");

        assertFalse(zhCn.isEmpty(), "zh_cn.json failed to parse or is empty");
        assertTrue(zhCn.size() > 2500, "Expected >2500 entries after Phase 1 L10n, got " + zhCn.size());

        // Every baseline key from en_us (the original 199 keys) must remain present in zh_cn.
        for (String baselineKey : enUs.keySet()) {
            assertTrue(zhCn.containsKey(baselineKey), "Missing baseline key in zh_cn: " + baselineKey);
        }

        // Spot-check critical baseline overrides remain untouched.
        assertEquals("感电石英", zhCn.get("item.create.rose_quartz"));
        assertEquals("转移漏斗", zhCn.get("block.minecraft.hopper"));
        assertEquals("白色列车床铺", zhCn.get("block.minecraft.white_bed"));
        assertEquals("纯净", zhCn.get("yet_another_thirst.purity.purified"));

        // No blank values or malformed printf placeholders.
        for (Map.Entry<String, String> entry : zhCn.entrySet()) {
            String key = entry.getKey();
            String val = entry.getValue();
            assertNotNull(val, "Null value for key: " + key);
            assertFalse(val.isBlank(), "Blank value for key: " + key);
            Matcher m = BROKEN_PLACEHOLDER.matcher(val);
            assertFalse(m.find(), "Malformed placeholder in key " + key + ": " + val);
        }
    }

    @Test
    void coreEnchantmentDescriptionsAndModEnchantmentsPresent() {
        Map<String, String> zhCn = LanguageOverrides.load("zh_cn");
        List<String> requiredKeys = List.of(
                // Vanilla 1.21 Mace enchantments
                "enchantment.minecraft.breach.desc",
                "enchantment.minecraft.density.desc",
                "enchantment.minecraft.wind_burst.desc",
                // Mod enchantments + descriptions
                "enchantment.dnt.antidote",
                "enchantment.dnt.antidote.desc",
                "enchantment.dnt.wax_wings",
                "enchantment.dnt.wax_wings.desc",
                "enchantment.dungeons_arise.lolths_curse",
                "enchantment.dungeons_arise.lolths_curse.desc",
                "enchantment.dungeons_arise.lolth_curse",
                "enchantment.dungeons_arise.lolth_curse.desc",
                "enchantment.deeperdarker.reverberation",
                "enchantment.deeperdarker.reverberation.desc",
                "enchantment.deeperdarker.volume",
                "enchantment.deeperdarker.volume.desc",
                "enchantment.kaleidoscope_nether.blessing",
                "enchantment.kaleidoscope_nether.blessing.desc",
                "enchantment.create_sabers.laceration",
                "enchantment.create_sabers.laceration.desc",
                // High-frequency Phase 1 mods
                "block.mcd_d_nether.ash",
                "block.createpropulsion.vector_thruster",
                "block.create_item_drawers.item_drawer_single",
                "item.extra_gauges.logic_gauge",
                "item.hardcore_nvg.nvg",
                "sophisticatedbackpacks.configuration.netheriteBackpack",
                "item.dnt.citadel_key",
                "options.physics_steps",
                "block.factory_blocks.factory",
                "block.beautify.hanging_pot",
                "biome.biomesoplenty.hot_springs",
                "block.dndecor.andesite_boiler",
                "item.selfexpression.apron_chestplate"
        );
        for (String key : requiredKeys) {
            assertTrue(zhCn.containsKey(key), "Missing required Phase 1 key: " + key);
            assertFalse(zhCn.get(key).isBlank(), "Blank value for required Phase 1 key: " + key);
        }
    }
}
