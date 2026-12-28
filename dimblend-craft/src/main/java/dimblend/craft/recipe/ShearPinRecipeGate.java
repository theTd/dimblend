package dimblend.craft.recipe;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.fml.ModList;

import dimblend.craft.DimblendCraft;

/**
 * 剪切销 / 离合器 / 动力桥接器的配方门控（2026-12-05 批次，需求 28；口径 {@code apply_on_reload_only}；
 * 2026-12-28 批次 1228 扩至五项，新增离心离合器 / 飞轮离合器）。
 *
 * <p>用户锁定的语义：<b>只在服务器启动与 {@code /reload} 时按 {@code /dbx tune} 的开关值裁剪配方表，
 * 不做运行时热改表、不发包、不清缓存</b>。所以本类不持有任何 stash：原版每次资源重载都会新建一个
 * {@link RecipeManager}，{@code /reload} 也会，开关开启时什么都不用做（五条配方本来就在新表里）；
 * 开关关闭时才做一次定向删除。</p>
 *
 * <p>目标只有五条（前三条见 {@code build/tmp-research/reports/PART3_RESEARCH_G1.md} 28.1
 * 与 {@code BATCH1207_RESEARCH_G3.md} 14；后两条为 create_connected 1.2.2 的离心 / 飞轮离合器，
 * 2026-12-28 批次 1228 并入）：</p>
 * <ol>
 *   <li>{@code create:cutting/shaft} —— 文件在 create_connected 的
 *       {@code data/create/recipe/cutting/shaft.json}，namespace 是 {@code create} 而不是
 *       {@code create_connected}（Create 自己的 {@code create:cutting/andesite_alloy} 才是「安山合金 → 6 轴」，
 *       今天不撞 ID，但为了防未来撞车，删除前<b>同时校验</b>配方类型为 {@code create:cutting}、产物为
 *       {@code create_connected:shear_pin}）；</li>
 *   <li>{@code create_connected:crafting/kinetics/overstress_clutch} —— 上游 create_connected 1.2.2 的
 *       原版无序合成（安山机壳 + 传动杆 + 铁板 + 电子管 =&gt; 1）。2026-12-20 批次 1220（R1-E-1）
 *       恢复原配方后，{@link RecipeEditRules#edits()} 不再无条件删除它，改由本门控与另外各项共用
 *       {@code shearPinRecipes} 开关：删除前校验产物为 {@code create_connected:overstress_clutch}。
 *       上游配方外层有 {@code create_connected:feature_enabled} 条件，若其配置把
 *       {@code overstress_clutch} 关掉则配方本就不存在，门控静默跳过（{@code present = 0}）。</li>
 *   <li>{@code create_connected:crafting/kinetics/kinetic_bridge} —— 2026-12-07（需求 14）从
 *       {@link RecipeEditRules#edits()} 的「无条件按产物删除」迁入本门控，与其余各项共用
 *       {@code shearPinRecipes} 开关；删除前校验产物为 {@code create_connected:kinetic_bridge}。
 *       上游配方外层有 {@code create_connected:feature_enabled} 条件，若其配置把
 *       {@code kinetic_bridge} 关掉则配方本就不存在，门控静默跳过（{@code present = 0}）。</li>
 *   <li>{@code create_connected:crafting/kinetics/centrifugal_clutch} —— 2026-12-28 批次 1228 新增：
 *       离心离合器上游无序合成（安山机壳 + 传动杆 + 铁板 + 速度表 =&gt; 1）。删除前校验产物为
 *       {@code create_connected:centrifugal_clutch}（类型不校验）。上游外层有
 *       {@code create_connected:feature_enabled} 条件（tag {@code create_connected:centrifugal_clutch}），
 *       配置关闭时配方本就不存在，门控静默跳过（{@code present = 0}）。</li>
 *   <li>{@code create_connected:crafting/kinetics/freewheel_clutch} —— 2026-12-28 批次 1228 新增：
 *       飞轮离合器上游无序合成（安山机壳 + 传动杆 + 铁板 + 齿轮 =&gt; 1）。删除前校验产物为
 *       {@code create_connected:freewheel_clutch}（类型不校验）。上游条件 tag
 *       {@code create_connected:freewheel_clutch} 关闭时同样静默跳过。</li>
 * </ol>
 *
 * <p>开关读取：本模块对 {@code dimblend-experience} 没有编译依赖（{@code build.gradle} 只有 kaleidoscope
 * 与测试依赖），只能反射调用 {@code dimblend.experience.tuning.TuningSettings#isShearPinRecipesEnabled()}
 * （{@code public static boolean}，由 experience 侧提供）；mod 未加载、方法缺失或调用抛异常一律按
 * <b>false</b>（默认不可获得），失败只提示一次。{@code ModList} 判断在前，开发实例里
 * 没装 experience 属正常配置，不刷告警。</p>
 *
 * <p>专服安全：零客户端类引用；配方表只在服务端线程读写。</p>
 */
