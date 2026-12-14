package dimblend.experience.compat.createsabers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.client.compat.createsabers.SaberSfxResourcePack;
import org.junit.jupiter.api.Test;

/**
 * Create Sabers 光剑音效包与武器属性包的静态资源契约（单测跑在无 Minecraft bootstrap 的 JVM 里，只能查文件）。
 *
 * <p>这里钉的是「发出去的 jar 里到底有什么」：7 个 Ogg 必须是真的 Ogg Vorbis
 * （{@code OggS} 魔数 + 第 28 字节起的 {@code 01 'vorbis'} 标识头，不是 Git LFS 指针或空占位）；
 * {@code saber_hum} 必须非流式预载、衰减 16 格与 {@link SaberHumRules#START_RADIUS} 对齐；
 * {@code saber_sfx_pack} 只许盖掉 {@code swing1/2/3}，绝不能碰 {@code on/off}（那是点火声，
 * 由整合包自带素材负责）；Better Combat 属性包必须 {@code range_bonus 0} + {@code two_handed}
 * 且攻击段除 {@code swing_sound} 外逐字照抄 {@code create_sabers} 2.0.1；
 * 三种语言的 lang 文件必须带齐全部光剑翻译键。</p>
 */
class SaberPackResourcesTest {

    private static final String SOUNDS_DIR = "assets/dimblend_experience/sounds/";
    private static final String LANG_DIR = "assets/dimblend_experience/lang/";
    private static final String SFX_PACK = "saber_sfx_pack/";
    private static final String ATTR_PACK = "saber_weapon_attributes/";
    private static final String ATTR_DIR = ATTR_PACK + "data/create_sabers/weapon_attributes/";
    private static final String SWING_ID_PREFIX = "dimblend_experience:saber_swing_";

    /** 交付的 7 个 Ogg：本模块 5 个成品 + 资源包里 2 个母带素材。 */
    private static final List<String> SHIPPED_OGGS = List.of(
            SOUNDS_DIR + "saber_hum.ogg",
            SOUNDS_DIR + "saber_swing_1.ogg",
            SOUNDS_DIR + "saber_swing_2.ogg",
            SOUNDS_DIR + "saber_swing_3.ogg",
            SOUNDS_DIR + "saber_block.ogg",
            SFX_PACK + "assets/create_sabers/sounds/swing1.ogg",
            SFX_PACK + "assets/create_sabers/sounds/swing2.ogg");

    /** sounds.json 里本功能必须注册的 5 个音效条目。 */
    private static final List<String> SABER_SOUND_KEYS = List.of(
            "saber_hum", "saber_swing_1", "saber_swing_2", "saber_swing_3", "saber_block");

    /**
     * {@code create_sabers} 2.0.1 原包里的一段攻击。除 {@code swing_sound} 外，
     * 我们这份数据包必须逐字照抄（射程/双手/姿态/命中盒/伤害倍率/角度/上挥/动画）。
     */
    private record Attack(String hitbox, double damageMultiplier, int angle, double upswing,
            String animation, double volume, double pitch, double randomness) {
    }

    /** {@code saber_active.json} 的三段（原包 {@code bettercombat:claymore_*} → 换 {@code saber_swing_1/2/3}）。 */
    private static final List<Attack> SINGLE_ATTACKS = List.of(
            new Attack("HORIZONTAL_PLANE", 0.75D, 150, 0.5D, "bettercombat:two_handed_slash_horizontal_right",
                    0.38D, 1.0D, 0.06D),
            new Attack("FORWARD_BOX", 1.0D, 0, 0.5D, "bettercombat:two_handed_stab_left",
                    0.38D, 1.0D, 0.06D),
            new Attack("VERTICAL_PLANE", 1.25D, 150, 0.5D, "bettercombat:two_handed_slam",
                    0.42D, 1.0D, 0.04D));

