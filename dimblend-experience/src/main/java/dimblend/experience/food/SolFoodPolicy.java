package dimblend.experience.food;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dimblend.experience.DimBlend;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.GrowingPlantBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.neoforged.fml.ModList;

/**
 * SOL 满饥饿度食物策略（批次 1212，用户锁定口径）。
 *
 * <p>目标人群 = SOL 会追踪的可食用物（{@code nutrition >= minimumFoodValue}，默认 1），
 * 排除显式豁免（原版金苹果/附魔金苹果/紫颂果/迷之炖菜、豆汁）与烤串（用户锁定：
 * {@code 烤串暂留原设定}，保留 Grilling 自己的满饥饿度开关）。</p>
 *
 * <p>三级判定（纯函数部分与注册表解耦，{@link SolFoodPolicyTest} 直接覆盖）：</p>
 *
 * <ul>
 *   <li><b>条目 1</b>：自然掉落（{@code blocks/}、{@code entities/}、
 *       {@code gameplay/fishing/}、{@code shearing/}）里能直接掉出 → 受限。
 *       箱子/考古/陶罐/发射器/结构容器方块（古瓶、可疑沙砾）不算；放置类食物方块
 *       （菜品 {@code FoodBiteBlock}、蛋糕，状态机里带 {@code bites} 属性）敲掉自己
 *       不算直接掉落——否则 64 个放下去的菜会被误判成 A 档。</li>
 *   <li><b>条目 2</b>：一步配方。配方结果 = 该食物、非 special；每个材料展开成物品集合
 *       （标签任一成员即可），先排除结果自身（防 {@code fried_egg} 在 {@code #c:eggs}
 *       里的自引用）；有可食材料时，<b>每一个</b>可食材料都必须「任一非自身成员在条目 1」
 *       才限制该食物。0 个可食材料 = 空真 → <b>不受限</b>（用户锁定）。多配方：任一配方
 *       限制即受限。</li>
 *   <li><b>条目 3</b>：其余保持原 {@code alwaysEdible} 行为。</li>
 * </ul>
 *
 * <p>服务端在 {@code ServerStartedEvent} / {@code OnDatapackSyncEvent} 重算，结果按物品
 * 注册表 id 压成 {@link BitSet} 发给客户端；使用入口由 3 个 mixin 在
 * {@code !player.canEat(false)} 且受限时拦下。</p>
 */
public final class SolFoodPolicy {
    private static final int DEFAULT_MIN_FOOD_VALUE = 1;
    private static final String GRILLING_NAMESPACE = "kaleidoscope_grilling";

    private static final ResourceLocation DOUZHI =
            ResourceLocation.fromNamespaceAndPath("kaleidoscope_chinesefood", "douzhi");
    private static final Set<ResourceLocation> EXPLICIT_EXEMPT = Set.of(
            ResourceLocation.withDefaultNamespace("golden_apple"),
            ResourceLocation.withDefaultNamespace("enchanted_golden_apple"),
            ResourceLocation.withDefaultNamespace("chorus_fruit"),
            ResourceLocation.withDefaultNamespace("suspicious_stew"),
            DOUZHI);

    private static final List<String> NATURAL_TABLE_PREFIXES =
            List.of("blocks/", "entities/", "gameplay/fishing/", "shearing/");
    private static final List<String> NON_NATURAL_MARKERS =
            List.of("chests/", "archaeology/", "pots/", "dispensers/", "ancient_vase", "suspicious_");

    private static final FileToIdConverter LOOT_TABLES = FileToIdConverter.json("loot_table");

    private static volatile BitSet serverRestricted = new BitSet();
    private static volatile boolean serverComputed;

    private SolFoodPolicy() {
    }

    // ------------------------------------------------------------------
    // 纯规则（不碰注册表，单测直接调用）
    // ------------------------------------------------------------------

    /** 用户锁定的显式豁免：原版 4 项 + 豆汁。 */
    static boolean isExplicitExempt(ResourceLocation itemId) {
        return itemId != null && EXPLICIT_EXEMPT.contains(itemId);
    }

    /** 烤串/烤串盘保留 Grilling 自己的满饥饿度设定（物品 id 全部以 skewer 结尾）。 */
    static boolean isSkewer(ResourceLocation itemId) {
        return itemId != null
                && GRILLING_NAMESPACE.equals(itemId.getNamespace())
                && itemId.getPath().contains("skewer");
    }

