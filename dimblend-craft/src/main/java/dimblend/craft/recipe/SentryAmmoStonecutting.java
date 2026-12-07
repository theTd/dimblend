package dimblend.craft.recipe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.StonecutterRecipe;

import dimblend.craft.DimblendCraft;

/**
 * 黄铜板 → 待加工弹壳的石切机镜像（2026-12-05 批次，需求 23；口径 {@code mirror_24_keep_saw}）。
 *
 * <p>现场那批「黄铜板 → 待加工弹壳」不是任何数据包里的静态配方：sentrymechanicalarm 1.3.6 的
 * {@code recipe.DynamicRecipeManager#injectCuttingRecipes}（反编译
 * {@code build/tmp-research/g1/cfr-sentry/euphy/upo/sentrymechanicalarm/recipe/DynamicRecipeManager.java:98-120}）
 * 在 {@code ServerAboutToStartEvent} 里按 TACZ 的 {@code getAllCommonAmmoIndex()} 逐条注入
 * {@code sentrymechanicalarm:ammo_cutting/<弹药 path>}（{@code create:cutting}，铜板 → 1 个
 * {@code sentrymechanicalarm:unfinished_ammo}，{@code duration(50)}），随后由
 * {@link RecipeEditRules#lateEdits()} 把材料改写成 {@code create:brass_sheet}。</p>
 *
 * <p>本类在那批配方就绪之后再追加一份<b>等价</b>的 {@code minecraft:stonecutting}：材料直接复用
 * 该 cutting 配方的第一个 {@link Ingredient}（此时已是黄铜板），产物直接复用
 * {@code getResultItem(...).copy()}——<b>绝不重建裸 ItemStack</b>：待加工弹壳只有一个物品，
 * 弹药类型写在 {@code minecraft:custom_data} 的 {@code AmmoId} 字符串里
 * （{@code DynamicRecipeManager.java:108-114} 写入 {@code tag.putString("AmmoId", ammoId.toString())}，
 * {@code content/UnfinishedAmmoItem.java:65-71} 用同一键读回），而 sentry 的
 * {@code SequencedAssemblyRecipeMixin} 会按这个组件比对装配原料；丢掉组件就等于换了一种弹药。</p>
 *
 * <p><b>只镜像默认枪包</b>（{@code tacz} 命名空间）：TaCZ 默认包
 * {@code tacz/tacz_default_gun/data/tacz/index/ammo} 恰好 24 个弹药（{@code tacz:9mm}、{@code tacz:556x45} …），
 * 追加的 {@code Create Armorer-v1.2.0.1-for117.zip} 是 {@code create_armorer} 命名空间下的另外 6 个
 * （{@code create_armorer:40mmhe}、{@code create_armorer:gernade} …），现场合计 30 条。用户锁定的口径是
 * 「只镜像默认枪包的 24 种」，所以这里按 {@code AmmoId} 的命名空间过滤，而不是按条数写死；
 * 枪包增减自动跟随。配方 ID 里的路径段帮不上忙——上游用
 * {@code ammoId.getPath().replace("/", "_")} 拼 ID（{@code DynamicRecipeManager.java:106-107}），
 * 命名空间不进入 ID，{@code ammo_cutting/40mmhe} 与 {@code ammo_cutting/9mm} 从 ID 上看没有区别。</p>
 *
 * <p><b>保留全部 {@code sentrymechanicalarm:ammo_cutting/*} 不动</b>：动力锯侧的过滤槽
 * （sentry 的 {@code SawBlockEntityMixin}）只认 {@code ammo_cutting/*}，删掉原配方会让「按弹药类型
 * 定向切削」失效。整合包 {@code config/create-server.toml} 的 {@code allowStonecuttingOnSaw = true}
 * （Create 6.0.10）会把新增的 stonecutting 一并吃进动力锯列表，因此锯子上会出现 cutting /
 * stonecutting 两份等价条目：耗时同为 50 tick、产物相同，玩家侧不可感知（见
 * {@code SawBlockEntity#getRecipes} 与 {@code #applyRecipe} 的 {@code StonecutterRecipe} 分支）。</p>
 *
 * <p>稳定 ID：{@code dimblend_craft:ammo_stonecutting/<弹药 path>}。已占用则跳过（
 * {@link RecipeManager#replaceRecipes} 用 ImmutableMap，重复键直接抛异常）；重复调用返回 0，
 * 因此初始启动与每次 {@code /reload} 都不会累积条目。</p>
 *
 * <p>专服安全：本类不引用任何客户端类；开关与配方表都只在服务端线程读写。</p>
 */
public final class SentryAmmoStonecutting {

    /** 生成条目的命名空间（本 mod）。 */
    private static final String ID_NAMESPACE = DimblendCraft.MODID;

    /** 生成条目 ID 的路径前缀：{@code ammo_stonecutting/<弹药 path>}。 */
    static final String ID_PATH_PREFIX = "ammo_stonecutting/";

    /** 上游动态配方的命名空间。 */
    static final String SOURCE_NAMESPACE = "sentrymechanicalarm";

