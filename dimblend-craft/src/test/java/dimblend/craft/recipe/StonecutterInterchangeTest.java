package dimblend.craft.recipe;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.neoforged.fml.loading.LoadingModList;

/**
 * 伪装方块切石机互转的纯逻辑自检（2026-12-03 批次，需求 8）。
 *
 * <p>生产代码把「读注册表」与「做判断」拆成两层：{@link StonecutterInterchange#inject} 只负责
 * 从 {@code RecipeManager} 取快照、调 {@code scan} / {@code specs} / {@code plan}，最后建
 * {@code StonecutterRecipe} 并 {@code replaceRecipes}；判断与规划全部是无状态纯函数，
 * 本类直接用真实的上游快照形状（材料是 {@code Ingredient.of(#c:ingots/zinc)}）覆盖它们。</p>
 *
 * <p>为什么不对真实 {@code RecipeManager} 做注入测试：{@code Bootstrap.bootStrap()}（本模块
 * {@code LateRecipeEditsTest} 的必要前置）会 {@code freeze()} 全部 {@code BuiltInRegistries}，
 * 之后无法再注册测试专用的 {@code create:copycat_*} 物品；而产物口径要求命名空间与前缀，
 * 用原版物品构造不出合法候选。真实注入（{@code replaceRecipes}、客户端同步、JEI）只能在
 * 实机 {@code [配方] 切石机互转} 日志与切石机界面确认。</p>
 */
class StonecutterInterchangeTest {

    // —— 实装 Create + Copycats 的 41 项真实分组（R1 §6.3 逐项核实） ——

    private static final List<String> TIER_1 = List.of(
            "copycats:copycat_block",
            "copycats:copycat_door",
            "copycats:copycat_fence",
            "copycats:copycat_fence_gate",
            "copycats:copycat_folding_door",
            "copycats:copycat_ghost_block",
            "copycats:copycat_sliding_door",
            "copycats:copycat_stairs",
            "copycats:copycat_vertical_stairs",
            "copycats:copycat_wall");

    private static final List<String> TIER_2 = List.of(
            "copycats:copycat_heavy_weighted_pressure_plate",
            "copycats:copycat_iron_trapdoor",
            "copycats:copycat_light_weighted_pressure_plate",
            "copycats:copycat_slab",
            "copycats:copycat_slope",
            "copycats:copycat_vertical_slope");

    private static final List<String> TIER_4 = List.of(
            "create:copycat_panel",
            "create:copycat_step",
            "copycats:copycat_beam",
            "copycats:copycat_shaft",
            "copycats:copycat_stone_button",
            "copycats:copycat_stone_pressure_plate",
            "copycats:copycat_trapdoor",
            "copycats:copycat_vertical_step",
            "copycats:copycat_wooden_button",
            "copycats:copycat_wooden_pressure_plate");

    private static final List<String> TIER_6 = List.of("copycats:copycat_ladder");

    private static final List<String> TIER_8 = List.of(
            "copycats:copycat_board",
            "copycats:copycat_byte",
            "copycats:copycat_flat_pane",
            "copycats:copycat_half_panel",
            "copycats:copycat_layer",
            "copycats:copycat_pane",
            "copycats:copycat_slope_layer");

    private static final List<String> TIER_16 = List.of(
            "copycats:copycat_byte_panel",
            "copycats:copycat_corner_slice",
            "copycats:copycat_half_layer",
            "copycats:copycat_slice",
            "copycats:copycat_stacked_half_layer",
            "copycats:copycat_vertical_half_layer",
            "copycats:copycat_vertical_slice");

    private static final Map<Integer, List<String>> TIERS = new LinkedHashMap<>();

    static {
        TIERS.put(1, TIER_1);
        TIERS.put(2, TIER_2);
        TIERS.put(4, TIER_4);
        TIERS.put(6, TIER_6);
        TIERS.put(8, TIER_8);
        TIERS.put(16, TIER_16);
    }

    private static final ResourceLocation STAIRS = ResourceLocation.parse("copycats:copycat_stairs");
    private static final ResourceLocation SLAB = ResourceLocation.parse("copycats:copycat_slab");
    private static final ResourceLocation LADDER = ResourceLocation.parse("copycats:copycat_ladder");
    private static final ResourceLocation LAYER = ResourceLocation.parse("copycats:copycat_layer");
    private static final ResourceLocation PANEL = ResourceLocation.parse("create:copycat_panel");

