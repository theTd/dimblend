package dimblend.craft.recipe;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.StonecutterRecipe;

import dimblend.craft.DimblendCraft;

/**
 * 伪装方块切石机互转（2026-12-03 批次，需求 8）。
 *
 * <p>扫描当前<b>已加载</b>的「锌锭 -&gt; 伪装方块」切石配方，按单次产率分档；同档的 N 个成员
 * 互为可切材料，为每个目标生成一条「其余 N−1 个成员合成一个 Ingredient -&gt; 1 个目标」的
 * {@link StonecutterRecipe}。放任意同档成员进切石机时，列表里就恰好出现除它自己以外的
 * N−1 个产物，既不会出现 A-&gt;A，也不会有 N×(N−1) 条重复条目。</p>
 *
 * <p>为什么在运行期生成而不是写 40 个静态 JSON：静态配方要逐个补 {@code neoforge:mod_loaded}
 * 并按 copycats 的 feature 开关同步，任一 feature 被关都会让引用该物品的静态配方解析失败；
 * 运行期方案天然跟随实际加载集，上游增删伪装方块也自动跟随。</p>
 *
 * <p>过滤口径（全部按 2026-12-03 全包逐 jar 扫描取证）：</p>
 * <ul>
 *   <li>只认 {@link StonecutterRecipe}，材料必须<b>恰一项</b>且精确等于
 *       {@code #c:ingots/zinc}（70 条上游锌切石配方全部写这个标签，唯一成员是
 *       {@code create:zinc_ingot}），或精确等于单项 {@code create:zinc_ingot}。
 *       这里只用 {@link Ingredient#equals} 比较标签位置 / 物品，<b>不调用</b>
 *       {@code Ingredient#getItems()} / {@code #test()}：重载阶段物品标签尚未绑定，
 *       提前解析会把「Empty Tag」占位永久缓存进 Ingredient；</li>
 *   <li>产物必须是<b>非空</b> {@link BlockItem}，命名空间为 {@code create} 或 {@code copycats}，
 *       路径以 {@code copycat_} 开头，数量为正数 —— 以此排除 CopyFoxies
 *       （{@code copyfoxies} 命名空间 11 条）、Design-n-Decor 的 9 条非伪装锌件
 *       （{@code dndecor}）、Create Connected 的同名伪装（本包条件下不加载）与
 *       Create Propulsion 的 {@code copycat_wing_from_zinc}（材料不是锌锭）；</li>
 *   <li>没有锌锭切石配方的伪装物品（{@code copycat_cogwheel}、{@code copycat_bars}、
 *       {@code copycat_iron_door} 等 9 个）与额外的非锌成本物品不进入网络。</li>
 * </ul>
 *
 * <p>产率处理：同产物同产率去重；同一产物出现两个产率时把该产物从<b>所有组</b>排除，
 * 并汇总一条 WARN —— 否则玩家可以在低产率配方与高产率配方之间套利。</p>
 *
 * <p>稳定 ID：{@code dimblend_craft:copycat_interchange/<目标 namespace>/<目标 path>}。
 * 若该 ID 已被用户/三方数据包占用，保留原条目并跳过生成（{@code replaceRecipes} 的
 * ImmutableMap 遇到重复键会直接抛异常）；重复调用 {@link #inject} 不会产生重复键，
 * 第二次调用全部走「已占用」分支、返回 0。</p>
 */
public final class StonecutterInterchange {

    /** 生成条目的命名空间（本 mod）。 */
    private static final String ID_NAMESPACE = DimblendCraft.MODID;

    /** 生成条目 ID 的路径前缀：{@code copycat_interchange/<target namespace>/<target path>}。 */
    private static final String ID_PATH_PREFIX = "copycat_interchange/";

    /** 锌锭标签：上游 70 条锌切石配方全部写它，唯一成员是 {@code create:zinc_ingot}。 */
    static final TagKey<Item> ZINC_TAG =
            TagKey.create(Registries.ITEM, ResourceLocation.parse("c:ingots/zinc"));

    /** 锌锭物品：用于识别直接写 {@code {"item":"create:zinc_ingot"}} 的配方。 */
    private static final ResourceLocation ZINC_INGOT_ID = ResourceLocation.parse("create:zinc_ingot");

    /** 允许参与互转的产物命名空间（CopyFoxies / dndecor / createpropulsion 一律排除）。 */
    private static final Set<String> RESULT_NAMESPACES = Set.of("create", "copycats");

    /** 伪装方块物品的路径前缀。 */
    private static final String RESULT_PATH_PREFIX = "copycat_";

