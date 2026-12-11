package dimblend.experience.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import dimblend.experience.compat.bowls.BowlTestBootstrap;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * 床的两条灰字提示：行数 / 颜色 / 键名 / 一条一行（不塞 {@code "\n"}）+ 判定口径。
 *
 * <p>判定必须认 {@code BlockItem + BedBlock} 的类继承，而不是 {@code minecraft:beds} 物品标签：
 * 标签只有原版 16 色床，{@code tf_dnv:mushroom_bed} 这类第三方床只在方块标签里。这里用原版床与
 * 非床物品把两个方向都钉住（第三方床的方块同样是 {@code BedBlock}，走的是同一条继承判据）。</p>
 */
class BedTooltipsTest {

    @BeforeAll
    static void bootstrap() {
        // new ItemStack(Items.WHITE_BED) 要注册表；BowlTestBootstrap 先补 LoadingModList 再 bootStrap，
        // 这是本仓库单测里能安全初始化原版注册表的入口（见 BindingCurseMobEffectTest 的注释）。
        BowlTestBootstrap.initialize();
    }

    @Test
    void rendersTwoGreyLinesWithoutEmbeddedNewlines() {
        List<Component> lines = BedTooltips.bedLines();
        assertEquals(2, lines.size(), "床只该有两条提示：载具用法 + 休息效果");
        assertNotSame(lines.get(0), lines.get(1), "多行必须是多条 Component，不能复用同一个实例");

        assertEquals(BedTooltips.TRAIN_KEY, translationKey(lines.get(0)));
        assertEquals(BedTooltips.REST_KEY, translationKey(lines.get(1)));

        for (Component line : lines) {
            TextColor color = line.getStyle().getColor();
            assertNotNull(color, "提示行必须显式染色（灰字）");
            assertEquals(ChatFormatting.GRAY.getColor(), color.getValue(), "必须用 ChatFormatting.GRAY");
            assertFalse(line.getStyle().isItalic(), "不倾斜（与仓库其它灰字提示一致）");
            assertFalse(translationKey(line).contains("\n"), "一条 Component 一个键，不许把换行塞进键里");
        }
    }

    @Test
    void langValuesExistInEveryLocaleWeShipAndCarryNoNewline() throws IOException {
        for (String locale : List.of("zh_cn", "en_us", "zh_tw")) {
            var json = readLang(locale);
            for (String key : List.of(BedTooltips.TRAIN_KEY, BedTooltips.REST_KEY)) {
                assertTrue(json.has(key), locale + ".json 缺少 " + key);
                String value = json.get(key).getAsString();
                assertFalse(value.isBlank(), locale + ".json 的 " + key + " 是空的");
                assertFalse(value.contains("\n"), locale + ".json 的 " + key + " 里塞了换行");
            }
        }
    }

    @Test
    void recognisesVanillaBedsAndRejectsEverythingElse() {
        assertTrue(BedTooltips.isBed(new ItemStack(Items.WHITE_BED)), "原版床");
        assertTrue(BedTooltips.isBed(new ItemStack(Items.RED_BED)), "原版床（任意颜色）");

        assertFalse(BedTooltips.isBed(ItemStack.EMPTY), "空栈");
        assertFalse(BedTooltips.isBed(null), "null 不得抛 NPE");
        assertFalse(BedTooltips.isBed(new ItemStack(Items.OAK_PLANKS)), "BlockItem 但不是床方块");
        assertFalse(BedTooltips.isBed(new ItemStack(Items.APPLE)), "不是 BlockItem");
    }

    private static String translationKey(Component component) {
        assertTrue(component.getContents() instanceof TranslatableContents,
                "提示行必须是可翻译键，实际是 " + component.getContents().getClass());
        return ((TranslatableContents) component.getContents()).getKey();
    }

    private static com.google.gson.JsonObject readLang(String locale) throws IOException {
        String path = "/assets/dimblend_experience/lang/" + locale + ".json";
        try (var stream = BedTooltipsTest.class.getResourceAsStream(path)) {
            assertNotNull(stream, "资源不存在：" + path);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