    @BeforeAll
    static void bootstrap() {
        // 与 LateRecipeEditsTest 相同：纯 JUnit 里 NeoForge 的 feature flag 载入器需要
        // 非 null 的 LoadingModList，Bootstrap 需要版本号与 classpath 里的原版资源。
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    /** 41 项 -&gt; 40 条：每个目标一条、每档 10/6/10/0/7/7，且候选恰好是这 41 个。 */
    @Test
    void fullMatrixYieldsFortyInterchangeRecipes() {
        StonecutterInterchange.Scan scan = StonecutterInterchange.scan(allTierEntries());
        assertEquals(41, scan.zincRecipeCount(), "41 条锌锭切石配方全部应被识别");
        assertTrue(scan.conflicts().isEmpty(), "实际加载集没有同产物多产率，实际 " + scan.conflicts());
        assertEquals(41, scan.candidates().size(), "41 个伪装方块都应有候选");

        Set<ResourceLocation> candidateIds = new LinkedHashSet<>();
        for (StonecutterInterchange.Candidate candidate : scan.candidates()) {
            candidateIds.add(candidate.itemId());
        }
        assertEquals(expectedItems(), candidateIds, "候选物品集合必须与实装 41 项一致");

        List<StonecutterInterchange.Spec> specs = StonecutterInterchange.specs(scan.candidates());
        assertEquals(40, specs.size(), "10+6+10+7+7 = 40 条（count=6 档只有 1 项，跳过）");

        Map<Integer, Integer> perTier = new TreeMap<>();
        for (StonecutterInterchange.Spec spec : specs) {
            perTier.merge(spec.zincCount(), 1, Integer::sum);
        }
        assertEquals(Map.of(1, 10, 2, 6, 4, 10, 8, 7, 16, 7), perTier,
                "每档生成条数必须等于同档成员数；count=6 只 1 项不应出现");
    }

    /** 稳定 ID：命名空间 + 路径前缀 + 目标命名空间 / 路径；40 条互不重复。 */
    @Test
    void interchangeIdsAreStableAndUnique() {
        List<StonecutterInterchange.Spec> specs = specsOf(allTierEntries());
        Set<ResourceLocation> ids = new LinkedHashSet<>();
        for (StonecutterInterchange.Spec spec : specs) {
            ResourceLocation id = StonecutterInterchange.recipeId(spec.target());
            assertEquals("dimblend_craft", id.getNamespace(), "生成条目必须在本 mod 命名空间：" + id);
            assertEquals("copycat_interchange/" + spec.target().getNamespace() + "/" + spec.target().getPath(),
                    id.getPath(), "ID 路径必须由目标物品 ID 拼出：" + id);
            assertTrue(ids.add(id), "生成 ID 重复：" + id);
        }
        assertEquals(40, ids.size());
        assertEquals(ResourceLocation.parse("dimblend_craft:copycat_interchange/create/copycat_panel"),
                StonecutterInterchange.recipeId(PANEL),
                "Create 本体的伪装板必须落在 create 子目录（与 copycats 的同名物品区分）");
        assertEquals(ResourceLocation.parse("dimblend_craft:copycat_interchange/copycats/copycat_stairs"),
                StonecutterInterchange.recipeId(STAIRS));
    }

    /** 只取同档成员：others = 同档其余 N−1 项，目标绝不出现在自己的材料里。 */
    @Test
    void onlySameTierMembersAreCombinedAndNeverSelf() {
        List<StonecutterInterchange.Spec> specs = specsOf(allTierEntries());
        Set<ResourceLocation> targets = new LinkedHashSet<>();
        for (StonecutterInterchange.Spec spec : specs) {
            assertTrue(targets.add(spec.target()), "同一目标生成了多条规格：" + spec.target());
            List<String> tier = TIERS.get(spec.zincCount());
            assertNotNull(tier, "出现了未知产率档 " + spec.zincCount());
            Set<ResourceLocation> tierIds = idsOf(tier);
            assertTrue(tierIds.contains(spec.target()), "目标必须属于同档：" + spec.target());
            assertEquals(tier.size() - 1, spec.others().size(),
                    spec.target() + " 的材料应恰好是同档其余 " + (tier.size() - 1) + " 项");
            assertFalse(spec.others().contains(spec.target()), "自己的材料里不得出现自己：" + spec.target());
            Set<ResourceLocation> union = new LinkedHashSet<>(spec.others());
            union.add(spec.target());
            assertEquals(tierIds, union, "目标 + others 必须恰好覆盖整个同档组：" + spec.zincCount());
        }
        assertEquals(40, targets.size(), "40 个不同的目标");
    }

    /** count=6 的伪装梯子是单成员档：它自己是候选，但不生成任何互转，也不出现在别人的材料里。 */
    @Test
    void singleMemberTierProducesNoSpec() {
        StonecutterInterchange.Scan scan = StonecutterInterchange.scan(allTierEntries());
        assertTrue(scan.candidates().contains(new StonecutterInterchange.Candidate(LADDER, 6)),
                "伪装梯子应作为候选出现");
        List<StonecutterInterchange.Spec> specs = StonecutterInterchange.specs(scan.candidates());
        assertTrue(specs.stream().noneMatch(spec -> spec.target().equals(LADDER)),
                "单成员档不得生成目标条目");
        assertTrue(specs.stream().noneMatch(spec -> spec.others().contains(LADDER)),
                "单成员档不得混进其它档的材料");
    }

    /** 同产物同产率去重；同产物不同产率则把该产物从全部组排除，并留下冲突记录。 */
    @Test
    void duplicateYieldsAreDedupedAndConflictsExcluded() {
        List<StonecutterInterchange.Entry> entries = new ArrayList<>();
        entries.add(zincEntry(STAIRS.toString(), 4));
        entries.add(zincEntry(STAIRS.toString(), 4));
        entries.add(zincEntry(SLAB.toString(), 2));
        entries.add(zincEntry(SLAB.toString(), 8));

        StonecutterInterchange.Scan scan = StonecutterInterchange.scan(entries);
        assertEquals(4, scan.zincRecipeCount());
        assertEquals(List.of(new StonecutterInterchange.Candidate(STAIRS, 4)), scan.candidates(),
                "同产率重复必须去重成一条");
        assertEquals(1, scan.conflicts().size(), "只有伪装台阶是冲突项，实际 " + scan.conflicts());
        assertEquals(SLAB, scan.conflicts().get(0).itemId());
        assertEquals(List.of(2, 8), scan.conflicts().get(0).zincCounts(), "冲突记录必须带上两个产率");

        List<StonecutterInterchange.Spec> specs = StonecutterInterchange.specs(scan.candidates());
        assertTrue(specs.stream().noneMatch(spec -> spec.target().equals(SLAB)), "冲突项不得出现在任何组");
        assertTrue(specs.stream().noneMatch(spec -> spec.others().contains(SLAB)), "冲突项不得当材料");
        assertTrue(specs.isEmpty(), "只剩台阶一个候选，单成员档不生成互转");
    }

    /** 产物口径：命名空间 create/copycats、路径 copycat_ 前缀、BlockItem、产量正数，缺一不可。 */
    @Test
    void resultShapeFiltersOutNonCopycatItems() {
        List<StonecutterInterchange.Entry> entries = new ArrayList<>();
        entries.add(zincEntry("copyfoxies:copycat_block", 4));     // CopyFoxies：命名空间排除
        entries.add(zincEntry("dndecor:zinc_floor", 4));           // Design-n-Decor：非伪装
        entries.add(zincEntry("copycats:zinc_block", 4));          // 命名空间对、路径无 copycat_
        entries.add(new StonecutterInterchange.Entry(LADDER, 4, false, zincIngredients())); // 非 BlockItem
        entries.add(new StonecutterInterchange.Entry(LADDER, 0, true, zincIngredients()));  // 产量 0
        entries.add(zincEntry(LAYER.toString(), 8));               // 唯一合格项

        StonecutterInterchange.Scan scan = StonecutterInterchange.scan(entries);
        assertEquals(6, scan.zincRecipeCount(), "单材料锌配方共 6 条（含被结果口径排除的）");
        assertEquals(List.of(new StonecutterInterchange.Candidate(LAYER, 8)), scan.candidates(),
                "只有 copycats:copycat_layer 同时满足命名空间 / 前缀 / BlockItem / 产量");
    }

    /** 材料口径：只认单材料且精确等于锌标签或锌锭物品的形式；多材料与其它标签都不算。 */
    @Test
    void zincIngredientMustMatchExactly() {
        Ingredient zincTag = Ingredient.of(StonecutterInterchange.ZINC_TAG);
        Ingredient copperTag = tag("c:ingots/copper");
        Ingredient saltTag = tag("c:salt");
        Ingredient zincItemLike = tag("dimblend_test:zinc_item_probe");

        StonecutterInterchange.Scan scan = StonecutterInterchange.scan(List.of(
                new StonecutterInterchange.Entry(STAIRS, 4, true, List.of(zincTag)),
                new StonecutterInterchange.Entry(STAIRS, 4, true, List.of(copperTag)),
                new StonecutterInterchange.Entry(STAIRS, 4, true, List.of(zincTag, saltTag)),
                new StonecutterInterchange.Entry(STAIRS, 4, true, List.of(zincItemLike))),
                zincTag, zincItemLike);
        assertEquals(2, scan.zincRecipeCount(), "标签形式与物品形式各算一条，其它标签与多材料都不算");
        assertEquals(1, scan.candidates().size(), "同一产物同产率去重后只剩一条候选");
        assertEquals(STAIRS, scan.candidates().get(0).itemId());

        StonecutterInterchange.Scan tagOnly = StonecutterInterchange.scan(List.of(
                new StonecutterInterchange.Entry(STAIRS, 4, true, List.of(zincTag)),
                new StonecutterInterchange.Entry(STAIRS, 4, true, List.of(zincItemLike))),
                zincTag, null);
        assertEquals(1, tagOnly.zincRecipeCount(), "锌锭物品未注册时，裸物品写法不得被误认成锌配方");
    }

    /** 一条规格 -&gt; 一条配方：其余 N−1 个成员合并成<b>一个</b> Ingredient，产物固定 1 个。 */
    @Test
    void oneIngredientMergesTheOtherTierMembers() {
        ResourceLocation stone = ResourceLocation.parse("minecraft:stone");
        ResourceLocation dirt = ResourceLocation.parse("minecraft:dirt");
        ResourceLocation gravel = ResourceLocation.parse("minecraft:gravel");
        StonecutterInterchange.Spec spec = new StonecutterInterchange.Spec(3, stone, List.of(dirt, gravel));

        RecipeHolder<StonecutterRecipe> holder = StonecutterInterchange.recipeFor(spec);
        assertNotNull(holder, "三个原版方块都在注册表里，配方必须构造成功");
        assertEquals(StonecutterInterchange.recipeId(stone), holder.id(), "ID 必须由目标物品拼出");
        assertEquals(1, holder.value().getIngredients().size(),
                "整条配方只能有一个材料条目（不是 N−1 个独立条目）");
        Ingredient ingredient = holder.value().getIngredients().get(0);
        ItemStack[] members = ingredient.getItems();
        assertEquals(2, members.length, "两个同档成员必须合并进同一个 Ingredient");
        assertTrue(Arrays.stream(members).anyMatch(stack -> stack.is(Items.DIRT)),
                "材料必须含同档成员 dirt");
        assertTrue(Arrays.stream(members).anyMatch(stack -> stack.is(Items.GRAVEL)),
                "材料必须含同档成员 gravel");
        assertTrue(ingredient.test(new ItemStack(Items.DIRT)), "把同档成员 dirt 放进切石机必须被识别");
        assertTrue(ingredient.test(new ItemStack(Items.GRAVEL)), "把同档成员 gravel 放进切石机必须被识别");
        assertFalse(ingredient.test(new ItemStack(Items.STONE)), "目标方块不能当自己的材料");

        ItemStack result = holder.value().getResultItem(RegistryAccess.EMPTY);
        assertEquals(Items.STONE, result.getItem(), "产物是目标方块");
        assertEquals(1, result.getCount(), "互转产物固定 1 个（切石机一次只切一个）");
    }

    /**
     * 真实 {@code RecipeManager} 上跑一遍 {@link StonecutterInterchange#inject}：原版物品产物被
     * 命名空间 / 前缀口径拒绝，因此不改配方表、返回 0。用于证明快照读取与注入入口在真实
     * 管理器上不抛异常（真正的 40 条注入要 copycats 物品，见类注释）。
     */
    @Test
    void injectToleratesRealManagerWithoutCopycatItems() {
        RecipeManager manager = new RecipeManager(RegistryAccess.EMPTY);
        List<RecipeHolder<?>> recipes = new ArrayList<>();
        recipes.add(stonecutter("test:stone_from_zinc", Items.STONE, 1));
        recipes.add(stonecutter("test:dirt_from_zinc", Items.DIRT, 1));
        manager.replaceRecipes(recipes);

        int added = StonecutterInterchange.inject(manager, RegistryAccess.EMPTY);
        assertEquals(0, added, "没有 create / copycats 命名空间的伪装方块，不得生成任何互转");
        assertEquals(2, manager.getRecipes().size(), "原配方表必须原样保留");
    }

    private static RecipeHolder<StonecutterRecipe> stonecutter(String id, Item result, int count) {
        return new RecipeHolder<>(ResourceLocation.parse(id), new StonecutterRecipe("",
                Ingredient.of(StonecutterInterchange.ZINC_TAG), new ItemStack(result, count)));
    }

    /** 已占用 ID（用户/三方数据包）保留原条目并跳过；重复注入第二轮全部走跳过分支，天然幂等。 */
    @Test
    void planSkipsOccupiedIdsAndIsIdempotent() {
        List<StonecutterInterchange.Spec> specs = specsOf(allTierEntries());
        StonecutterInterchange.Plan first = StonecutterInterchange.plan(specs, Set.of());
        assertEquals(40, first.pending().size(), "首次运行应生成全部 40 条");
        assertTrue(first.skipped().isEmpty());

        Set<ResourceLocation> afterFirstRound = new LinkedHashSet<>();
        for (StonecutterInterchange.Spec spec : first.pending()) {
            afterFirstRound.add(StonecutterInterchange.recipeId(spec.target()));
        }
        StonecutterInterchange.Plan second = StonecutterInterchange.plan(specs, afterFirstRound);
        assertTrue(second.pending().isEmpty(), "第二轮不得重复生成已存在的 40 条");
        assertEquals(40, second.skipped().size(), "重复注入的 40 条全部应走「已占用」分支");

        Set<ResourceLocation> oneOccupied = Set.of(StonecutterInterchange.recipeId(STAIRS));
        StonecutterInterchange.Plan third = StonecutterInterchange.plan(specs, oneOccupied);
        assertEquals(39, third.pending().size(), "只被占一条时其余 39 条照常生成");
        assertEquals(List.of(STAIRS), third.skipped().stream()
                .map(StonecutterInterchange.Spec::target).toList(), "被占用的必须是伪装楼梯那一条");
        List<StonecutterInterchange.Spec> expectedPending = specs.stream()
                .filter(spec -> !spec.target().equals(STAIRS))
                .toList();
        assertEquals(expectedPending, third.pending(), "生成顺序必须稳定（与 specs 顺序一致）");
    }

    /** 没有锌锭配方 / 空规格集时不产生任何规划，也不崩。 */
    @Test
    void emptyInputsAreSafe() {
        assertTrue(StonecutterInterchange.specs(List.of()).isEmpty());
        StonecutterInterchange.Scan empty = StonecutterInterchange.scan(List.of());
        assertEquals(0, empty.zincRecipeCount());
        assertTrue(empty.candidates().isEmpty());
        assertTrue(StonecutterInterchange.plan(List.of(), Set.of()).pending().isEmpty());
    }

    // —— 辅助 ——

    private static List<StonecutterInterchange.Entry> allTierEntries() {
        List<StonecutterInterchange.Entry> entries = new ArrayList<>(41);
        TIERS.forEach((count, ids) -> ids.forEach(id -> entries.add(zincEntry(id, count))));
        return entries;
    }

    private static StonecutterInterchange.Entry zincEntry(String id, int count) {
        return new StonecutterInterchange.Entry(ResourceLocation.parse(id), count, true, zincIngredients());
    }

    private static List<Ingredient> zincIngredients() {
        return List.of(Ingredient.of(StonecutterInterchange.ZINC_TAG));
    }

    private static Ingredient tag(String id) {
        return Ingredient.of(TagKey.create(Registries.ITEM, ResourceLocation.parse(id)));
    }

    private static Set<ResourceLocation> idsOf(List<String> ids) {
        Set<ResourceLocation> result = new LinkedHashSet<>(ids.size());
        for (String id : ids) {
            result.add(ResourceLocation.parse(id));
        }
        return result;
    }

    private static Set<ResourceLocation> expectedItems() {
        Set<ResourceLocation> items = new LinkedHashSet<>(41);
        TIERS.values().forEach(ids -> items.addAll(idsOf(ids)));
        return items;
    }

    private static List<StonecutterInterchange.Spec> specsOf(List<StonecutterInterchange.Entry> entries) {
        return StonecutterInterchange.specs(StonecutterInterchange.scan(entries).candidates());
    }
}