    private StonecutterInterchange() {
    }

    /**
     * 扫描当前配方表并注入互转配方，返回本次新增的条数（重复调用返回 0）。
     *
     * <p>调用点：{@link RecipeEditReloadListener#apply}，在
     * {@link RecipeEditApplicator#apply} 之后、{@link RecipeIngredientReloadFilter#defer} 之前。
     * 放在规则编辑之后，分组反映本轮规则结果；只在本轮确有新增时才调用一次
     * {@link RecipeManager#replaceRecipes}。</p>
     */
    public static int inject(RecipeManager recipeManager, HolderLookup.Provider registries) {
        List<RecipeHolder<?>> existing = List.copyOf(recipeManager.getRecipes());
        Scan scan = scan(snapshot(existing, registries));
        List<Spec> specs = specs(scan.candidates());
        Set<ResourceLocation> occupied = new LinkedHashSet<>(existing.size());
        for (RecipeHolder<?> holder : existing) {
            occupied.add(holder.id());
        }
        Plan plan = plan(specs, occupied);
        warnConflicts(scan.conflicts());
        warnOccupied(plan.skipped());

        List<RecipeHolder<?>> additions = new ArrayList<>(plan.pending().size());
        for (Spec spec : plan.pending()) {
            RecipeHolder<StonecutterRecipe> holder = recipeFor(spec);
            if (holder != null) {
                additions.add(holder);
            }
        }
        if (!additions.isEmpty()) {
            List<RecipeHolder<?>> merged = new ArrayList<>(existing.size() + additions.size());
            merged.addAll(existing);
            merged.addAll(additions);
            recipeManager.replaceRecipes(merged);
        }
        logSummary(scan, specs, plan, additions.size());
        return additions.size();
    }

    /**
     * 把一条规格变成实际配方：其余 N−1 个同档成员合并成<b>同一个</b> {@link Ingredient}
     * （{@code Ingredient.of(Stream<ItemStack>)}），产物固定 1 个 —— 切石机一次只切一个。
     * 目标或同档物品不在注册表时返回 null 并告警（正常不可能发生）。
     */
    static RecipeHolder<StonecutterRecipe> recipeFor(Spec spec) {
        Item target = BuiltInRegistries.ITEM.getOptional(spec.target()).orElse(null);
        if (target == null) {
            // 候选本身来自注册表，走到这里说明注册表在中途变化（重建中），跳过该条即可。
            DimblendCraft.LOGGER.warn("[配方] 切石机互转：目标物品 {} 不在物品注册表，跳过该条", spec.target());
            return null;
        }
        List<ItemStack> others = new ArrayList<>(spec.others().size());
        for (ResourceLocation other : spec.others()) {
            Item otherItem = BuiltInRegistries.ITEM.getOptional(other).orElse(null);
            if (otherItem == null) {
                DimblendCraft.LOGGER.warn("[配方] 切石机互转：同档物品 {} 不在物品注册表，跳过 {} 的互转",
                        other, spec.target());
                return null;
            }
            others.add(new ItemStack(otherItem));
        }
        Ingredient ingredient = Ingredient.of(others.stream());
        return new RecipeHolder<>(recipeId(spec.target()),
                new StonecutterRecipe("", ingredient, new ItemStack(target, 1)));
    }

    /**
     * 从配方表里取只读快照。{@link StonecutterRecipe#getResultItem} 直接返回内部栈，
     * 物品 id 一律走 {@link BuiltInRegistries#ITEM} 反查，避免依赖物品自带 key 的阶段问题。
     */
    private static List<Entry> snapshot(Collection<? extends RecipeHolder<?>> recipes,
            HolderLookup.Provider registries) {
        List<Entry> entries = new ArrayList<>(recipes.size());
        for (RecipeHolder<?> holder : recipes) {
            if (!(holder.value() instanceof StonecutterRecipe recipe)) {
                continue;
            }
            ItemStack result = recipe.getResultItem(registries);
            if (result.isEmpty()) {
                continue;
            }
            ResourceLocation resultId = BuiltInRegistries.ITEM.getKey(result.getItem());
            if (resultId == null) {
                continue;
            }
            entries.add(new Entry(resultId, result.getCount(), result.getItem() instanceof BlockItem,
                    List.copyOf(recipe.getIngredients())));
        }
        return entries;
    }

    /** 扫描入口：锌锭物品存在时同时接受「标签」与「直接写物品」两种写法。 */
    static Scan scan(List<Entry> entries) {
        Ingredient zincTag = Ingredient.of(ZINC_TAG);
        Item zincItem = BuiltInRegistries.ITEM.getOptional(ZINC_INGOT_ID).orElse(null);
        return scan(entries, zincTag, zincItem == null ? null : Ingredient.of(zincItem));
    }