    /**
     * 只认自然掉落表：方块/生物/钓鱼/剪毛。箱子、考古、陶罐、发射器与结构容器方块
     * （古瓶、可疑沙/砾）一律排除；{@code gameplay/} 下只有 {@code fishing/} 算。
     */
    static boolean isNaturalDropTable(ResourceLocation tableId) {
        if (tableId == null) {
            return false;
        }
        String path = tableId.getPath();
        for (String marker : NON_NATURAL_MARKERS) {
            if (path.contains(marker)) {
                return false;
            }
        }
        for (String prefix : NATURAL_TABLE_PREFIXES) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 放置类食物方块（菜品 {@code FoodBiteBlock}、蛋糕、可放置的成菜）敲掉会掉自己。
     * 这些自掉落不算「自然掉落」，否则整盘菜都会被误判成条目 1。
     *
     * <p>三条判据：</p>
     * <ol>
     *   <li>状态机里有整数 {@code bites}（原版蛋糕、森罗菜品方块）；</li>
     *   <li>否则看方块物品是否可食，且不是生长阶段方块——{@code age} 属性、BushBlock
     *       （原版作物/浆果丛）、GrowingPlantBlock（藤/海带）、StemBlock 一律不算。
     *       这样 {@code tomato_crop -> tomato}、{@code carrots -> carrot}、
     *       {@code sweet_berry_bush -> sweet_berries} 仍是「作物自然掉落」。</li>
     *   <li>非食物方块物品（家具、锅、砧板）根本不进集合。</li>
     * </ol>
     */
    static boolean isPlacedFoodBlock(Block block) {
        var definition = block.getStateDefinition();
        if (definition.getProperty("bites") instanceof IntegerProperty) {
            return true;
        }
        if (definition.getProperty("age") instanceof IntegerProperty
                || block instanceof BushBlock
                || block instanceof GrowingPlantBlock
                || block instanceof StemBlock) {
            return false;
        }
        Item item = block.asItem();
        return item != Items.AIR && item.getDefaultInstance().getFoodProperties(null) != null;
    }

    /**
     * 从一张表的掉落集合里剔除「该表所属放置类食物方块」的自掉落（不改原集合）。
     * 只认本表的方块物品，避免把别处掉落下来的同名菜品误判成自掉落。
     */
    static Set<ResourceLocation> withoutPlacedFoodSelfDrops(Set<ResourceLocation> drops,
                                                             Set<ResourceLocation> placedFoodItems) {
        if (drops.isEmpty() || placedFoodItems.isEmpty()) {
            return drops;
        }
        Set<ResourceLocation> filtered = null;
        for (ResourceLocation drop : drops) {
            if (placedFoodItems.contains(drop)) {
                if (filtered == null) {
                    filtered = new HashSet<>(drops);
                }
                filtered.remove(drop);
            }
        }
        return filtered == null ? drops : filtered;
    }

    /**
     * 单个配方是否限制结果食物。
     *
     * @param candidate     配方结果物品
     * @param ingredients   每个材料的物品集合（标签已展开）
     * @param tierOne       条目 1 集合
     * @param edible        SOL 追踪的可食集合（饮品已排除）
     */
    static boolean recipeRestricts(ResourceLocation candidate,
                                   List<Set<ResourceLocation>> ingredients,
                                   java.util.function.Predicate<ResourceLocation> tierOne,
                                   java.util.function.Predicate<ResourceLocation> edible) {
        int edibleIngredients = 0;
        for (Set<ResourceLocation> items : ingredients) {
            boolean anyEdible = false;
            boolean anyDirect = false;
            for (ResourceLocation itemId : items) {
                if (candidate.equals(itemId) || !edible.test(itemId)) {
                    continue;
                }
                anyEdible = true;
                if (tierOne.test(itemId)) {
                    anyDirect = true;
                }
            }
            if (!anyEdible) {
                continue;
            }
            if (!anyDirect) {
                return false;
            }
            edibleIngredients++;
        }
        // 用户锁定：0 可食原料不受限（空真不算限制）。
        return edibleIngredients > 0;
    }

    /** 多配方：任一配方限制即受限。 */
    static boolean tierTwoRestricted(ResourceLocation candidate,
                                     List<List<Set<ResourceLocation>>> recipes,
                                     java.util.function.Predicate<ResourceLocation> tierOne,
                                     java.util.function.Predicate<ResourceLocation> edible) {
        for (List<Set<ResourceLocation>> recipe : recipes) {
            if (recipeRestricts(candidate, recipe, tierOne, edible)) {
                return true;
            }
        }
        return false;
    }

    /** 满饥饿度且受限才拦；创造/仍需进食时放行。 */
    static boolean blocksEating(boolean canEatAtFullHunger, boolean restricted) {
        return restricted && !canEatAtFullHunger;
    }

    /**
     * 递归收集战利品表里的物品 id：{@code minecraft:item}、{@code minecraft:tag}（任一成员）、
     * 嵌套 {@code minecraft:loot_table}（引用或 inline），以及 group/alternatives/sequence
     * 的 {@code children}。函数只依赖注册表展开/嵌套解析两个回调，单测用假回调覆盖。
     */
    static void collectLootItemIds(JsonElement tableJson,
                                   Set<ResourceLocation> out,
                                   Function<ResourceLocation, Set<ResourceLocation>> tagExpander,
                                   Function<ResourceLocation, Set<ResourceLocation>> nestedTableResolver) {
        if (tableJson == null || !tableJson.isJsonObject()) {
            return;
        }
        JsonElement pools = tableJson.getAsJsonObject().get("pools");
        if (pools == null || !pools.isJsonArray()) {
            return;
        }
        for (JsonElement pool : pools.getAsJsonArray()) {
            if (!pool.isJsonObject()) {
                continue;
            }
            JsonElement entries = pool.getAsJsonObject().get("entries");
            if (entries == null || !entries.isJsonArray()) {
                continue;
            }
            for (JsonElement entry : entries.getAsJsonArray()) {
                collectLootEntry(entry, out, tagExpander, nestedTableResolver);
            }
        }
    }

    private static void collectLootEntry(JsonElement element,
                                         Set<ResourceLocation> out,
                                         Function<ResourceLocation, Set<ResourceLocation>> tagExpander,
                                         Function<ResourceLocation, Set<ResourceLocation>> nestedTableResolver) {
        if (element == null || !element.isJsonObject()) {
            return;
        }
        JsonObject entry = element.getAsJsonObject();
        String type = stringValue(entry.get("type"));
        if ("minecraft:item".equals(type)) {
            ResourceLocation id = resourceLocation(stringValue(entry.get("name")));
            if (id != null) {
                out.add(id);
            }
            return;
        }
        if ("minecraft:tag".equals(type)) {
            ResourceLocation id = resourceLocation(stringValue(entry.get("name")));
            if (id != null) {
                out.addAll(tagExpander.apply(id));
            }
            return;
        }
        if ("minecraft:loot_table".equals(type)) {
            JsonElement value = entry.get("value");
            if (value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                ResourceLocation id = resourceLocation(value.getAsString());
                if (id != null) {
                    out.addAll(nestedTableResolver.apply(id));
                }
            } else if (value != null && value.isJsonObject()) {
                collectLootItemIds(value, out, tagExpander, nestedTableResolver);
            }
            return;
        }
        JsonElement children = entry.get("children");
        if (children != null && children.isJsonArray()) {
            for (JsonElement child : children.getAsJsonArray()) {
                collectLootEntry(child, out, tagExpander, nestedTableResolver);
            }
        }
    }

    private static String stringValue(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
                ? element.getAsString() : null;
    }

    private static ResourceLocation resourceLocation(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(value);
        return id == null ? null : id;
    }

    // ------------------------------------------------------------------
    // 服务端计算
    // ------------------------------------------------------------------

    /** {@code ServerStartedEvent} / 登录 / {@code /reload} 的入口：重算并发布给 {@link #snapshotWords()}。 */
    public static void recompute(MinecraftServer server) {
        long started = System.nanoTime();
        BitSet computed = computeRestricted(server);
        serverRestricted = computed;
        serverComputed = true;
        DimBlend.LOGGER.info("SOL full-hunger policy: {} restricted foods in {} ms",
                computed.cardinality(), (System.nanoTime() - started) / 1_000_000L);
    }

    static BitSet computeRestricted(MinecraftServer server) {
        Set<ResourceLocation> edible = collectSolEdible();
        Map<ResourceLocation, Set<ResourceLocation>> placedFoodSelfDrops = collectPlacedFoodSelfDrops();
        Set<ResourceLocation> tierOne = collectTierOneDrops(server, edible, placedFoodSelfDrops);
        Map<ResourceLocation, List<List<Set<ResourceLocation>>>> recipes = groupRecipesByResult(server, edible);

        BitSet restricted = new BitSet();
        for (ResourceLocation itemId : edible) {
            if (isExplicitExempt(itemId) || isSkewer(itemId)) {
                continue;
            }
            boolean limited = tierOne.contains(itemId)
                    || tierTwoRestricted(itemId, recipes.getOrDefault(itemId, List.of()),
                            tierOne::contains, edible::contains);
            if (!limited) {
                continue;
            }
            Item item = BuiltInRegistries.ITEM.get(itemId);
            if (item == null || item == Items.AIR) {
                continue;
            }
            int registryId = BuiltInRegistries.ITEM.getId(item);
            if (registryId >= 0) {
                restricted.set(registryId);
            }
        }
        return restricted;
    }

    /** 当前受限集合的位图（按物品注册表 id 索引）。尚未计算时为全 0。 */
    public static long[] snapshotWords() {
        return serverRestricted.toLongArray();
    }

    public static boolean hasSnapshot() {
        return serverComputed;
    }

    /** 该物品是否在受限集合里：服务端读缓存，客户端读同步下来的位图。 */
    public static boolean isRestricted(Level level, Item item) {
        if (level == null || item == null || item == Items.AIR) {
            return false;
        }
        if (level.isClientSide) {
            return SolFoodClientState.isRestricted(item);
        }
        BitSet bits = serverRestricted;
        if (bits.isEmpty()) {
            return false;
        }
        int registryId = BuiltInRegistries.ITEM.getId(item);
        return registryId >= 0 && registryId < bits.size() && bits.get(registryId);
    }

    public static boolean shouldBlockEat(Level level, Player player, ItemStack stack) {
        return stack != null && !stack.isEmpty() && shouldBlockEat(level, player, stack.getItem());
    }

    public static boolean shouldBlockEat(Level level, Player player, Item item) {
        if (player == null || item == null || item == Items.AIR) {
            return false;
        }
        if (!isRestricted(level, item)) {
            return false;
        }
        return blocksEating(player.canEat(false), true);
    }

    // ------------------------------------------------------------------
    // 扫描
    // ------------------------------------------------------------------

    /**
     * SOL 追踪的可食集合：默认实例的 FOOD 属性、营养 >= minimumFoodValue、过 SOL 黑白名单。
     *
     * <p>SOL 不在场（或它的配置类解析失败）时返回空集合——没有 SOL 追踪就没人需要
     * 「满饥饿度受饱食度限制」，本模组不得擅自改变食物行为。</p>
     */
    static Set<ResourceLocation> collectSolEdible() {
        if (!SolCarrotBridge.isPresent()) {
            return Set.of();
        }
        int minimum = SolCarrotBridge.minimumFoodValue();
        Set<ResourceLocation> edible = new HashSet<>(1024);
        for (Item item : BuiltInRegistries.ITEM) {
            if (item == Items.AIR) {
                continue;
            }
            ItemStack prototype = item.getDefaultInstance();
            FoodProperties food = prototype.getFoodProperties(null);
            if (food == null || food.nutrition() < minimum) {
                continue;
            }
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(item);
            if (itemId == null || !SolCarrotBridge.allows(item)) {
                continue;
            }
            edible.add(itemId);
        }
        return edible;
    }

    /**
     * 放置类食物方块「战利品表 → 自身物品」映射：敲掉自己掉出来的那一格不算自然掉落。
     * 按表归属，多个方块共用一张表时合并集合。
     */
    static Map<ResourceLocation, Set<ResourceLocation>> collectPlacedFoodSelfDrops() {
        Map<ResourceLocation, Set<ResourceLocation>> selfDrops = new HashMap<>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!isPlacedFoodBlock(block)) {
                continue;
            }
            Item item = block.asItem();
            if (item == Items.AIR || item.getDefaultInstance().getFoodProperties(null) == null) {
                continue;
            }
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(item);
            if (itemId == null) {
                continue;
            }
            var lootTable = block.getLootTable();
            if (lootTable == null || BuiltInLootTables.EMPTY.equals(lootTable)) {
                continue;
            }
            selfDrops.computeIfAbsent(lootTable.location(), key -> new HashSet<>()).add(itemId);
        }
        return selfDrops;
    }

    static Set<ResourceLocation> collectTierOneDrops(MinecraftServer server, Set<ResourceLocation> edible,
                                                     Map<ResourceLocation, Set<ResourceLocation>> placedFoodSelfDrops) {
        LootScanner scanner = new LootScanner(server);
        Set<ResourceLocation> tierOne = new HashSet<>();
        for (Map.Entry<ResourceLocation, Resource> resource : LOOT_TABLES
                .listMatchingResources(server.getResourceManager()).entrySet()) {
            ResourceLocation tableId = LOOT_TABLES.fileToId(resource.getKey());
            if (!isNaturalDropTable(tableId)) {
                continue;
            }
            Set<ResourceLocation> drops = scanner.scan(tableId, resource.getValue());
            Set<ResourceLocation> selfDrops = placedFoodSelfDrops.get(tableId);
            if (selfDrops != null) {
                drops = withoutPlacedFoodSelfDrops(drops, selfDrops);
            }
            for (ResourceLocation drop : drops) {
                if (edible.contains(drop)) {
                    tierOne.add(drop);
                }
            }
        }
        return tierOne;
    }

    /**
     * 条目 2 的索引门：材料表必须固定（{@code getIngredients()} 非空）。
     *
     * <p>判据<b>不是</b> {@code isSpecial()}：森罗厨房的 {@code BaseRecipe#isSpecial()} 恒返回
     * {@code true}（它靠自己的锅逻辑匹配，跟原版"动态配方"不是一回事），而
     * {@code PotRecipe} / {@code StockpotRecipe} 的材料与产物都是数据里写死的。真正的动态配方
     * （{@code suspicious_stew}、没有固定材料的 {@code CustomRecipe}、烤肉的秘制串）共同特征是
     * {@code getIngredients()} 返回空表——没有材料表，条目 2 会把它们当成"零材料就能做"的食物。</p>
     */
    static boolean hasFixedIngredients(Recipe<?> recipe) {
        return !recipe.getIngredients().isEmpty();
    }

    /**
     * 只给「结果物品是 SOL 可食物、且材料表固定」的配方建索引；其余配方根本不展开材料。
     *
     * <p><b>不能按 {@code recipe.isSpecial()} 一刀切跳过</b>，见 {@link #hasFixedIngredients}：
     * 那样会把整类数据驱动的锅/炖锅配方（糖醋里脊之类）漏出条目 2，玩家能在满饥饿度下无限吃锅菜。
     * 这里只跳过真正的动态配方（材料表为空）与产物为空的配方（连物品都对不上）。</p>
     */
    static Map<ResourceLocation, List<List<Set<ResourceLocation>>>> groupRecipesByResult(
            MinecraftServer server, Set<ResourceLocation> edible) {
        Map<ResourceLocation, List<List<Set<ResourceLocation>>>> byResult = new HashMap<>();
        for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
            Recipe<?> recipe = holder.value();
            if (!hasFixedIngredients(recipe)) {
                // 动态配方（suspicious_stew / 无固定材料的 CustomRecipe / 秘制串）：没有材料表可判
                continue;
            }
            ItemStack result = recipe.getResultItem(server.registryAccess());
            if (result.isEmpty()) {
                continue;
            }
            ResourceLocation resultId = BuiltInRegistries.ITEM.getKey(result.getItem());
            if (resultId == null || !edible.contains(resultId)) {
                continue;
            }
            List<Set<ResourceLocation>> ingredients = new ArrayList<>();
            for (Ingredient ingredient : recipe.getIngredients()) {
                if (ingredient.isEmpty()) {
                    continue;
                }
                Set<ResourceLocation> ids = new HashSet<>();
                for (ItemStack stack : ingredient.getItems()) {
                    if (stack.isEmpty()) {
                        continue;
                    }
                    ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
                    if (itemId != null) {
                        ids.add(itemId);
                    }
                }
                if (!ids.isEmpty()) {
                    ingredients.add(ids);
                }
            }
            byResult.computeIfAbsent(resultId, key -> new ArrayList<>()).add(ingredients);
        }
        return byResult;
    }

    /** 战利品表 JSON 扫描：顶层表直接复用 listResources 给的 Resource，嵌套表按需读盘并缓存。 */
    private static final class LootScanner {
        private final MinecraftServer server;
        private final Map<ResourceLocation, Set<ResourceLocation>> tables = new HashMap<>();
        private final Map<ResourceLocation, Set<ResourceLocation>> tags = new HashMap<>();
        private final Set<ResourceLocation> visiting = new HashSet<>();

        LootScanner(MinecraftServer server) {
            this.server = server;
        }

        Set<ResourceLocation> scan(ResourceLocation tableId, Resource resource) {
            Set<ResourceLocation> cached = tables.get(tableId);
            if (cached != null) {
                return cached;
            }
            if (!visiting.add(tableId)) {
                return Set.of();
            }
            Set<ResourceLocation> out = new HashSet<>();
            try (InputStream in = resource.open()) {
                JsonElement json = JsonParser.parseReader(
                        new InputStreamReader(in, StandardCharsets.UTF_8));
                collectLootItemIds(json, out, this::expandTag, this::scanNested);
            } catch (IOException | RuntimeException malformed) {
                DimBlend.LOGGER.debug("SOL food policy: skipping loot table {}", tableId, malformed);
            } finally {
                visiting.remove(tableId);
            }
            Set<ResourceLocation> frozen = Set.copyOf(out);
            tables.put(tableId, frozen);
            return frozen;
        }

        private Set<ResourceLocation> scanNested(ResourceLocation nestedId) {
            if (!isNaturalDropTable(nestedId)) {
                return Set.of();
            }
            Set<ResourceLocation> cached = tables.get(nestedId);
            if (cached != null) {
                return cached;
            }
            Optional<Resource> nested = server.getResourceManager().getResource(LOOT_TABLES.idToFile(nestedId));
            return nested.isEmpty() ? Set.of() : scan(nestedId, nested.get());
        }

        private Set<ResourceLocation> expandTag(ResourceLocation tagId) {
            Set<ResourceLocation> cached = tags.get(tagId);
            if (cached != null) {
                return cached;
            }
            Set<ResourceLocation> items = new HashSet<>();
            for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(
                    TagKey.create(Registries.ITEM, tagId))) {
                ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(holder.value());
                if (itemId != null) {
                    items.add(itemId);
                }
            }
            Set<ResourceLocation> frozen = Set.copyOf(items);
            tags.put(tagId, frozen);
            return frozen;
        }
    }

    /** SOL 配置反射桥：只在 solcarrot 在场时解析；缺席/失败时用默认值且不过滤名单。 */
    private static final class SolCarrotBridge {
        private static final Method IS_ALLOWED;
        private static final Method MINIMUM_FOOD_VALUE;

        static {
            Method allowed = null;
            Method minimum = null;
            try {
                ModList mods = ModList.get();
                if (mods != null && mods.isLoaded("solcarrot")) {
                    Class<?> config = Class.forName("com.cazsius.solcarrot.SOLCarrotConfig");
                    allowed = config.getMethod("isAllowed", Item.class);
                    minimum = config.getMethod("getMinimumFoodValue");
                }
            } catch (Exception | LinkageError unavailable) {
                allowed = null;
                minimum = null;
            }
            IS_ALLOWED = allowed;
            MINIMUM_FOOD_VALUE = minimum;
        }

        static boolean isPresent() {
            return IS_ALLOWED != null && MINIMUM_FOOD_VALUE != null;
        }

        static int minimumFoodValue() {
            if (MINIMUM_FOOD_VALUE == null) {
                return DEFAULT_MIN_FOOD_VALUE;
            }
            try {
                return (int) MINIMUM_FOOD_VALUE.invoke(null);
            } catch (ReflectiveOperationException | RuntimeException unusable) {
                return DEFAULT_MIN_FOOD_VALUE;
            }
        }

        static boolean allows(Item item) {
            if (IS_ALLOWED == null) {
                return true;
            }
            try {
                return (boolean) IS_ALLOWED.invoke(null, item);
            } catch (ReflectiveOperationException | RuntimeException unusable) {
                return true;
            }
        }
    }
}