    /** {@code double_saber_active.json} 的两段（原包 {@code bettercombat:twin_blade_*}）。 */
    private static final List<Attack> DOUBLE_ATTACKS = List.of(
            new Attack("HORIZONTAL_PLANE", 1.0D, 150, 0.5D, "bettercombat:one_handed_slash_switch_blade_right",
                    0.38D, 1.0D, 0.06D),
            new Attack("HORIZONTAL_PLANE", 1.0D, 150, 0.5D, "bettercombat:one_handed_slash_switch_blade_left",
                    0.38D, 1.0D, 0.06D));

    /**
     * Gradle 的 {@code test} 任务以模块目录为工作目录，但 IDE / 根目录直接跑测试时是单仓根。
     * 两种都认：先看 {@code <cwd>/dimblend-experience/build.gradle} 是否存在。
     */
    private static Path moduleRoot() {
        Path cwd = Path.of("").toAbsolutePath();
        Path nested = cwd.resolve("dimblend-experience");
        if (Files.isDirectory(nested) && Files.isRegularFile(nested.resolve("build.gradle"))) {
            return nested;
        }
        return cwd;
    }

    private static Path resources() {
        return moduleRoot().resolve("src/main/resources");
    }

    private static Path resource(String relative) {
        Path path = resources().resolve(relative);
        assertTrue(Files.isRegularFile(path), "missing resource " + relative + " (looked in " + path + ")");
        return path;
    }

    private static Path resourceDirectory(String relative) {
        Path path = resources().resolve(relative);
        assertTrue(Files.isDirectory(path), "missing resource directory " + relative + " (looked in " + path + ")");
        return path;
    }