    /**
     * 纯判断：挑出候选并把同产物多产率的项整项排除。
     *
     * @param zincItem 锌锭物品材料的等值形式；{@code create:zinc_ingot} 未注册时为 null
     */
    static Scan scan(List<Entry> entries, Ingredient zincTag, Ingredient zincItem) {
        int zincRecipes = 0;
        // 产物 id -> 出现过的产率，只为「锌 + 符合结果口径」的条目收集。
        Map<ResourceLocation, Set<Integer>> yields = new LinkedHashMap<>();
        for (Entry entry : entries) {
            if (entry.ingredients().size() != 1 || !isZinc(entry.ingredients().get(0), zincTag, zincItem)) {
                continue;
            }
            zincRecipes++;
            if (!isInterchangeResult(entry.resultId(), entry.blockItem(), entry.resultCount())) {
                continue;
            }
            yields.computeIfAbsent(entry.resultId(), key -> new LinkedHashSet<>(2)).add(entry.resultCount());
        }
        List<Candidate> candidates = new ArrayList<>(yields.size());
        List<Conflict> conflicts = new ArrayList<>();
        for (Map.Entry<ResourceLocation, Set<Integer>> entry : yields.entrySet()) {
            Set<Integer> counts = entry.getValue();
            if (counts.size() > 1) {
                conflicts.add(new Conflict(entry.getKey(), List.copyOf(counts)));
            } else {
                candidates.add(new Candidate(entry.getKey(), counts.iterator().next()));
            }
        }
        return new Scan(List.copyOf(candidates), List.copyOf(conflicts), zincRecipes);
    }

    /** 材料精确等于锌标签或锌锭物品；其它标签、空材料与复合材料都不算。 */
    static boolean isZinc(Ingredient ingredient, Ingredient zincTag, Ingredient zincItem) {
        return ingredient.equals(zincTag) || zincItem != null && ingredient.equals(zincItem);
    }

    /** 产物口径：非空 BlockItem、{@code create}/{@code copycats} 命名空间、{@code copycat_} 前缀、正数产量。 */
    static boolean isInterchangeResult(ResourceLocation resultId, boolean blockItem, int resultCount) {
        return blockItem
                && resultCount > 0
                && RESULT_NAMESPACES.contains(resultId.getNamespace())
                && resultId.getPath().startsWith(RESULT_PATH_PREFIX);
    }

    /**
     * 纯函数：候选 -&gt; 互转规格。按产率分组（产率升序）、组内按物品 ID 排序；
     * 组大小 N &gt;= 2 的每个目标生成一条规格，材料是组内其余 N−1 个成员；N = 1 的组跳过。
     */
    public static List<Spec> specs(List<Candidate> candidates) {
        Map<Integer, List<ResourceLocation>> byYield = new TreeMap<>();
        for (Candidate candidate : candidates) {
            byYield.computeIfAbsent(candidate.zincCount(), key -> new ArrayList<>()).add(candidate.itemId());
        }
        List<Spec> specs = new ArrayList<>();
        for (Map.Entry<Integer, List<ResourceLocation>> entry : byYield.entrySet()) {
            List<ResourceLocation> group = entry.getValue();
            group.sort(Comparator.comparing(ResourceLocation::toString));
            if (group.size() < 2) {
                continue;
            }
            for (ResourceLocation target : group) {
                List<ResourceLocation> others = group.stream()
                        .filter(member -> !member.equals(target))
                        .toList();
                specs.add(new Spec(entry.getKey(), target, others));
            }
        }
        return List.copyOf(specs);
    }

    /** 稳定 ID：{@code dimblend_craft:copycat_interchange/<target namespace>/<target path>}。 */
    static ResourceLocation recipeId(ResourceLocation target) {
        return ResourceLocation.fromNamespaceAndPath(ID_NAMESPACE,
                ID_PATH_PREFIX + target.getNamespace() + "/" + target.getPath());
    }

    /** 纯函数：已占用 ID 的规格跳过（保留原条目），其余按输入顺序留下。 */
    static Plan plan(List<Spec> specs, Set<ResourceLocation> occupied) {
        List<Spec> pending = new ArrayList<>(specs.size());
        List<Spec> skipped = new ArrayList<>();
        for (Spec spec : specs) {
            if (occupied.contains(recipeId(spec.target()))) {
                skipped.add(spec);
            } else {
                pending.add(spec);
            }
        }
        return new Plan(List.copyOf(pending), List.copyOf(skipped));
    }