public final class ShearPinRecipeGate {

    /** 门控日志的统一前缀标签（剪切销 + 三款离合器 + 动力桥接器）。 */
    private static final String GATE_LABEL = "剪切销/离合器/动力桥接器门控";

    /** 本需求的五个目标配方与五个产物（校验用；顺序只影响日志）。 */
    static final ResourceLocation SHEAR_PIN_CUTTING_ID = ResourceLocation.parse("create:cutting/shaft");
    static final ResourceLocation OVERSTRESS_CLUTCH_ID =
            ResourceLocation.parse("create_connected:crafting/kinetics/overstress_clutch");
    static final ResourceLocation KINETIC_BRIDGE_ID =
            ResourceLocation.parse("create_connected:crafting/kinetics/kinetic_bridge");
    static final ResourceLocation CENTRIFUGAL_CLUTCH_ID =
            ResourceLocation.parse("create_connected:crafting/kinetics/centrifugal_clutch");
    static final ResourceLocation FREEWHEEL_CLUTCH_ID =
            ResourceLocation.parse("create_connected:crafting/kinetics/freewheel_clutch");
    static final ResourceLocation SHEAR_PIN_ITEM_ID = ResourceLocation.parse("create_connected:shear_pin");
    static final ResourceLocation OVERSTRESS_CLUTCH_ITEM_ID =
            ResourceLocation.parse("create_connected:overstress_clutch");
    static final ResourceLocation KINETIC_BRIDGE_ITEM_ID =
            ResourceLocation.parse("create_connected:kinetic_bridge");
    static final ResourceLocation CENTRIFUGAL_CLUTCH_ITEM_ID =
            ResourceLocation.parse("create_connected:centrifugal_clutch");
    static final ResourceLocation FREEWHEEL_CLUTCH_ITEM_ID =
            ResourceLocation.parse("create_connected:freewheel_clutch");
    static final ResourceLocation CUTTING_RECIPE_TYPE_ID = ResourceLocation.parse("create:cutting");

    /** experience 侧提供开关的类 / 方法（签名见需求 28 与 {@code TuningSettings}）。 */
    static final String EXPERIENCE_MOD_ID = "dimblend_experience";
    static final String TUNING_SETTINGS_CLASS = "dimblend.experience.tuning.TuningSettings";
    static final String SHEAR_PIN_METHOD = "isShearPinRecipesEnabled";

    /** 五个目标：{@code recipeTypeId} 为 null 表示不看配方类型（只校验 ID + 产物）。 */
    static final List<Target> TARGETS = List.of(
            new Target(SHEAR_PIN_CUTTING_ID, SHEAR_PIN_ITEM_ID, CUTTING_RECIPE_TYPE_ID),
            new Target(OVERSTRESS_CLUTCH_ID, OVERSTRESS_CLUTCH_ITEM_ID, null),
            new Target(KINETIC_BRIDGE_ID, KINETIC_BRIDGE_ITEM_ID, null),
            new Target(CENTRIFUGAL_CLUTCH_ID, CENTRIFUGAL_CLUTCH_ITEM_ID, null),
            new Target(FREEWHEEL_CLUTCH_ID, FREEWHEEL_CLUTCH_ITEM_ID, null));

    private ShearPinRecipeGate() {
    }

