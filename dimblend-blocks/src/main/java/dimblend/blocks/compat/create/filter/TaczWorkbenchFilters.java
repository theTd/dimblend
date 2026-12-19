package dimblend.blocks.compat.create.filter;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import javax.annotation.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * TaCZ 配件台（方块 {@code tacz:workbench_c}）的素材采集，全程反射。
 *
 * <p>为什么不编译期依赖：dimblend-blocks 不把 TaCZ 拉进构建（它只是整合包里的可选模组）。
 * 这里用到的每个方法名都在 1.1.8-hotfix-r1 的字节码上核对过：</p>
 * <ul>
 *   <li>{@code AbstractGunSmithTableBlock#getRootPos(BlockPos, BlockState)} —— 两格高桌子的官方
 *       根坐标口径（右键上半格时返回下半格）；</li>
 *   <li>{@code GunSmithTableBlockEntity#getId()} → {@code ResourceLocation} —— 放置时写进方块实体的
 *       <b>索引 id</b>（{@code tacz:attachment_workbench} / {@code tacz:gun_smith_table}）；</li>
 *   <li>{@code TimelessAPI#getCommonBlockIndex(ResourceLocation)} → {@code Optional<CommonBlockIndex>}；
 *       {@code TimelessAPI#getAllCommonBlockIndex()} → 索引 id 到 {@code CommonBlockIndex} 的映射；</li>
 *   <li>{@code CommonBlockIndex#getPojo()} → {@code BlockIndexPOJO}（{@code getName()} 是翻译键，
 *       {@code getId()} 是<b>方块</b> id）；{@code #getData()} → {@code BlockData#getTabs()} →
 *       {@code TabConfig#id()}；{@code #getFilter()} → {@code RecipeFilter#contains(ResourceLocation)}；</li>
 *   <li>配方侧 {@code GunSmithTableRecipe#getInputs()} → {@code GunSmithTableIngredient#getIngredient()}、
 *       {@code #getTab()} → 该配件所属页签 id。</li>
 * </ul>
 *
 * <p><b>配方来源（2026-12-20 批次 1220 / R2-E 修复）：</b>旧实现反射调用 {@code TimelessAPI} 的
 * 全量配方表方法（已弃用），但 TaCZ 1.1.8-hotfix-r1 里它是恒返回 {@code Map.of()} 的空桩
 * （{@code javap -p -c} 核实：方法体只有 {@code invokestatic Map.of; areturn}），
 * 采集结果永远为空 → {@code RecipeFilterData.isEmpty()} → 提示「这个站点没有可采集的配方」。
 * 真实配方只存在于服务端 {@code RecipeManager}：{@code GunSmithTableRecipe} 的 {@code RecipeType}
 * 与 {@code RecipeSerializer} 注册 id 都是 {@code tacz:gun_smith_table_crafting}（含自定义枪包的
 * 数据包配方）。所以改为遍历 {@code ServerLevel#getRecipeManager().getRecipes()}，
 * 用 {@link RecipeFilterWorkstations#matchesRecipe} 按类型/序列化器 id 筛选，
 * 再按这台方块的 {@code RecipeFilter} 与 {@code tabs} 过滤。</p>
 *
 * <p><b>无世界上下文路径：</b>{@code capture(ResourceLocation)} / {@code titleKey(ResourceLocation)}
 * 只读索引里的翻译键，不碰 {@code RecipeManager}（那时没有 {@code ServerLevel}，也拿不到配方表）。</p>
 *
 * <p><b>为什么必须读方块实体的 id，而不是拿方块 id 去比对索引。</b>配件台与枪械台用的是同一个
 * 方块类（{@code GunSmithTableBlockC}）甚至同一个方块 id 的摆放物，索引 id 只在方块实体里
 * （{@code BlockIndexPOJO#getId()} 是方块 id，与索引键不是一回事）。所以先按 {@code getRootPos}
 * 找到根方块、读它的 {@code GunSmithTableBlockEntity#getId()}，再直接
 * {@code TimelessAPI.getCommonBlockIndex(id)}；没有世界上下文（{@code pos == null}，例如界面标题）
 * 时才退回"遍历全部索引、拿 pojo 的方块 id 比对"的老路。</p>
 *
 * <p>过滤器与页签都按 TaCZ 自己的口径判：配方要同时"被这台方块的 RecipeFilter 放行"且
 * "页签在这台方块的 {@code tabs} 里"，否则配件台会把枪械/弹药的配方也算进素材。</p>
 */
final class TaczWorkbenchFilters {

    /** 采集结果：{@code titleKey} 是 TaCZ 自己的翻译键，{@code ingredients} 已按配方顺序展开。 */
    record Capture(RecipeFilterWorkstations.Kind kind, String titleKey, List<Ingredient> ingredients) {
    }

    private static final String TIMELESS_API = "com.tacz.guns.api.TimelessAPI";

    /** 配件台的索引 id（做弹匣/瞄准镜的那个，配方量小，可以采）。 */
    private static final ResourceLocation ATTACHMENT_INDEX = ResourceLocation.parse("tacz:attachment_workbench");

    /** 枪械台的索引 id：配方上千条，与工作台同档，改成"内容过多 无法采集"。 */
    private static final ResourceLocation GUN_SMITH_INDEX = ResourceLocation.parse("tacz:gun_smith_table");

    /**
     * TaCZ 配方的 RecipeType / RecipeSerializer 注册 id（1.1.8-hotfix-r1 两者同名，
     * {@code ModRecipe.GUN_SMITH_TABLE_CRAFTING} / {@code GUN_SMITH_TABLE_RECIPE_SERIALIZER}）。
     * {@link RecipeFilterWorkstations#matchesRecipe} 两条路都会查，写一个 id 即可。
     */
    static final ResourceLocation TACZ_RECIPE_TYPE = ResourceLocation.parse("tacz:gun_smith_table_crafting");

    /** 传给 {@link RecipeFilterWorkstations#matchesRecipe} 的目标集合。 */
    static final Set<ResourceLocation> TACZ_RECIPE_TYPES = Set.of(TACZ_RECIPE_TYPE);

    /**
     * 采集这台 TaCZ 方块的素材。
     *
     * @param level   触发采集的世界（读根方块实体与 {@code RecipeManager}）；{@code null} 表示没有世界上下文，
     *                此时只读索引里的翻译键、不碰配方表
     * @param pos     玩家右键的那一格，可能是两格高桌子的上半格；{@code null} 表示没有世界上下文
     * @param blockId 方块 id（{@code tacz:workbench_c}）
     * @return {@code null} = TaCZ 不在场 / 版本对不上（当作不认识这个站点）；
     *         否则 {@link RecipeFilterWorkstations.Kind#MANUAL} 带素材，或
     *         {@link RecipeFilterWorkstations.Kind#TOO_MANY_RECIPES} 表示枪械台
     */
    @Nullable
    static Capture capture(@Nullable ServerLevel level, @Nullable BlockPos pos, ResourceLocation blockId) {
        try {
            Class<?> api = Class.forName(TIMELESS_API);
            ResourceLocation resolved = level != null && pos != null ? indexIdAt(level, pos) : null;
            if (GUN_SMITH_INDEX.equals(resolved)) {
                // 同一个方块类也用来摆枪械台：只有方块实体里写下的索引 id 分得开
                return new Capture(RecipeFilterWorkstations.Kind.TOO_MANY_RECIPES, "", List.of());
            }
            // 读不到方块实体（区块没加载 / TaCZ 换了实体类）时退回方块 id 的老路，别把站点判成"不认识"
            Object index = resolved != null ? commonIndex(api, resolved) : commonIndex(api, ATTACHMENT_INDEX);
            if (index == null) {
                index = findIndex(api, blockId);
            }
            if (index == null) {
                return null;
            }
            return collect(level, index);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // TaCZ 不在场 / 版本对不上：当作"不认识这个站点"，不采集、不崩
            return null;
        }
    }

    /**
     * 没有世界上下文时的采集（只看方块 id）：先按方块 id 找索引，只带出翻译键。
     * 没有 {@code ServerLevel} 就读不到 {@code RecipeManager}，这里不碰配方表。
     */
    @Nullable
    static Capture capture(ResourceLocation blockId) {
        return capture(null, null, blockId);
    }

    /**
     * 只取这台 TaCZ 方块的标题翻译键（{@code RecipeFilterWorkstations.titleKey(blockId)} 的无世界路径）。
     * TaCZ 不在场 / 找不到索引时返回空串（调用方回退到方块自己的名字）。
     */
    static String titleKey(ResourceLocation blockId) {
        Capture capture = capture(blockId);
        return capture == null || capture.kind() != RecipeFilterWorkstations.Kind.MANUAL
                ? "" : capture.titleKey();
    }

    /** 这台方块的索引 id，读根方块实体；根坐标/实体 id 都读不到时返回 {@code null}。 */
    @Nullable
    private static ResourceLocation indexIdAt(ServerLevel level, BlockPos pos) {
        for (BlockPos candidate : List.of(rootPos(level, pos), pos, pos.below())) {
            BlockEntity blockEntity = level.getBlockEntity(candidate);
            if (blockEntity == null) {
                continue;
            }
            try {
                Object id = blockEntity.getClass().getMethod("getId").invoke(blockEntity);
                if (id instanceof ResourceLocation location) {
                    return location;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // 不是 GunSmithTableBlockEntity：继续试下一个候选格
            }
        }
        return null;
    }

    /**
     * 根方块坐标：TaCZ 的 {@code AbstractGunSmithTableBlock#getRootPos(BlockPos, BlockState)} 是
     * 两格高桌子的官方口径。方法搬家/改名时退回右键的那一格（调用方还会再试 {@code pos.below()}）。
     */
    private static BlockPos rootPos(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        Object block = state.getBlock();
        try {
            Method method = block.getClass().getMethod("getRootPos", BlockPos.class, BlockState.class);
            Object root = method.invoke(block, pos, state);
            if (root instanceof BlockPos rootPos) {
                return rootPos;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 不是 TaCZ 的桌子，或者签名变了：交给调用方的兜底候选格
        }
        return pos;
    }

    /** {@code TimelessAPI.getCommonBlockIndex(id)}，Optional 为空视为没找到。 */
    @Nullable
    private static Object commonIndex(Class<?> api, ResourceLocation indexId) throws ReflectiveOperationException {
        Object optional = api.getMethod("getCommonBlockIndex", ResourceLocation.class).invoke(null, indexId);
        return optional instanceof Optional<?> value ? value.orElse(null) : null;
    }

    /** 老路：遍历全部索引，拿 {@code pojo.getId()}（方块 id）比对。 */
    @Nullable
    private static Object findIndex(Class<?> api, ResourceLocation blockId) throws ReflectiveOperationException {
        Object all = api.getMethod("getAllCommonBlockIndex").invoke(null);
        if (!(all instanceof Set<?> entries)) {
            return null;
        }
        for (Object element : entries) {
            if (!(element instanceof Map.Entry<?, ?> entry)) {
                continue;
            }
            Object index = entry.getValue();
            Object pojo = index.getClass().getMethod("getPojo").invoke(index);
            Object id = pojo.getClass().getMethod("getId").invoke(pojo);
            if (blockId.equals(id)) {
                return index;
            }
        }
        return null;
    }

    /**
     * 读索引里的翻译键 / 页签 / 过滤器，再从服务端配方表采集材料。
     *
     * <p>{@code level == null}（无世界上下文）时只读翻译键就返回：不碰 {@code RecipeManager}，
     * 调用方（{@code titleKey}）只用 {@code titleKey}。</p>
     */
    private static Capture collect(@Nullable ServerLevel level, Object index) throws ReflectiveOperationException {
        String titleKey = readTitleKey(index);
        if (level == null) {
            return new Capture(RecipeFilterWorkstations.Kind.MANUAL, titleKey, List.of());
        }
        Set<ResourceLocation> tabs = readTabs(index);
        Object filter = index.getClass().getMethod("getFilter").invoke(index);
        Method contains = filter == null ? null
                : filter.getClass().getMethod("contains", ResourceLocation.class);
        List<Ingredient> ingredients = collectRecipes(level.getRecipeManager().getRecipes(),
                TACZ_RECIPE_TYPES, filter, contains, tabs);
        return new Capture(RecipeFilterWorkstations.Kind.MANUAL, titleKey, ingredients);
    }

    /**
     * 从配方表里筛出属于这台 TaCZ 方块的配方并收集材料（包级可见，单测直接注入伪配方表）。
     *
     * <p>筛选口径与 TaCZ 自己的配件台界面一致：配方类型/序列化器是
     * {@code tacz:gun_smith_table_crafting}，配方 id 被 {@code filter.contains(id)} 放行
     * （{@code filter == null} 时不过滤），且 {@code recipe.getTab()} 落在 {@code tabs} 里
     * （{@code tabs} 为空表示不限页签）。</p>
     *
     * @param recipes     配方表（生产为 {@code level.getRecipeManager().getRecipes()}）
     * @param wantedTypes 目标配方类型/序列化器 id 集合（生产固定为 {@link #TACZ_RECIPE_TYPES}）
     * @param filter      TaCZ 的 {@code RecipeFilter} 实例，可为 {@code null}
     * @param contains    {@code RecipeFilter#contains(ResourceLocation)}，可为 {@code null}
     * @param tabs        这台方块允许的页签 id（空集 = 不限）
     */
    static List<Ingredient> collectRecipes(Iterable<RecipeHolder<?>> recipes, Set<ResourceLocation> wantedTypes,
            @Nullable Object filter, @Nullable Method contains, Set<ResourceLocation> tabs)
            throws ReflectiveOperationException {
        List<Ingredient> ingredients = new ArrayList<>();
        for (RecipeHolder<?> holder : recipes) {
            if (holder == null) {
                continue;
            }
            Recipe<?> recipe = holder.value();
            if (recipe == null || !RecipeFilterWorkstations.matchesRecipe(recipe, wantedTypes)) {
                continue;
            }
            if (!passesFilter(filter, contains, holder.id())) {
                continue;
            }
            // tabs 为空 = 不限页签：连 getTab() 都不反射（对没有 getTab() 的其它配方类型也安全）。
            if (!tabs.isEmpty() && !tabAllows(tabs, tabOf(recipe))) {
                continue;
            }
            collectInputs(recipe, ingredients);
        }
        return ingredients;
    }

    /** 配方 id 是否被这台方块的 {@code RecipeFilter} 放行；{@code filter}/{@code contains} 缺失时一律放行。 */
    static boolean passesFilter(@Nullable Object filter, @Nullable Method contains, ResourceLocation recipeId)
            throws ReflectiveOperationException {
        if (filter == null || contains == null) {
            return true;
        }
        return Boolean.TRUE.equals(contains.invoke(filter, recipeId));
    }

    /** 页签判定：{@code tabs} 为空 = 不限；否则配方的 {@code getTab()} 必须非空且落在 {@code tabs} 里。 */
    static boolean tabAllows(Set<ResourceLocation> tabs, @Nullable ResourceLocation tab) {
        return tabs.isEmpty() || (tab != null && tabs.contains(tab));
    }

    /** 反射 {@code GunSmithTableRecipe#getTab()}（字节码即 {@code this.result.getGroup()}）。 */
    @Nullable
    private static ResourceLocation tabOf(Recipe<?> recipe) throws ReflectiveOperationException {
        Object tab = recipe.getClass().getMethod("getTab").invoke(recipe);
        return tab instanceof ResourceLocation location ? location : null;
    }

    private static String readTitleKey(Object index) throws ReflectiveOperationException {
        Object pojo = index.getClass().getMethod("getPojo").invoke(index);
        Object name = pojo.getClass().getMethod("getName").invoke(pojo);
        return name instanceof String key ? key : "";
    }

    /** 这台方块允许的页签；空集表示"不限页签"（TaCZ 的 {@code tabs} 没写或为空）。 */
    private static Set<ResourceLocation> readTabs(Object index) throws ReflectiveOperationException {
        Set<ResourceLocation> tabs = new HashSet<>();
        Object data = index.getClass().getMethod("getData").invoke(index);
        if (data == null) {
            return tabs;
        }
        Object raw = data.getClass().getMethod("getTabs").invoke(data);
        if (!(raw instanceof List<?> list)) {
            return tabs;
        }
        for (Object element : list) {
            if (element == null) {
                continue;
            }
            Object id = element.getClass().getMethod("id").invoke(element);
            if (id instanceof ResourceLocation location) {
                tabs.add(location);
            }
        }
        return tabs;
    }

    /** 反射 {@code getInputs()} → 逐项 {@code getIngredient()}，非空 {@link Ingredient} 收入。 */
    private static void collectInputs(Object recipe, List<Ingredient> out) throws ReflectiveOperationException {
        Object raw = recipe.getClass().getMethod("getInputs").invoke(recipe);
        if (!(raw instanceof List<?> inputs)) {
            return;
        }
        for (Object input : inputs) {
            if (input == null) {
                continue;
            }
            Object ingredient = input.getClass().getMethod("getIngredient").invoke(input);
            if (ingredient instanceof Ingredient value && !value.isEmpty()) {
                out.add(value);
            }
        }
    }

    private TaczWorkbenchFilters() {
    }
}