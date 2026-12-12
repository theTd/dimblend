package dimblend.blocks.compat.create.filter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SmithingRecipe;

/**
 * 配方过滤器能识别的工作站清单，以及"从工作站抓素材"的唯一入口。
 *
 * <p>三档口径（1207 与用户锁定）：</p>
 * <ul>
 *   <li>{@link Kind#MANUAL}：能列出素材的手工工作站——原版工作台系的配方类型 /
 *       森罗物语的锅碗瓢盆 / TaCZ 配件台。右键采集，记录去重后的素材清单；</li>
 *   <li>{@link Kind#AUTOMATED_CREATE}：Create 机械就能自动完成，过滤器对玩家没有意义，
 *       右键只提示"自动化合成站不可采集"；</li>
 *   <li>{@link Kind#TOO_MANY_RECIPES}：配方表大到列不完（工作台、拆解台、TaCZ 枪械台等），
 *       右键提示"内容过多 无法采集"；</li>
 *   <li>{@link Kind#UNSUPPORTED}：不认识的方块，不采集。</li>
 * </ul>
 *
 * <p>采集只读运行期的 {@code RecipeManager}，不动任何 jar、不写数据包；同一 Ingredient 被几十条
 * 配方各引用一次时由 {@link RecipeFilterData#normalize} 去重，玩家看到的是"这个站点要什么材料"。</p>
 */
public final class RecipeFilterWorkstations {

    public enum Kind {
        MANUAL,
        AUTOMATED_CREATE,
        TOO_MANY_RECIPES,
        UNSUPPORTED
    }

    /** 采集结果：{@code MANUAL} 且 {@code data != null} 才算真的绑定成功。 */
    public record Capture(Kind kind, @Nullable RecipeFilterData data) {

        public boolean bound() {
            return this.kind == Kind.MANUAL && this.data != null;
        }
    }

    private static final ResourceLocation CRAFTING_TABLE = ResourceLocation.withDefaultNamespace("crafting_table");
    private static final ResourceLocation CRAFTER = ResourceLocation.withDefaultNamespace("crafter");
    private static final ResourceLocation BREWING_STAND = ResourceLocation.withDefaultNamespace("brewing_stand");
    private static final ResourceLocation TACZ_ATTACHMENT_TABLE = ResourceLocation.parse("tacz:workbench_c");
    private static final ResourceLocation TACZ_GUN_SMITH_TABLE = ResourceLocation.parse("tacz:gun_smith_table");

    /** 手工站点 → 要扫的配方类型（按此顺序取配方，顺序即界面里的槽位顺序）。 */
    private static final Map<ResourceLocation, List<ResourceLocation>> MANUAL_RECIPE_TYPES = new HashMap<>();

    /** 手工站点 → 界面标题键；不在表里的一律用方块自己的名字。 */
    private static final Map<ResourceLocation, String> TITLE_KEYS = new HashMap<>();

    /**
     * Create 机械能自动完成的配方类型（只作口径对照，不参与分档）。
     *
     * <p>与 {@link #MANUAL_RECIPE_TYPES} 的关系由单测 {@code RecipeFilterWorkstationsTest} 钉死：
     * 所有 {@code create:*} 类型<b>绝不</b>出现在手工表里；唯一允许重合的是原版
     * {@code minecraft:smoking} / {@code minecraft:blasting}——烟熏炉/高炉是手工站点，鼓风机吹批量
     * 是自动化，同一类型两边都成立，这不是漏判。</p>
     */
    private static final Set<ResourceLocation> AUTOMATED_TYPES = Set.of(
            ResourceLocation.parse("create:mixing"),
            ResourceLocation.parse("create:compacting"),
            ResourceLocation.parse("create:pressing"),
            ResourceLocation.parse("create:cutting"),
            ResourceLocation.parse("create:crushing"),
            ResourceLocation.parse("create:milling"),
            ResourceLocation.parse("create:deploying"),
            ResourceLocation.parse("create:filling"),
            ResourceLocation.parse("create:emptying"),
            ResourceLocation.parse("create:splashing"),
            ResourceLocation.parse("create:haunting"),
            ResourceLocation.parse("create:sandpaper_polishing"),
            ResourceLocation.parse("create:item_application"),
            ResourceLocation.parse("create:mechanical_crafting"),
            ResourceLocation.parse("create:sequenced_assembly"),
            // 鼓风机吹烟熏 / 吹熔炼：没有 create:smoking 这种类型，用的是原版两条
            ResourceLocation.parse("minecraft:smoking"),
            ResourceLocation.parse("minecraft:blasting"),
            // 农夫乐事的锅（本整合包未装，留档：真装了也归自动化那一档）
            ResourceLocation.parse("farmersdelight:cooking"));