    private static JsonObject json(String relative) throws IOException {
        return JsonParser.parseString(Files.readString(resource(relative), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static List<String> ids(JsonArray array) {
        List<String> names = new ArrayList<>();
        for (JsonElement element : array) {
            names.add(element.getAsString());
        }
        return names;
    }

    private static List<JsonObject> attacks(JsonObject attributes) {
        JsonArray array = attributes.getAsJsonArray("attacks");
        assertNotNull(array, "attributes.attacks must exist");
        List<JsonObject> result = new ArrayList<>();
        for (JsonElement element : array) {
            result.add(element.getAsJsonObject());
        }
        return result;
    }

    /**
     * 逐段核对：命中盒、伤害倍率、角度、上挥、动画、以及三段音效的 id/音量/音调/随机度。
     *
     * <p>只断言 {@code swing_sound.id} 太弱：只要有人顺手把 {@code damage_multiplier} 或
     * {@code animation} 写成「bettercombat 默认值」，光剑的手感就被悄悄改了，而那不会在任何
     * 生成物里报错。</p>
     */
    private static void assertAttacks(JsonObject attributes, List<Attack> expected) {
        List<JsonObject> actual = attacks(attributes);
        assertEquals(expected.size(), actual.size(), "攻击段数量与原包不一致");
        for (int index = 0; index < expected.size(); index++) {
            Attack want = expected.get(index);
            JsonObject attack = actual.get(index);
            String where = "第 " + (index + 1) + " 段";

            assertEquals(Set.of("hitbox", "damage_multiplier", "angle", "upswing", "animation", "swing_sound"),
                    attack.keySet(), where + " 的字段集合必须与原包一致（不能多也不能少）");
            assertEquals(want.hitbox(), attack.get("hitbox").getAsString(), where + " 的命中盒被改了");
            assertEquals(want.damageMultiplier(), attack.get("damage_multiplier").getAsDouble(), 0.0D,
                    where + " 的伤害倍率被改了");
            assertEquals(want.angle(), attack.get("angle").getAsInt(), where + " 的角度被改了");
            assertEquals(want.upswing(), attack.get("upswing").getAsDouble(), 0.0D, where + " 的上挥被改了");
            assertEquals(want.animation(), attack.get("animation").getAsString(),
                    where + " 的动画被改了（挥砍轨迹会跟着变）");

            JsonObject swingSound = attack.getAsJsonObject("swing_sound");
            assertNotNull(swingSound, where + " 缺少 swing_sound");
            assertEquals(Set.of("id", "volume", "pitch", "randomness"), swingSound.keySet(),
                    where + " 的 swing_sound 字段集合必须与原包一致");
            assertEquals(SWING_ID_PREFIX + (index + 1), swingSound.get("id").getAsString(),
                    where + " 必须用 saber_swing_" + (index + 1));
            assertEquals(want.volume(), swingSound.get("volume").getAsDouble(), 0.0D, where + " 的音量被改了");
            assertEquals(want.pitch(), swingSound.get("pitch").getAsDouble(), 0.0D, where + " 的音调被改了");
            assertEquals(want.randomness(), swingSound.get("randomness").getAsDouble(), 0.0D,
                    where + " 的随机度被改了");
        }
    }

    // ------------------------------------------------------------------ Ogg 素材

    @Test
    void allSevenSaberOggsShipAsRealOggVorbisFiles() throws IOException {
        assertEquals(7, SHIPPED_OGGS.size(), "交付口径就是 7 个 Ogg，改数量先改需求");
        for (String relative : SHIPPED_OGGS) {
            Path file = resource(relative);
            byte[] bytes = Files.readAllBytes(file);
            assertTrue(bytes.length > 1024,
                    relative + " 只有 " + bytes.length + " 字节，像是占位文件而不是真素材");

            // Ogg 页头：'OggS' + 版本 0。
            assertEquals('O', (char) (bytes[0] & 0xFF), relative + " 缺少 OggS 魔数");
            assertEquals('g', (char) (bytes[1] & 0xFF), relative + " 缺少 OggS 魔数");
            assertEquals('g', (char) (bytes[2] & 0xFF), relative + " 缺少 OggS 魔数");
            assertEquals('S', (char) (bytes[3] & 0xFF), relative + " 缺少 OggS 魔数");
            assertEquals(0, bytes[4] & 0xFF, relative + " Ogg 流版本必须是 0");

            // 第一个 page 固定是「1 个 segment、长度 30」的 identification header，
            // 报文从第 28 字节开始：0x01 + "vorbis"。只查 'OggS' 会把「Ogg 封装的 Opus/FLAC」
            // 和「截断到只剩页头的空壳」都放过去，Minecraft 认的只有 Vorbis。
            assertEquals(1, bytes[26] & 0xFF, relative + " 首个 Ogg page 应当只有一个 segment");
            assertEquals(30, bytes[27] & 0xFF, relative + " 首个 Ogg page 的 segment 长度应当是 30");
            assertEquals(0x01, bytes[28] & 0xFF, relative + " Vorbis 标识头的报文类型必须是 0x01");
            assertEquals("vorbis", new String(bytes, 29, 6, StandardCharsets.US_ASCII),
                    relative + " 缺少 'vorbis' 标识头（不是 Vorbis 编码或已损坏）");
            assertEquals(0, bytes[35] & 0xFF, relative + " Vorbis 流版本必须是 0");
        }
    }

    @Test
    void teensySoundFontAttributionShipsNextToTheSamples() throws IOException {
        Path license = resource(SOUNDS_DIR + "LICENSE-TeensySF.txt");
        String text = Files.readString(license, StandardCharsets.UTF_8);
        assertTrue(text.contains("CC BY-SA 4.0"),
                "许可证正文必须写出精确的许可标识 CC BY-SA 4.0，否则分发不合规");
        assertTrue(text.contains("Creative Commons"),
                "许可证正文必须写明 Creative Commons 许可家族");
    }

    // ------------------------------------------------------------------ 本模块 sounds.json

    @Test
    void soundsJsonDeclaresFiveSaberEntriesAsNonStreamingPreloadedAndSixteenBlockAudible() throws IOException {
        JsonObject root = json("assets/dimblend_experience/sounds.json");
        for (String key : SABER_SOUND_KEYS) {
            JsonObject entry = root.getAsJsonObject(key);
            assertNotNull(entry, "sounds.json 丢掉了 " + key);

            JsonArray sounds = entry.getAsJsonArray("sounds");
            assertNotNull(sounds, key + " 必须有 sounds 数组");
            assertEquals(1, sounds.size(), key + " 应当只带一个变体");

            JsonObject variant = sounds.get(0).getAsJsonObject();
            assertTrue(variant.get("name").getAsString().startsWith("dimblend_experience:"),
                    key + " 的 name 必须在自发命名空间下");
            assertFalse(variant.get("stream").getAsBoolean(),
                    key + " 不能流式播放（短音效流式播放会漏掉起手）");
            assertTrue(variant.get("preload").getAsBoolean(),
                    key + " 必须预载，否则第一次挥砍会掉帧/丢声");
            assertEquals(16, variant.get("attenuation_distance").getAsInt(),
                    key + " 的衰减距离必须与 SaberHumRules.START_RADIUS 对齐（16 格）");
        }
        assertEquals(16.0D, SaberHumRules.START_RADIUS, 0.0D,
                "sounds.json 的 attenuation_distance 口径来自起播半径");
    }

    // ------------------------------------------------------------------ saber_sfx_pack

    @Test
    void saberSfxPackTargetsResourcePackFormat34() throws IOException {
        JsonObject pack = json(SFX_PACK + "pack.mcmeta").getAsJsonObject("pack");
        assertEquals(34, pack.get("pack_format").getAsInt(),
                "1.21.1 的资源包格式是 34，写错会被游戏静默跳过");
    }

    @Test
    void saberSfxPackReplacesOnlyTheThreeCreateSabersSwingSounds() throws IOException {
        JsonObject root = json(SFX_PACK + "assets/create_sabers/sounds.json");
        assertEquals(Set.of("swing1", "swing2", "swing3"), root.keySet(),
                "只许盖 swing1/2/3，多写一条就会连带覆盖别人的音效");
        for (String key : root.keySet()) {
            assertTrue(root.getAsJsonObject(key).get("replace").getAsBoolean(),
                    key + " 必须 replace=true，否则只是追加一个随机变体");
        }
        assertFalse(root.has("saber_on"), "点火声不接受本包替换");
        assertFalse(root.has("saber_off"), "收刀声不接受本包替换");
    }

    @Test
    void saberSfxPackShipsNoOnOrOffOggs() throws IOException {
        Path packRoot = resourceDirectory(SFX_PACK);
        try (Stream<Path> files = Files.walk(packRoot)) {
            List<String> offending = files
                    .filter(Files::isRegularFile)
                    .filter(file -> {
                        String name = file.getFileName().toString();
                        return name.equals("on.ogg") || name.equals("off.ogg");
                    })
                    .map(file -> packRoot.relativize(file).toString())
                    .toList();
            assertTrue(offending.isEmpty(),
                    "资源包里不能出现 on.ogg/off.ogg（会替换掉 create_sabers 的点火声）：" + offending);
        }
    }

    // ------------------------------------------------------------------ Better Combat 属性包

    @Test
    void weaponAttributesPackTargetsFormat48() throws IOException {
        JsonObject pack = json(ATTR_PACK + "pack.mcmeta").getAsJsonObject("pack");
        assertEquals(48, pack.get("pack_format").getAsInt(),
                "Better Combat 的武器属性包格式是 48");
    }

    @Test
    void singleSaberKeepsVanillaReachAndPlaysThreeDistinctSwings() throws IOException {
        JsonObject root = json(ATTR_DIR + "saber_active.json");
        assertFalse(root.has("parent"),
                "saber_active 必须是从零定义，不能带 parent（父级会把原版攻击轨迹带回来）");

        JsonObject attributes = root.getAsJsonObject("attributes");
        assertNotNull(attributes, "saber_active 缺少 attributes");
        assertEquals(Set.of("range_bonus", "two_handed", "pose", "category", "attacks"), attributes.keySet(),
                "attributes 的字段集合必须与原包一致（多一个字段就是行为改动）");
        assertEquals(0, attributes.get("range_bonus").getAsInt(),
                "光剑不加攻击距离，range_bonus 必须为 0");
        assertTrue(attributes.get("two_handed").getAsBoolean(),
                "单剑也要双手握姿，否则副手动作会撕裂");
        assertEquals("bettercombat:pose_two_handed_sword", attributes.get("pose").getAsString(),
                "姿态必须与原包一致，否则第一/第三人称的手臂轨迹会变");
        assertEquals("claymore", attributes.get("category").getAsString(),
                "category 必须保持 claymore（换 category 会改变 Better Combat 的连段表）");

        assertAttacks(attributes, SINGLE_ATTACKS);
    }

    @Test
    void doubleSaberKeepsVanillaReachAndPlaysTwoDistinctSwings() throws IOException {
        JsonObject root = json(ATTR_DIR + "double_saber_active.json");
        assertFalse(root.has("parent"),
                "double_saber_active 也不能带 parent（create_sabers 原包是 bettercombat:twin_blade 的完整展开）");

        JsonObject attributes = root.getAsJsonObject("attributes");
        assertNotNull(attributes, "double_saber_active 缺少 attributes");
        assertEquals(Set.of("range_bonus", "pose", "two_handed", "category", "attacks"), attributes.keySet(),
                "attributes 的字段集合必须与原包一致");
        assertEquals(0, attributes.get("range_bonus").getAsInt(),
                "双刃剑不加攻击距离，range_bonus 必须为 0");
        assertTrue(attributes.get("two_handed").getAsBoolean(),
                "双刃剑必须 two_handed");
        assertEquals("bettercombat:pose_two_handed_katana", attributes.get("pose").getAsString(),
                "姿态必须与原包一致");
        assertEquals("twin_blade", attributes.get("category").getAsString(),
                "category 必须保持 twin_blade");

        assertAttacks(attributes, DOUBLE_ATTACKS);
    }

    /**
     * 属性包只许带这两个 JSON。
     *
     * <p>数据包是「后写覆盖前写」的：多放一个 {@code data/create_sabers/...} 文件就等于悄悄替换
     * 了 {@code create_sabers} 的一条配方或掉落表。这条断言把「只碰这两个路径」变成 CI 能拦的规则。</p>
     */
    @Test
    void weaponAttributesPackShipsNothingButTheTwoWeaponAttributeFiles() throws IOException {
        Path dataRoot = resourceDirectory(ATTR_PACK + "data");
        Set<String> shipped = new LinkedHashSet<>();
        try (Stream<Path> files = Files.walk(dataRoot)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                shipped.add(dataRoot.relativize(file).toString().replace('\\', '/'));
            }
        }
        assertEquals(Set.of(
                        "create_sabers/weapon_attributes/saber_active.json",
                        "create_sabers/weapon_attributes/double_saber_active.json"),
                shipped, "属性包只能带这两个文件，多带一个就会覆盖 create_sabers 的其它数据");
    }

    // ------------------------------------------------------------------ 翻译键

    /**
     * 三种语言的 lang 文件必须带齐全部光剑翻译键。
     *
     * <p>{@code zh_tw.json} 是长期只翻了一部分的分区文件，所以这里只要求
     * 「光剑相关」的那几组键齐全：{@code subtitles.dimblend_experience.saber_*}（sounds.json
     * 里声明的字幕）、{@code pack.dimblend_experience.*}（数据包/资源包名）、
     * {@code screen.dimblend_experience.config.*}（客户端设置界面）与
     * NeoForge 配置界面标题。以 {@code en_us} 为基准，任何一个 locale 少键都算失败。</p>
     *
     * <p>{@link SaberSfxResourcePack#TITLE_KEY} 与
     * {@link SaberWeaponAttributesPack#TITLE_KEY} 都是编译期字符串常量（javac 内联），
     * 引用它们不会在测试里类加载那两个客户端类。</p>
     */
    @Test
    void saberTranslationsExistInEveryShippedLocale() throws IOException {
        JsonObject enUs = json(LANG_DIR + "en_us.json");

        Set<String> required = new LinkedHashSet<>(List.of(
                SaberSfxResourcePack.TITLE_KEY,
                SaberWeaponAttributesPack.TITLE_KEY,
                "dimblend_experience.configuration.title"));
        // sounds.json 里声明的每个 subtitle 都必须有翻译。
        for (String soundsJson : List.of("assets/dimblend_experience/sounds.json",
                SFX_PACK + "assets/create_sabers/sounds.json")) {
            for (Map.Entry<String, JsonElement> entry : json(soundsJson).entrySet()) {
                JsonObject value = entry.getValue().getAsJsonObject();
                if (value.has("subtitle")) {
                    required.add(value.get("subtitle").getAsString());
                }
            }
        }
        // 客户端设置界面的全部键（以 en_us 为基准，避免测试自己再维护一份清单）。
        List<String> screenKeys = enUs.keySet().stream()
                .filter(key -> key.startsWith("screen.dimblend_experience.config."))
                .toList();
        assertTrue(screenKeys.size() >= 5,
                "配置界面至少要有 title/toggle/volume/reset/all_settings 这几组键，实际 " + screenKeys);
        required.addAll(screenKeys);

        for (String locale : List.of("en_us.json", "zh_cn.json", "zh_tw.json")) {
            JsonObject table = json(LANG_DIR + locale);
            for (String key : required) {
                assertTrue(table.has(key), locale + " 缺少光剑翻译键 " + key);
                assertFalse(table.get(key).getAsString().isBlank(), locale + " 的 " + key + " 是空字符串");
            }
        }
        // 设置界面的百分比占位符必须真的带 %%：Minecraft 的翻译走 String.format，
        // 少一个 % 会直接抛异常或者把 %s 打给玩家看。
        assertTrue(enUs.get("screen.dimblend_experience.config.volume").getAsString().contains("%s%%"),
                "音量滑条的文案必须带 %s%% 占位符");
    }

    // ------------------------------------------------------------------ mixin 注册与版本号

    @Test
    void mixinsJsonRegistersTheMeleeBlockSoundMixinOnBothSidesOnly() throws IOException {
        JsonObject root = json("dimblend_experience.mixins.json");
        String target = "compat.createsabers.SaberMeleeBlockSoundMixin";

        List<String> common = ids(root.getAsJsonArray("mixins"));
        assertTrue(common.contains(target),
                "SaberMeleeBlockSoundMixin 必须注册在 mixins（服务端也广播 byte 29）");

        JsonArray clientArray = root.getAsJsonArray("client");
        assertNotNull(clientArray, "mixins.json 缺少 client 段");
        List<String> client = ids(clientArray);
        assertFalse(client.contains(target),
                "客户端段不该有它：byte 29 由服务端广播，放 client 会漏掉专用服务器");
    }

    @Test
    void moduleVersionCarriesTheSaberSfxDelivery() throws IOException {
        Path properties = moduleRoot().resolve("gradle.properties");
        assertTrue(Files.isRegularFile(properties), "missing " + properties);
        String text = Files.readString(properties, StandardCharsets.UTF_8);
        String version = text.lines()
                .map(String::trim)
                .filter(line -> line.startsWith("mod_version="))
                .map(line -> line.substring("mod_version=".length()).trim())
                .findFirst()
                .orElseThrow(() -> new AssertionError("gradle.properties 缺少 mod_version"));
        String[] parts = version.split("\\.");
        assertTrue(parts.length >= 3, "期望 SemVer 格式的 mod_version，实际：" + version);
        int major = Integer.parseInt(parts[0]);
        int minor = Integer.parseInt(parts[1]);
        assertTrue(major > 1 || (major == 1 && minor >= 2),
                "光剑音效交付要求 mod_version >= 1.2.0，实际：" + version);
    }
}