    /**
     * 按开关裁剪配方表，返回本次删除条数；开关开启或五条目标本就不存在时返回 0（静默）。
     *
     * <p>调用点：{@link LateRecipeEdits#apply} 末尾，在 {@link SentryAmmoStonecutting#apply} 之后。</p>
     */
    public static int apply(RecipeManager recipes, HolderLookup.Provider registries) {
        boolean enabled = enabled();
        List<RecipeHolder<?>> existing = List.copyOf(recipes.getRecipes());
        List<RecipeHolder<?>> kept = new ArrayList<>(existing.size());
        List<ResourceLocation> removed = new ArrayList<>(TARGETS.size());
        int present = 0;
        for (RecipeHolder<?> holder : existing) {
            Target target = targetOf(holder.id());
            if (target == null) {
                kept.add(holder);
                continue;
            }
            present++;
            ResourceLocation resultId = resultIdOf(holder.value(), registries);
            ResourceLocation typeId = BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType());
            if (!matches(target, resultId, typeId)) {
                // 防误删护栏真的拦下了一条配方：ID 撞上了，但产物/类型不是我们要的那条。
                DimblendCraft.LOGGER.warn("[配方] {}：{} 的产物/类型与预期不符"
                        + "（产物 {}、类型 {}），保留该条", GATE_LABEL, holder.id(), resultId, typeId);
                kept.add(holder);
                continue;
            }
            if (!shouldRemove(holder.id(), resultId, typeId, enabled)) {
                kept.add(holder);
                continue;
            }
            DimblendCraft.LOGGER.info("[配方] {}：开关关闭，移除 {}", GATE_LABEL, holder.id());
            removed.add(holder.id());
        }
        if (removed.isEmpty()) {
            if (enabled && present > 0) {
                DimblendCraft.LOGGER.info("[配方] {}：开关开启，{} 条目标配方保持保留", GATE_LABEL, present);
            }
            return 0;
        }
        recipes.replaceRecipes(kept);
        DimblendCraft.LOGGER.info("[配方] {}：开关关闭，本轮移除 {} 条", GATE_LABEL, removed.size());
        return removed.size();
    }

    /**
     * 纯判断：这条配方是否应当被移除。
     *
     * <p>顺序上是「开关为 true → 一律保留」；否则看 ID 是否属于五个目标，再逐项校验产物（和类型）。
     * 校验项任何一项对不上都保留——宁可少删，也不能误删未来撞 ID 的 Create 原版配方
     * （{@code create:cutting/shaft} 是 create 命名空间，最容易被别的数据包重注册）。</p>
     */
    static boolean shouldRemove(ResourceLocation recipeId, ResourceLocation resultId,
            ResourceLocation recipeTypeId, boolean enabled) {
        if (enabled) {
            return false;
        }
        Target target = targetOf(recipeId);
        return target != null && matches(target, resultId, recipeTypeId);
    }

    /** 目标命中判定：产物必须一致；类型只在目标声明了类型时才校验。 */
    private static boolean matches(Target target, ResourceLocation resultId, ResourceLocation recipeTypeId) {
        if (resultId == null || !target.resultId().equals(resultId)) {
            return false;
        }
        return target.recipeTypeId() == null || target.recipeTypeId().equals(recipeTypeId);
    }

    private static Target targetOf(ResourceLocation recipeId) {
        for (Target target : TARGETS) {
            if (target.recipeId().equals(recipeId)) {
                return target;
            }
        }
        return null;
    }

    /** 产物解析失败（下游 getResultItem 抛异常）时返回 null，该条按「校验不过」保留。 */
    private static ResourceLocation resultIdOf(Recipe<?> recipe, HolderLookup.Provider registries) {
        try {
            ItemStack result = recipe.getResultItem(registries);
            return result == null || result.isEmpty() ? null : BuiltInRegistries.ITEM.getKey(result.getItem());
        } catch (RuntimeException e) {
            DimblendCraft.LOGGER.warn("[配方] {}：解析配方产物失败，按护栏保留", GATE_LABEL, e);
            return null;
        }
    }

    /**
     * 读开关：experience 未加载 → false（正常配置，不告警）；加载了但读不出来 → false + 只提示一次。
     */
    static boolean enabled() {
        ModList mods = ModList.get();
        if (mods == null || !mods.isLoaded(EXPERIENCE_MOD_ID)) {
            return false;
        }
        Method method = Bridge.METHOD;
        if (method == null) {
            return false;
        }
        try {
            return (Boolean) method.invoke(null);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            Bridge.warnOnce(e);
            return false;
        }
    }

    /** 一条门控目标：配方 ID、预期产物、可选的配方类型（null = 不校验类型）。 */
    record Target(ResourceLocation recipeId, ResourceLocation resultId, ResourceLocation recipeTypeId) {
    }

    /** 反射解析只做一次；解析不到就永久按 false，避免每轮 reload 重复刷告警。 */
    private static final class Bridge {

        private static final Method METHOD = resolve();
        private static boolean warned;

        private static Method resolve() {
            try {
                Class<?> settings = Class.forName(TUNING_SETTINGS_CLASS);
                Method method = settings.getMethod(SHEAR_PIN_METHOD);
                if (!Modifier.isStatic(method.getModifiers()) || method.getReturnType() != boolean.class) {
                    throw new NoSuchMethodException(method.toString());
                }
                return method;
            } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
                warnOnce(e);
                return null;
            }
        }

        private static void warnOnce(Throwable error) {
            if (warned) {
                return;
            }
            warned = true;
            DimblendCraft.LOGGER.warn("[配方] 剪切销/离合器开关读取失败（{}#{}），按默认 false 处理（五条配方不可获得）；"
                    + "本条只提示一次", TUNING_SETTINGS_CLASS, SHEAR_PIN_METHOD, error);
        }
    }
}