    /** 配方表大到列不完的站点。 */
    private static final Set<ResourceLocation> TOO_MANY = Set.of(
            CRAFTING_TABLE,
            CRAFTER,
            ResourceLocation.parse("twilightforest:uncrafting_table"),
            TACZ_GUN_SMITH_TABLE);

    /** 自动化站点的<b>方块 id</b>：Create 本体 + CCA/CDG 机器 + Design n Decor 的磨盘。 */
    private static final Set<ResourceLocation> AUTOMATED_BLOCKS = Set.of(
            ResourceLocation.parse("create:millstone"),
            ResourceLocation.parse("create:crushing_wheel"),
            ResourceLocation.parse("create:crushing_wheel_controller"),
            ResourceLocation.parse("create:mechanical_press"),
            ResourceLocation.parse("create:mechanical_mixer"),
            ResourceLocation.parse("create:mechanical_saw"),
            ResourceLocation.parse("create:encased_fan"),
            ResourceLocation.parse("create:deployer"),
            ResourceLocation.parse("create:spout"),
            ResourceLocation.parse("create:drain"),
            ResourceLocation.parse("create:item_drain"),
            ResourceLocation.parse("create:basin"),
            ResourceLocation.parse("create:blaze_burner"),
            ResourceLocation.parse("create:mechanical_crafter"),
            ResourceLocation.parse("createaddition:rolling_mill"),
            ResourceLocation.parse("createaddition:tesla_coil"),
            ResourceLocation.parse("createaddition:liquid_blaze_burner"),
            ResourceLocation.parse("createdieselgenerators:basin_lid"),
            ResourceLocation.parse("createdieselgenerators:bulk_fermenter"),
            ResourceLocation.parse("createdieselgenerators:distillation_controller"),
            ResourceLocation.parse("createdieselgenerators:chemical_turret"));

    static {
        // 原版手工站点（工作台在 TOO_MANY 档，不进手工表；三台炉子各走自己的配方类型）
        manual(ResourceLocation.withDefaultNamespace("smithing_table"), "minecraft:smithing");
        manual(ResourceLocation.withDefaultNamespace("furnace"), "minecraft:smelting");
        manual(ResourceLocation.withDefaultNamespace("blast_furnace"), "minecraft:blasting");
        manual(ResourceLocation.withDefaultNamespace("smoker"), "minecraft:smoking");
        manual(ResourceLocation.withDefaultNamespace("campfire"), "minecraft:campfire_cooking");
        manual(ResourceLocation.withDefaultNamespace("soul_campfire"), "minecraft:campfire_cooking");
        manual(ResourceLocation.withDefaultNamespace("stonecutter"), "minecraft:stonecutting");

        // 森罗物语：厨房 / 酒馆 / 国味 / 世界名酒
        for (String block : List.of("pot", "stockpot", "chopping_board", "millstone", "steamer", "teapot")) {
            manual(ResourceLocation.parse("kaleidoscope_cookery:" + block),
                    "kaleidoscope_cookery:" + block);
        }
        for (String block : List.of("barrel", "pressing_tub", "shaker")) {
            manual(ResourceLocation.parse("kaleidoscope_tavern:" + block),
                    "kaleidoscope_tavern:" + block);
        }
        manual(ResourceLocation.parse("kaleidoscope_chinesefood:pickle_jar"),
                "kaleidoscope_chinesefood:pickle_jar");
        // 国味冰箱（含全部 5 种染色变体）吃两条配方类型
        for (String freezer : List.of("freezer", "freezer_green", "freezer_light_blue",
                "freezer_orange", "freezer_pink", "freezer_yellow")) {
            manual(ResourceLocation.parse("kaleidoscope_chinesefood:" + freezer),
                    "kaleidoscope_chinesefood:freezing",
                    "kaleidoscope_chinesefood:refrigerating");
        }
        manual(ResourceLocation.parse("kaleidoscope_world_liquor:freezer"),
                "kaleidoscope_world_liquor:freezer");

        // 酿造台：配方不在 RecipeManager 里，走 PotionBrewing（见 collectBrewing）
        MANUAL_RECIPE_TYPES.put(BREWING_STAND, List.of());
    }

    private static void manual(ResourceLocation blockId, String... recipeTypeIds) {
        List<ResourceLocation> types = new ArrayList<>(recipeTypeIds.length);
        for (String id : recipeTypeIds) {
            types.add(ResourceLocation.parse(id));
        }
        MANUAL_RECIPE_TYPES.put(blockId, List.copyOf(types));
    }