    /** 上游 cutting 配方的路径前缀。 */
    static final String SOURCE_PATH_PREFIX = "ammo_cutting/";

    /** 待加工弹壳的弹药类型键（{@code minecraft:custom_data} 里的字符串）。 */
    static final String AMMO_ID_KEY = "AmmoId";

    /** 默认枪包（TaCZ 本体）的命名空间；只有这个命名空间的弹药才镜像。 */
    static final String DEFAULT_GUN_PACK_NAMESPACE = "tacz";

    private SentryAmmoStonecutting() {
    }

    /**
     * 扫描当前配方表、为默认枪包的待加工弹壳追加石切配方，返回本次新增条数（重复调用返回 0）。
     *
     * <p>调用点：{@link LateRecipeEdits#apply} 里 {@code RecipeEditApplicator.apply(...)} 之后——
     * 此时 {@code ammo_cutting/*} 已被 restore、材料已改成 {@code create:brass_sheet}，而初始启动
     * （{@code ServerStartedEvent}）与 {@code /reload}（{@code OnDatapackSyncEvent}，player == null）
     * 都早于原版发包，新增条目能进 {@code ClientboundUpdateRecipesPacket}。</p>
     */
    public static int apply(RecipeManager recipes, HolderLookup.Provider registries) {
        List<RecipeHolder<?>> existing = List.copyOf(recipes.getRecipes());
        List<Source> sources = new ArrayList<>();
        Map<ResourceLocation, Recipe<?>> cuttingRecipes = new LinkedHashMap<>();
        int ammoCutting = 0;
        int unreadableAmmo = 0;
        for (RecipeHolder<?> holder : existing) {
            if (!isAmmoCuttingRecipe(holder.id())) {
                continue;
            }
            ammoCutting++;
            String ammoId = ammoIdOf(resultOf(holder, registries));
            if (ammoId == null) {
                unreadableAmmo++;
                continue;
            }
            cuttingRecipes.put(holder.id(), holder.value());
            sources.add(new Source(holder.id(), ammoId));
        }

        Set<ResourceLocation> occupied = new LinkedHashSet<>(existing.size());
        for (RecipeHolder<?> holder : existing) {
            occupied.add(holder.id());
        }
        Plan plan = plan(sources, occupied);

        List<RecipeHolder<?>> additions = new ArrayList<>(plan.pending().size());
        for (Source source : plan.pending()) {
            Recipe<?> recipe = cuttingRecipes.get(source.cuttingId());
            if (recipe == null) {
                continue;
            }
            RecipeHolder<StonecutterRecipe> mirror = mirror(source.cuttingId(), recipe, registries);
            if (mirror != null) {
                additions.add(mirror);
            }
        }
        if (!additions.isEmpty()) {
            List<RecipeHolder<?>> merged = new ArrayList<>(existing.size() + additions.size());
            merged.addAll(existing);
            merged.addAll(additions);
            recipes.replaceRecipes(merged);
        }
        logSummary(ammoCutting, plan, additions.size(), unreadableAmmo);
        return additions.size();
    }

    /**
     * 纯函数：按 {@code AmmoId} 命名空间与「生成 ID 是否已占用」把来源分成三堆。
     *
     * <p>只留 {@code tacz} 命名空间的弹药（默认枪包 24 种）；非默认枪包（{@code create_armorer}
     * 等）一律进 {@code foreign} 跳过。生成 ID 已存在的进 {@code occupied} 跳过——这就是幂等：
     * 第二次调用时上一轮的 24 条都已在表里，{@code pending} 为空。</p>
     */
    static Plan plan(List<Source> sources, Set<ResourceLocation> occupied) {
        List<Source> pending = new ArrayList<>(sources.size());
        List<Source> foreign = new ArrayList<>(0);
        List<Source> taken = new ArrayList<>(0);
        for (Source source : sources) {
            if (!isDefaultGunPackAmmo(source.ammoId())) {
                foreign.add(source);
                continue;
            }
            if (occupied.contains(stonecuttingId(source.cuttingId()))) {
                taken.add(source);
                continue;
            }
            pending.add(source);
        }
        return new Plan(List.copyOf(pending), List.copyOf(foreign), List.copyOf(taken));
    }

    /**
     * 把一条 cutting 配方镜像成切石配方：材料与产物都从原配方取，产物必须 {@code copy()}。
     *
     * <p>材料为空或产物为空时返回 null（上游结构变化，跳过该条）。{@link Ingredient} 直接复用，
     * <b>不调用</b> {@code getItems()} / {@code test()}：这两条会在重载阶段提前解析物品标签并把
     * 「Empty Tag」占位永久缓存（同 {@link StonecutterInterchange} 的口径）。</p>
     */
    static RecipeHolder<StonecutterRecipe> mirror(ResourceLocation cuttingId, Recipe<?> recipe,
            HolderLookup.Provider registries) {
        List<Ingredient> ingredients = recipe.getIngredients();
        if (ingredients.isEmpty()) {
            DimblendCraft.LOGGER.warn("[配方] 弹药石切机镜像：{} 没有物品材料，跳过该条", cuttingId);
            return null;
        }
        ItemStack result = recipe.getResultItem(registries).copy();
        if (result.isEmpty()) {
            DimblendCraft.LOGGER.warn("[配方] 弹药石切机镜像：{} 产物为空，跳过该条", cuttingId);
            return null;
        }
        return new RecipeHolder<>(stonecuttingId(cuttingId),
                new StonecutterRecipe("", ingredients.get(0), result));
    }