    private static void warnConflicts(List<Conflict> conflicts) {
        for (Conflict conflict : conflicts) {
            DimblendCraft.LOGGER.warn("[配方] 切石机互转：伪装方块 {} 有多个锌锭产率 {}，已从互转网络排除（防套利）",
                    conflict.itemId(), conflict.zincCounts());
        }
    }

    /** 已占用 ID 汇总一条 WARN：优先保留数据包原条目，绝不覆盖。 */
    private static void warnOccupied(List<Spec> skipped) {
        if (skipped.isEmpty()) {
            return;
        }
        StringBuilder sample = new StringBuilder();
        int shown = Math.min(5, skipped.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sample.append("、");
            }
            sample.append(recipeId(skipped.get(i).target()));
        }
        DimblendCraft.LOGGER.warn("[配方] 切石机互转：{} 条候选 ID 已被数据包占用，保留原条目并跳过生成：{}{}",
                skipped.size(), sample.toString(), skipped.size() > shown ? " …" : "");
    }

    /** 每轮汇总：多少候选、多少可互转、生成/跳过几条、分档规模。 */
    private static void logSummary(Scan scan, List<Spec> specs, Plan plan, int added) {
        if (scan.zincRecipeCount() == 0) {
            DimblendCraft.LOGGER.info("[配方] 切石机互转：未发现锌锭切石配方（Create / Copycats 未安装或缺配方），跳过");
            return;
        }
        if (scan.candidates().isEmpty()) {
            DimblendCraft.LOGGER.warn("[配方] 切石机互转：扫描到 {} 条锌锭切石配方，但没有符合条件的伪装方块候选"
                    + "（上游配方结构可能变化）", scan.zincRecipeCount());
            return;
        }
        if (specs.isEmpty()) {
            DimblendCraft.LOGGER.info("[配方] 切石机互转：{} 个伪装方块候选全部属于单成员档，没有可生成的互转",
                    scan.candidates().size());
            return;
        }
        DimblendCraft.LOGGER.info("[配方] 切石机互转：伪装方块 {} 个、生成 {} 条、已占用跳过 {} 条；分档 {}",
                scan.candidates().size(), added, plan.skipped().size(), describeGroups(scan.candidates()));
    }

    /** 分档描述：{@code count=1:10、2:6 …}，单成员档标注「(跳过)」。 */
    private static String describeGroups(List<Candidate> candidates) {
        Map<Integer, Integer> groupSizes = new TreeMap<>();
        for (Candidate candidate : candidates) {
            groupSizes.merge(candidate.zincCount(), 1, Integer::sum);
        }
        StringBuilder text = new StringBuilder();
        groupSizes.forEach((count, size) -> {
            if (text.length() > 0) {
                text.append("、");
            }
            text.append("count=").append(count).append(':').append(size);
            if (size < 2) {
                text.append("(跳过)");
            }
        });
        return text.length() == 0 ? "无" : text.toString();
    }

    /** 单个「锌锭 -&gt; 伪装方块」切石配方：产物物品与单次产率。 */
    public record Candidate(ResourceLocation itemId, int zincCount) {

        public Candidate {
            Objects.requireNonNull(itemId, "itemId");
        }
    }

    /** 一条互转规格：产率档、目标产物、其余同档成员（生成时合并成单个 {@link Ingredient}）。 */
    public record Spec(int zincCount, ResourceLocation target, List<ResourceLocation> others) {

        public Spec {
            Objects.requireNonNull(target, "target");
            others = List.copyOf(others);
        }
    }

    /** 同产物多产率冲突：该产物已从全部组排除。 */
    record Conflict(ResourceLocation itemId, List<Integer> zincCounts) {
    }

    /** 一次扫描结果。{@code zincRecipeCount} 用于区分「mod 未装」与「装了但结构变了」。 */
    record Scan(List<Candidate> candidates, List<Conflict> conflicts, int zincRecipeCount) {
    }

    /** 已占用 ID 的规划结果。 */
    record Plan(List<Spec> pending, List<Spec> skipped) {
    }

    /** 单条切石配方的只读快照：注册表相关的取数在 {@link #snapshot} 做，判断逻辑保持纯函数。 */
    record Entry(ResourceLocation resultId, int resultCount, boolean blockItem, List<Ingredient> ingredients) {

        Entry {
            Objects.requireNonNull(resultId, "resultId");
            ingredients = List.copyOf(ingredients);
        }
    }
}