    /** 只按方块 id 判档，不碰世界（纯函数，单测直接喂 id）。 */
    public static Kind classify(ResourceLocation blockId) {
        // 先判"内容过多"：工作台同时也是一张正常的合成配方表，但它的量级不允许采集
        if (TOO_MANY.contains(blockId) || isChippedWorkbench(blockId)) {
            return Kind.TOO_MANY_RECIPES;
        }
        if (MANUAL_RECIPE_TYPES.containsKey(blockId) || TACZ_ATTACHMENT_TABLE.equals(blockId)) {
            return Kind.MANUAL;
        }
        if (isAutomatedBlock(blockId)) {
            return Kind.AUTOMATED_CREATE;
        }
        return Kind.UNSUPPORTED;
    }

    private static boolean isAutomatedBlock(ResourceLocation blockId) {
        if (AUTOMATED_BLOCKS.contains(blockId)) {
            return true;
        }
        // Design n Decor 的 22 台磨盘都是"自动研磨"，与 Create 磨盘同档
        if ("dndecor".equals(blockId.getNamespace()) && blockId.getPath().endsWith("_millstone")) {
            return true;
        }
        // Create: Dragons Plus 1.10.0b 里没有任何加工方块（只有流体舱/罐/染料），
        // 这里只保留将来真加了机器时的兜底判据，当前不会命中。
        return "create_dragons_plus".equals(blockId.getNamespace()) && isProcessingPath(blockId.getPath());
    }