    /** 上游 {@code sentrymechanicalarm:ammo_cutting/*}：命名空间 + 路径前缀双判定。 */
    static boolean isAmmoCuttingRecipe(ResourceLocation recipeId) {
        return SOURCE_NAMESPACE.equals(recipeId.getNamespace())
                && recipeId.getPath().startsWith(SOURCE_PATH_PREFIX);
    }

    /** 稳定 ID：{@code dimblend_craft:ammo_stonecutting/<弹药 path>}（path 取自 cutting ID 的后缀）。 */
    static ResourceLocation stonecuttingId(ResourceLocation cuttingId) {
        String path = cuttingId.getPath();
        String suffix = path.startsWith(SOURCE_PATH_PREFIX) ? path.substring(SOURCE_PATH_PREFIX.length()) : path;
        return ResourceLocation.fromNamespaceAndPath(ID_NAMESPACE, ID_PATH_PREFIX + suffix);
    }

    /**
     * 纯判断：{@code AmmoId} 是否属于默认枪包（{@code tacz} 命名空间）。
     *
     * <p>只比较命名空间段，不解析成 {@link ResourceLocation}：上游写的是
     * {@code ammoId.toString()}，但坏数据（缺命名空间、大小写非法）不应抛异常中断整轮。
     * {@code null}（组件缺失/不可读）恒为 false。</p>
     */
    static boolean isDefaultGunPackAmmo(String ammoId) {
        if (ammoId == null) {
            return false;
        }
        int separator = ammoId.indexOf(':');
        if (separator <= 0 || separator == ammoId.length() - 1) {
            return false;
        }
        return DEFAULT_GUN_PACK_NAMESPACE.equals(ammoId.substring(0, separator));
    }

    /** 从产物栈读 {@code AmmoId}：组件缺失或不是字符串时返回 null。 */
    static String ammoIdOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data == null ? null : ammoIdOf(data.copyTag());
    }

    /** 纯读取：{@code custom_data} 里的 {@code AmmoId} 字符串；缺失/类型不符返回 null。 */
    static String ammoIdOf(CompoundTag tag) {
        if (tag == null || !tag.contains(AMMO_ID_KEY, Tag.TAG_STRING)) {
            return null;
        }
        String ammoId = tag.getString(AMMO_ID_KEY);
        return ammoId.isEmpty() ? null : ammoId;
    }

    /** 产物解析失败（下游 getResultItem 抛异常）时返回 null，只跳过该条。 */
    private static ItemStack resultOf(RecipeHolder<?> holder, HolderLookup.Provider registries) {
        try {
            return holder.value().getResultItem(registries);
        } catch (RuntimeException e) {
            DimblendCraft.LOGGER.warn("[配方] 弹药石切机镜像：解析 {} 的产物失败，跳过该条", holder.id(), e);
            return null;
        }
    }

    /** 每轮汇总一行：来源条数 / 默认枪包条数 / 生成条数 / 已占用跳过 / 非默认枪包跳过。 */
    private static void logSummary(int ammoCutting, Plan plan, int added, int unreadableAmmo) {
        if (ammoCutting == 0) {
            DimblendCraft.LOGGER.info("[配方] 弹药石切机镜像：未发现 sentrymechanicalarm:ammo_cutting 配方"
                    + "（sentry 未安装或动态配方被关闭），跳过");
            return;
        }
        if (unreadableAmmo > 0) {
            DimblendCraft.LOGGER.warn("[配方] 弹药石切机镜像：{} 条 ammo_cutting 配方读不到 AmmoId 组件，已跳过",
                    unreadableAmmo);
        }
        int defaultAmmo = plan.pending().size() + plan.taken().size();
        DimblendCraft.LOGGER.info("[配方] 弹药石切机镜像：ammo_cutting {} 条，默认枪包（{}）{} 条，"
                + "生成 {} 条、已占用跳过 {} 条、非默认枪包跳过 {} 条",
                ammoCutting, DEFAULT_GUN_PACK_NAMESPACE, defaultAmmo, added, plan.taken().size(),
                plan.foreign().size());
    }

    /** 一条 ammo_cutting 来源的只读快照：cutting 配方 ID 与它产物上的 {@code AmmoId}。 */
    record Source(ResourceLocation cuttingId, String ammoId) {

        Source {
            Objects.requireNonNull(cuttingId, "cuttingId");
        }
    }

    /** 纯函数的分堆结果：待生成 / 非默认枪包跳过 / 生成 ID 已占用跳过。 */
    record Plan(List<Source> pending, List<Source> foreign, List<Source> taken) {
    }
}
