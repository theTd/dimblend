package dimblend.experience.client.advancement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementRequirements;
import net.minecraft.advancements.AdvancementRewards;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

/**
 * 成就页签定序：DBL 第一、5 个指定页签最后；33 个页签时前 26 个留在第 1 页。
 *
 * <p>列表取自 2026-12 全包逐 jar 扫描（30 个 mod 根 + 3 个未覆写原版根）。顺序是「哈希桶序」
 * 的反例：测试里故意打乱输入，证明输出与输入顺序无关（除保序组外）。</p>
 */
class AdvancementTabOrderingTest {

    /** 5 个必须去第二页的根。 */
    private static final List<ResourceLocation> PAGE_TWO = List.of(
            id("fieldnotes", "welcome"),
            id("betterdeserttemples", "root"),
            id("biomesoplenty", "biomesoplenty/root"),
            id("betterdungeons", "root"),
            id("yet_another_thirst", "root"));

    /** 全包其余页签（含 2 个原版覆写根与 1 个 minecraft 命名空间新根）。 */
    private static final List<ResourceLocation> OTHER = List.of(
            id("aether", "the_aether"),
            id("bakery_villager_trader", "cover_me_in_bread"),
            id("beautify", "progression/root"),
            id("biomeswevegone", "biomeswevegone/root"),
            id("create", "root"),
            id("create_connected", "root"),
            id("creatorsword", "achievements/cogwheelshields_advancement_speed"),
            id("creatorsword", "achievements/traveling_frog"),
            id("deeperdarker", "main/root"),
            id("dungeons_arise", "wda_root"),
            id("eternal_starlight", "root"),
            id("illager_chef", "let_him_cook"),
            id("kaleidoscope_cookery", "root"),
            id("kaleidoscope_dim_wine", "root"),
            id("kaleidoscope_doll", "doll/root"),
            id("kaleidoscope_end", "root"),
            id("kaleidoscope_grilling", "human_fireworks"),
            id("kaleidoscope_twilight", "root"),
            id("minecraft", "end/root"),
            id("minecraft", "kaleidoscope_nether/root"),
            id("minecraft", "nether/root"),
            id("twilightforest", "root"),
            id("voidscape", "root"),
            id("yungscavebiomes", "root"),
            id("minecraft", "story/root"),
            id("minecraft", "adventure/root"),
            id("minecraft", "husbandry/root"));

    @Test
    void defaultTabLandsOnPageOneAndPageTwoTabsLandOnPageTwo() {
        List<ResourceLocation> input = new ArrayList<>(OTHER);
        input.addAll(PAGE_TWO);
        input.add(AdvancementTabOrdering.DEFAULT_TAB);

        List<ResourceLocation> ordered = AdvancementTabOrdering.reorder(input, id -> id);

        assertEquals(33, ordered.size(), "33 个页签：30 个 mod 根 + 3 个原版根");
        assertEquals(AdvancementTabOrdering.DEFAULT_TAB, ordered.get(0), "DBL 必须是 index 0");
        assertEquals(Set.copyOf(PAGE_TWO),
                Set.copyOf(ordered.subList(28, 33)), "5 个指定页签落在最后");
        assertEquals(PAGE_TWO, ordered.subList(28, 33), "名单内保持输入相对顺序");
        for (int i = 0; i < 26; i++) {
            assertTrue(!PAGE_TWO.contains(ordered.get(i)), "第 1 页不得有指定页签：" + ordered.get(i));
        }
        for (int i = 28; i < 33; i++) {
            assertTrue(PAGE_TWO.contains(ordered.get(i)), "第 2 页只放指定页签：" + ordered.get(i));
        }
    }

    @Test
    void middleGroupKeepsInputOrder() {
        List<ResourceLocation> input = new ArrayList<>(OTHER);
        input.add(AdvancementTabOrdering.DEFAULT_TAB);
        input.addAll(PAGE_TWO);

        List<ResourceLocation> ordered = AdvancementTabOrdering.reorder(input, id -> id);

        List<ResourceLocation> expectedMiddle = new ArrayList<>(OTHER);
        expectedMiddle.remove(AdvancementTabOrdering.DEFAULT_TAB);
        assertEquals(33, ordered.size());
        assertEquals(expectedMiddle, ordered.subList(1, 28), "非名单页签保持原相对顺序");
    }

    @Test
    void absentDefaultTabOnlyMovesPageTwoTabs() {
        List<ResourceLocation> input = new ArrayList<>(OTHER);
        input.addAll(PAGE_TWO);

        List<ResourceLocation> ordered = AdvancementTabOrdering.reorder(input, id -> id);

        assertEquals(32, ordered.size());
        assertEquals(OTHER, ordered.subList(0, 27), "没有 DBL 时其余页签原样在前");
        assertEquals(PAGE_TWO, ordered.subList(27, 32));
    }

    @Test
    void reorderIsIdempotent() {
        List<ResourceLocation> input = new ArrayList<>(OTHER);
        input.addAll(PAGE_TWO);
        input.add(AdvancementTabOrdering.DEFAULT_TAB);

        List<ResourceLocation> once = AdvancementTabOrdering.reorder(input, id -> id);
        List<ResourceLocation> twice = AdvancementTabOrdering.reorder(once, id -> id);

        assertEquals(once, twice);
    }

    @Test
    void emptyAndDuplicateInputsAreHandled() {
        assertEquals(List.of(), AdvancementTabOrdering.<ResourceLocation>reorder(null, id -> id));
        assertEquals(List.of(), AdvancementTabOrdering.<ResourceLocation>reorder(List.of(), id -> id));

        // 同一个 id 出现两次也不能丢（调用方集合理论上不会重复，重排不引入去重语义）。
        List<ResourceLocation> duplicated = List.of(
                id("create", "root"), AdvancementTabOrdering.DEFAULT_TAB,
                id("fieldnotes", "welcome"), id("create", "root"));
        List<ResourceLocation> ordered = AdvancementTabOrdering.reorder(duplicated, id -> id);
        assertEquals(4, ordered.size());
        assertEquals(AdvancementTabOrdering.DEFAULT_TAB, ordered.get(0));
        assertEquals(id("fieldnotes", "welcome"), ordered.get(3));
    }

    @Test
    void holderOverloadReordersTheSameHoldersByRegistryId() {
        AdvancementHolder dbl = holder(AdvancementTabOrdering.DEFAULT_TAB);
        AdvancementHolder pageTwo = holder(PAGE_TWO.get(0));
        AdvancementHolder middle = holder(id("create", "root"));

        List<AdvancementHolder> ordered = AdvancementTabOrdering.reorderHolders(List.of(pageTwo, middle, dbl));

        assertEquals(3, ordered.size());
        assertSame(dbl, ordered.get(0));
        assertSame(middle, ordered.get(1));
        assertSame(pageTwo, ordered.get(2));
        assertEquals(List.of(AdvancementTabOrdering.DEFAULT_TAB, id("create", "root"), PAGE_TWO.get(0)),
                ordered.stream().map(AdvancementHolder::id).collect(Collectors.toList()));
    }

    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    private static AdvancementHolder holder(ResourceLocation id) {
        return new AdvancementHolder(id, new Advancement(Optional.empty(), Optional.empty(),
                AdvancementRewards.EMPTY, java.util.Map.of(), AdvancementRequirements.EMPTY, false));
    }
}