    private static boolean isProcessingPath(String path) {
        for (String suffix : List.of("_press", "_mixer", "_millstone", "_saw", "_fan", "_basin", "_crafter",
                "_deployer", "_spout", "_drain")) {
            if (path.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isChippedWorkbench(ResourceLocation blockId) {
        return "chipped".equals(blockId.getNamespace()) && blockId.getPath().endsWith("workbench");
    }

    /** 采集：{@code MANUAL} 档才真的读配方表；失败/空/超限都退回不带数据的 Capture。 */
    public static Capture capture(ServerLevel level, ResourceLocation blockId) {
        return capture(level, null, blockId);
    }

    /**
     * 采集：{@code MANUAL} 档才真的读配方表；失败/空/超限都退回不带数据的 Capture。
     *
     * <p>{@code pos} 是玩家右键的那一格。TaCZ 的配件台/枪械台共用一个方块类（还可能摆成两格高），
     * 只有根方块实体里写下的索引 id 能分开"配件台"与"配方上千条的枪械台"，所以必须把坐标带下去；
     * 没有世界上下文时传 {@code null}，采集退回按方块 id 判。</p>
     */
    public static Capture capture(ServerLevel level, @Nullable BlockPos pos, ResourceLocation blockId) {
        Kind kind = classify(blockId);
        if (kind != Kind.MANUAL) {
            return new Capture(kind, null);
        }
        String titleKey = TITLE_KEYS.getOrDefault(blockId, "");
        List<Ingredient> ingredients;
        if (TACZ_ATTACHMENT_TABLE.equals(blockId)) {
            TaczWorkbenchFilters.Capture tacz = TaczWorkbenchFilters.capture(level, pos, blockId);
            if (tacz == null) {
                return new Capture(Kind.UNSUPPORTED, null);
            }
            if (tacz.kind() != Kind.MANUAL) {
                // 枪械台：同一个方块 id，配方表大到列不完，按方块实体的索引 id 判成"内容过多"
                return new Capture(tacz.kind(), null);
            }
            titleKey = tacz.titleKey();
            ingredients = tacz.ingredients();
        } else if (BREWING_STAND.equals(blockId)) {
            ingredients = collectBrewing(level);
        } else {
            ingredients = collectFromRecipeTypes(level, MANUAL_RECIPE_TYPES.getOrDefault(blockId, List.of()));
        }
        RecipeFilterData data = new RecipeFilterData(blockId, titleKey, ingredients);
        if (data.isEmpty()) {
            return new Capture(Kind.UNSUPPORTED, null);
        }
        if (data.size() >= RecipeFilterData.INGREDIENT_LIMIT) {
            return new Capture(Kind.TOO_MANY_RECIPES, null);
        }
        return new Capture(Kind.MANUAL, data);
    }

    /** 标题键（TaCZ 那种"方块 id 与翻译键不一致"的站点用）；空串表示用方块自己的名字。 */
    public static String titleKey(ResourceLocation blockId) {
        if (TACZ_ATTACHMENT_TABLE.equals(blockId)) {
            TaczWorkbenchFilters.Capture tacz = TaczWorkbenchFilters.capture(blockId);
            return tacz == null || tacz.kind() != Kind.MANUAL ? "" : tacz.titleKey();
        }
        return TITLE_KEYS.getOrDefault(blockId, "");
    }

    /** 某个手工站点要扫的配方类型 id（测试与文档用；TaCZ / 酿造台为空表，各有专门路径）。 */
    public static List<ResourceLocation> recipeTypesFor(ResourceLocation blockId) {
        return MANUAL_RECIPE_TYPES.getOrDefault(blockId, List.of());
    }

    /** 所有能采集的手工站点（含 TaCZ 配件台）。 */
    public static Set<ResourceLocation> manualWorkstations() {
        Set<ResourceLocation> ids = new LinkedHashSet<>(MANUAL_RECIPE_TYPES.keySet());
        ids.add(TACZ_ATTACHMENT_TABLE);
        return Set.copyOf(ids);
    }

    /** 自动化配方类型集合（单测用来钉"手动/自动不相交"这条不变量）。 */
    public static Set<ResourceLocation> automatedRecipeTypes() {
        return AUTOMATED_TYPES;
    }

    /** 判为"内容过多"的方块 id 集合（单测用）。 */
    public static Set<ResourceLocation> tooManyWorkstations() {
        return TOO_MANY;
    }

    // ------------------------------------------------------------------ 采集实现

    private static List<Ingredient> collectFromRecipeTypes(ServerLevel level, List<ResourceLocation> typeIds) {
        List<Ingredient> out = new ArrayList<>();
        if (typeIds.isEmpty()) {
            return out;
        }
        Set<ResourceLocation> wanted = new HashSet<>(typeIds);
        RecipeManager manager = level.getRecipeManager();
        Collection<RecipeHolder<?>> recipes = manager.getRecipes();
        for (RecipeHolder<?> holder : recipes) {
            Recipe<?> recipe = holder.value();
            ResourceLocation typeId = BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType());
            if (typeId == null || !wanted.contains(typeId)) {
                continue;
            }
            collectIngredients(recipe, out);
        }
        return out;
    }

    /**
     * 一条配方能贡献的素材。
     *
     * <p>锻造台两条（{@code SmithingTransformRecipe} / {@code SmithingTrimRecipe}）的
     * {@code template/base/addition} 是包内可见字段、没有 getter，只能按字段名反射读；
     * 森罗茶壶那种 {@code TeapotRecipe} 不实现 {@code getIngredients()}（返回空表），
     * 素材挂在一个无参 {@code ingredient()} 访问器上，反射取一次。</p>
     *
     * <p>森罗厨房的锅/炖锅还有两个<b>不在 {@code getIngredients()} 里</b>的独立访问器：
     * {@code PotRecipe#carrier()} 与 {@code StockpotRecipe#carrier()} 都是 {@code Ingredient}（碗/容器），
     * 而 {@code StockpotRecipe#soupBase()} 返回的是 {@code ResourceLocation}（汤底流体 id，不是物品）。
     * 不补这两个，玩家按"锅要什么材料"过滤时会漏掉碗与汤底；{@code soupBase} 这种非物品返回值
     * 由 {@link Ingredients#addOptionalAccessors} 直接跳过——过滤器只认物品，不认流体。</p>
     */
    private static void collectIngredients(Recipe<?> recipe, List<Ingredient> out) {
        boolean addedFromList = false;
        for (Ingredient ingredient : recipe.getIngredients()) {
            if (ingredient != null && !ingredient.isEmpty()) {
                out.add(ingredient);
                addedFromList = true;
            }
        }
        if (recipe instanceof SmithingRecipe) {
            for (String field : List.of("template", "base", "addition")) {
                Ingredient ingredient = Ingredients.readField(recipe, field);
                if (ingredient != null && !ingredient.isEmpty()) {
                    out.add(ingredient);
                }
            }
            return;
        }
        // 锅/炖锅的载体（碗）与汤底：与 getIngredients() 并列、必须单独收，否则整套锅具的
        // 白名单里永远缺碗。读不到/返回非 Ingredient 时静默跳过，绝不让采集抛异常。
        Ingredients.addOptionalAccessors(recipe, out);
        if (!addedFromList) {
            Ingredient extra = Ingredients.invokeNoArgIngredient(recipe);
            if (extra != null && !extra.isEmpty()) {
                out.add(extra);
            }
        }
    }

    /**
     * 酿造台：{@code PotionBrewing} 不在 {@code RecipeManager} 里。
     *
     * <p>素材 = 所有"能被当作试剂"的物品（逐物品问 {@code isIngredient}）+ 三瓶装药水本身。</p>
     */
    private static List<Ingredient> collectBrewing(ServerLevel level) {
        List<Ingredient> out = new ArrayList<>();
        PotionBrewing brewing = level.potionBrewing();
        Set<Item> reagents = new LinkedHashSet<>();
        for (Item item : BuiltInRegistries.ITEM) {
            if (brewing.isIngredient(new ItemStack(item))) {
                reagents.add(item);
            }
        }
        for (Item item : reagents) {
            out.add(Ingredient.of(item));
        }
        out.add(Ingredient.of(Items.POTION, Items.SPLASH_POTION, Items.LINGERING_POTION));
        return out;
    }

    private RecipeFilterWorkstations() {
    }
}
