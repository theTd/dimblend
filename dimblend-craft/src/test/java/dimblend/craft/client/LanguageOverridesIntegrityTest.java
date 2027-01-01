package dimblend.craft.client;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Batch 1220 W6 (Phase 1 L10n) integrity checks for {@code lang_overrides/zh_cn.json}.
 */
class LanguageOverridesIntegrityTest {

    /**
     * One Java {@link java.util.Formatter} directive: {@code %[argument_index$][flags][width][.precision]conversion}
     * (including {@code %tX}/{@code %TX} date/time conversions). The old regex accepted a bare
     * {@code %1$} prefix and missed malformed width/precision combinations; this pattern must
     * consume the whole directive and the result is additionally fed through {@code String.format}.
     */
    private static final Pattern PLACEHOLDER_DIRECTIVE =
            Pattern.compile("%(?:([0-9]+)\\$)?([-#+ 0,(<]*)([0-9]+)?(\\.[0-9]+)?(?:([tT][a-zA-Z])|([a-zA-Z%]))");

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
            String problem = placeholderProblem(val);
            assertTrue(problem == null, "Malformed placeholder in key " + key + ": " + val + " (" + problem + ")");
        }
    }

    @Test
    void zhCnJsonHasNoDuplicateKeys() throws Exception {
        String json = readResourceText(LanguageOverrides.RESOURCE_DIR + "zh_cn.json");
        // JsonParser exposes a Map view (LinkedTreeMap) that silently keeps only the last value
        // of a repeated key, so walk the raw token stream to see every key in the document.
        List<String> keys = readObjectKeysIncludingDuplicates(json);
        List<String> duplicates = duplicateKeys(keys);
        assertTrue(duplicates.isEmpty(),
                "Duplicate keys in zh_cn.json (Gson would silently overwrite earlier values): " + duplicates);
        assertEquals(keys.size(), new HashSet<>(keys).size());

        // Sanity check: the JsonReader walk sees every entry Gson's map view sees, so a dropped
        // duplicate cannot hide inside the difference.
        int gsonEntries = JsonParser.parseString(json).getAsJsonObject().size();
        assertEquals(gsonEntries, keys.size(),
                "JsonReader key walk and Gson map disagree on zh_cn.json entry count");
    }

    @Test
    void strictKeyReaderDetectsDuplicatesThatGsonMapHides() throws Exception {
        String json = "{\"a\":\"1\",\"b\":\"2\",\"a\":\"3\"}";
        assertEquals(List.of("a", "b", "a"), readObjectKeysIncludingDuplicates(json));
        assertEquals(List.of("a"), duplicateKeys(List.of("a", "b", "a")));
        // JsonParser's map view collapses the duplicate to 2 entries: exactly what the raw walk prevents.
        assertEquals(2, JsonParser.parseString(json).getAsJsonObject().size());
        assertTrue(duplicateKeys(List.of("a", "b", "c")).isEmpty());
    }

    @Test
    void underscoreEmphasisMarkersAreBalanced() {
        Map<String, String> zhCn = LanguageOverrides.load("zh_cn");
        for (Map.Entry<String, String> entry : zhCn.entrySet()) {
            String key = entry.getKey();
            String val = entry.getValue();
            assertTrue(underscoreMarkersBalanced(val),
                    "Unbalanced _..._ emphasis markers in key " + key + ": " + val);
        }
    }

    @Test
    void underscoreEmphasisBalanceRejectsBrokenMarkers() {
        assertTrue(underscoreMarkersBalanced("无标记文本"));
        assertTrue(underscoreMarkersBalanced("请_手持_扳手"));
        // Closing one span and opening the next are two adjacent markers: valid Create style.
        assertTrue(underscoreMarkersBalanced("将_流体__存入_储罐"));
        // Keep 打火石 as the official vanilla zh_cn name for Flint and Steel.
        assertTrue(underscoreMarkersBalanced("_打火石_可点燃"));
        assertTrue(underscoreMarkersBalanced("倍率：_%sx_"));
        assertFalse(underscoreMarkersBalanced("未闭合_标记"));
        assertFalse(underscoreMarkersBalanced("_空_标记_"));
        assertFalse(underscoreMarkersBalanced("空强调____"));
    }

    @Test
    void printfPlaceholdersAreValidAndFormattable() {
        Map<String, String> zhCn = LanguageOverrides.load("zh_cn");
        for (Map.Entry<String, String> entry : zhCn.entrySet()) {
            String key = entry.getKey();
            String val = entry.getValue();
            String problem = placeholderProblem(val);
            assertTrue(problem == null, "Invalid placeholder in key " + key + ": " + val + " (" + problem + ")");
            assertDoesNotThrow(() -> String.format(val, dummyArguments(val)),
                    "String.format rejects placeholders in key " + key + ": " + val);
        }
    }

    @Test
    void placeholderValidatorAcceptsValidAndRejectsBrokenDirectives() {
        assertEquals(null, placeholderProblem("普通文本"));
        assertEquals(null, placeholderProblem("%s%% 概率"));
        assertEquals(null, placeholderProblem("倍率：_%sx_"));
        assertEquals(null, placeholderProblem("%1$s 与 %2$d"));
        assertEquals(null, placeholderProblem("%.2f 秒"));
        assertEquals(null, placeholderProblem("%s 和 %<s"));
        assertNotNull(placeholderProblem("进度 50%"));
        assertNotNull(placeholderProblem("%1$ 缺转换符"));
        assertNotNull(placeholderProblem("%0$s 非法序号"));
        assertNotNull(placeholderProblem("% s"));
        assertNotNull(placeholderProblem("%#s"));
        assertNotNull(placeholderProblem("%q 非法转换符"));

        // Second-pass formatting gets typed dummy arguments per conversion specifier: a valid
        // %.2f directive must pass (plain integers would throw IllegalFormatConversionException).
        assertDoesNotThrow(() -> String.format("%.2f 秒", dummyArguments("%.2f 秒")));
        assertEquals("1.00 秒", String.format("%.2f 秒", dummyArguments("%.2f 秒")));
        assertEquals(null, placeholderProblem("%.2f 秒"));
        assertEquals(null, placeholderProblem("%e / %g / %a 倍率"));
        assertEquals("true a 1 x", String.format("%b %c %d %s", dummyArguments("%b %c %d %s")));
        assertEquals("x 已充能 1.00", String.format("%1$s 已充能 %2$.2f", dummyArguments("%1$s 已充能 %2$.2f")));

        // Dropped conversion specifiers and lost precision digits are still caught.
        assertNotNull(placeholderProblem("%.2"));
        assertNotNull(placeholderProblem("%.f 秒"));
        assertNotNull(placeholderProblem("电量 %.2f%"));
        assertNotNull(placeholderProblem("%1$.2f %"));
    }

    @Test
    void coreEnchantmentDescriptionsAndModEnchantmentsPresent() {
        Map<String, String> zhCn = LanguageOverrides.load("zh_cn");
        List<String> requiredKeys = List.of(
                // Vanilla 1.21 Mace enchantments + DBL curse overrides (enchdesc)
                "enchantment.minecraft.binding_curse.desc",
                "enchantment.minecraft.breach.desc",
                "enchantment.minecraft.density.desc",
                "enchantment.minecraft.vanishing_curse.desc",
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

    /**
     * Reads the raw JSON object keys in document order. Unlike
     * {@code JsonParser.parseString(json).getAsJsonObject().keySet()}, {@link JsonReader#nextName()}
     * visits every key, so a repeated key is reported instead of silently overwritten.
     */
    static List<String> readObjectKeysIncludingDuplicates(String json) throws IOException {
        List<String> keys = new ArrayList<>();
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.beginObject();
            while (reader.hasNext()) {
                keys.add(reader.nextName());
                reader.skipValue();
            }
            reader.endObject();
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IOException("Trailing content after JSON object");
            }
        }
        return keys;
    }

    static List<String> duplicateKeys(List<String> keys) {
        Set<String> seen = new HashSet<>();
        List<String> duplicates = new ArrayList<>();
        for (String key : keys) {
            if (!seen.add(key)) {
                duplicates.add(key);
            }
        }
        return duplicates;
    }

    /**
     * Create-style emphasis markers pair up as {@code _text_}: scanning left to right each
     * underscore opens a span or closes the open one, and no span may remain open at the end.
     * Adjacent spans ({@code _a__b_}) are a close followed by an open and are valid; an empty
     * span ({@code __}) is not.
     */
    static boolean underscoreMarkersBalanced(String value) {
        boolean insideSpan = false;
        int spanStart = -1;
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) != '_') {
                continue;
            }
            if (!insideSpan) {
                insideSpan = true;
                spanStart = i;
            } else {
                if (i == spanStart + 1) {
                    return false;
                }
                insideSpan = false;
            }
        }
        return !insideSpan;
    }

    private static String readResourceText(String resourcePath) throws IOException {
        try (InputStream in = LanguageOverrides.class.getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing classpath resource: " + resourcePath);
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                StringBuilder text = new StringBuilder();
                char[] buffer = new char[8192];
                int read;
                while ((read = reader.read(buffer)) >= 0) {
                    text.append(buffer, 0, read);
                }
                return text.toString();
            }
        }
    }

    /**
     * Result of scanning a translation value for {@code %} directives: either the first
     * validation {@code problem} (non-null), or the highest referenced argument index together
     * with the first conversion specifier seen for every argument index.
     */
    private record PlaceholderScan(String problem, int maxArgument, Map<Integer, String> argumentConversions) {
    }

    private static PlaceholderScan scanPlaceholders(String value) {
        int implicitIndex = 1;
        int lastUsedIndex = 0;
        int maxArgument = 0;
        Map<Integer, String> argumentConversions = new HashMap<>();
        int i = 0;
        while (i < value.length()) {
            if (value.charAt(i) != '%') {
                i++;
                continue;
            }
            Matcher matcher = PLACEHOLDER_DIRECTIVE.matcher(value);
            matcher.region(i, value.length());
            if (!matcher.lookingAt()) {
                return new PlaceholderScan("malformed % directive at index " + i, 0, Map.of());
            }
            String explicitIndex = matcher.group(1);
            String flags = matcher.group(2);
            String conversion = matcher.group(5) != null ? matcher.group(5) : matcher.group(6);
            if (conversion.equals("%")) {
                if (explicitIndex != null || !flags.isEmpty()
                        || matcher.group(3) != null || matcher.group(4) != null) {
                    return new PlaceholderScan("%% must not carry an index, flags, width or precision", 0, Map.of());
                }
            } else if (!conversion.equals("n")) {
                int argumentIndex;
                if (explicitIndex != null) {
                    try {
                        argumentIndex = Integer.parseInt(explicitIndex);
                    } catch (NumberFormatException e) {
                        return new PlaceholderScan("argument index out of range", 0, Map.of());
                    }
                    if (argumentIndex < 1) {
                        return new PlaceholderScan("argument index must be >= 1", 0, Map.of());
                    }
                } else if (flags.indexOf('<') >= 0) {
                    if (lastUsedIndex == 0) {
                        return new PlaceholderScan("relative '<' flag without a previous argument", 0, Map.of());
                    }
                    argumentIndex = lastUsedIndex;
                } else {
                    argumentIndex = implicitIndex++;
                }
                if (argumentIndex > 8) {
                    return new PlaceholderScan("implausible argument index " + argumentIndex, 0, Map.of());
                }
                lastUsedIndex = argumentIndex;
                maxArgument = Math.max(maxArgument, argumentIndex);
                argumentConversions.putIfAbsent(argumentIndex, conversion);
            }
            i = matcher.end();
        }
        return new PlaceholderScan(null, maxArgument, argumentConversions);
    }

    /**
     * Validates every {@code %} directive of a translation value and returns null when the value
     * is a well-formed {@link java.util.Formatter} template (verified by formatting it with
     * typed dummy arguments), otherwise a short reason. Escaped {@code %%} consumes no
     * argument; {@code %s}, {@code %1$s}, {@code %d}, {@code %.2f}, {@code %n}, {@code %<s} and
     * {@code %tY}-style directives are recognised; a bare percent sign, an incomplete index
     * ({@code %1$}) or an unknown conversion is rejected.
     */
    static String placeholderProblem(String value) {
        PlaceholderScan scan = scanPlaceholders(value);
        if (scan.problem() != null) {
            return scan.problem();
        }
        try {
            String.format(value, typedDummyArguments(scan));
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        return null;
    }

    /**
     * Typed dummy arguments for the second-pass {@code String.format} check: one argument per
     * referenced index, typed to match the conversion specifier seen for that index
     * ({@code %f/%e/%g/%a -> 1.0}, {@code %d/%o/%x -> 1}, {@code %c -> 'a'}, {@code %b -> true},
     * {@code %s -> "x"}; {@code %tX/%TX -> Date}). Passing integers for every slot would reject
     * valid float directives such as {@code %.2f} with {@code IllegalFormatConversionException}.
     */
    static Object[] dummyArguments(String value) {
        return typedDummyArguments(scanPlaceholders(value));
    }

    private static Object[] typedDummyArguments(PlaceholderScan scan) {
        Object[] arguments = new Object[scan.maxArgument()];
        for (int argument = 1; argument <= scan.maxArgument(); argument++) {
            arguments[argument - 1] = dummyArgument(scan.argumentConversions().getOrDefault(argument, "s"));
        }
        return arguments;
    }

    private static Object dummyArgument(String conversion) {
        if (conversion.length() == 2 && (conversion.charAt(0) == 't' || conversion.charAt(0) == 'T')) {
            return Date.from(Instant.EPOCH);
        }
        return switch (Character.toLowerCase(conversion.charAt(0))) {
            case 'd', 'o', 'x' -> 1;
            case 'e', 'f', 'g', 'a' -> 1.0d;
            case 'c' -> 'a';
            case 'b' -> true;
            default -> "x";
        };
    }
}