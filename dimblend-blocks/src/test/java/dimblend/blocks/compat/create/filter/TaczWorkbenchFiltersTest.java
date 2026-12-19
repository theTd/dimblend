package dimblend.blocks.compat.create.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CookingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.Level;
import net.neoforged.fml.loading.LoadingModList;

/**
 * 配件工作台（{@code tacz:workbench_c}）配方采集规则自检（2026-12-20 批次 1220 / R2-E）。
 *
 * <p>根因：旧实现反射 TaCZ 的 {@code TimelessAPI.getAllRecipes()}，但 1.1.8-hotfix-r1 里它是恒返回
 * {@code Map.of()} 的空桩 → 采集永远 0 条 → 玩家右键只看到「这个站点没有可采集的配方」。
 * 修复后改为遍历服务端 {@code RecipeManager#getRecipes()}，按 {@code tacz:gun_smith_table_crafting}
 * 筛配方，再按页签与 {@code RecipeFilter} 过滤。本类覆盖：</p>
 * <ul>
 *   <li>源码契约：不再出现 {@code getAllRecipes} 反射调用，改为 {@code getRecipes()} + 配方类型常量；</li>
 *   <li>常量：目标配方类型/序列化器 id 就是 {@code tacz:gun_smith_table_crafting}；</li>
 *   <li>纯函数：{@link TaczWorkbenchFilters#tabAllows} 与 {@link TaczWorkbenchFilters#passesFilter}；</li>
 *   <li>整段收集：{@link TaczWorkbenchFilters#collectRecipes} 用伪配方表（真实注册的
 *       {@code minecraft:smelting} 类型 + 同形状伪配方）验证类型筛选、{@code filter.contains}、
 *       页签过滤与 {@code getInputs()/getIngredient()} 收集，含空 Ingredient 丢弃；</li>
 *   <li>无世界路径：TaCZ 不在场时 {@code capture(blockId)} 返回 {@code null}、不抛异常。
 *       真实 TaCZ 索引里的 {@code tacz.block.attachment_workbench.name} 与枪械台 TOO_MANY
 *       需要 TaCZ 运行期，只能实机验证（见类注释末尾）。</li>
 * </ul>
 *
 * <p>实机验证清单：进档后拿配方过滤器右键配件台 {@code tacz:workbench_c} 应绑定成功并列出
 * 瞄准镜/枪口/枪托/握把/弹匣/激光的配件材料；右键枪械台 {@code tacz:gun_smith_table} 仍提示
 * 「内容过多，无法采集」；右键非 TaCZ 站点行为不变。</p>
 */
class TaczWorkbenchFiltersTest {

    private static final Path SOURCE = Path.of(
            "src/main/java/dimblend/blocks/compat/create/filter/TaczWorkbenchFilters.java");

    @BeforeAll
    static void bootstrapRegistries() {
        if (LoadingModList.get() == null) {
            LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        }
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static ResourceLocation id(String value) {
        return ResourceLocation.parse(value);
    }

    /** 源码契约：不再反射 TaCZ 的空桩方法，改为读服务端 RecipeManager 并按 TaCZ 配方类型筛选。 */
    @Test
    void collectNoLongerCallsTimelessApiGetAllRecipes() throws IOException {
        String source = Files.readString(SOURCE, StandardCharsets.UTF_8);
        assertFalse(source.contains("getAllRecipes"),
                "TaczWorkbenchFilters 不得再引用 getAllRecipes（TaCZ 1.1.8 恒返回 Map.of() 的空桩）");
        assertTrue(source.contains("getRecipeManager().getRecipes()"),
                "配方来源必须是 ServerLevel#getRecipeManager().getRecipes()");
        assertTrue(source.contains("tacz:gun_smith_table_crafting"),
                "必须按 TaCZ 配方类型/序列化器 id tacz:gun_smith_table_crafting 筛选");
        assertTrue(source.contains("RecipeFilterWorkstations.matchesRecipe"),
                "筛选必须复用 RecipeFilterWorkstations.matchesRecipe（类型 + 序列化器双查）");
    }

    /** TaCZ 1.1.8-hotfix-r1 的 GunSmithTableRecipe 的 RecipeType 与 RecipeSerializer 同名注册。 */
    @Test
    void taczRecipeTypeConstantMatchesUpstreamRegistration() {
        assertEquals(id("tacz:gun_smith_table_crafting"), TaczWorkbenchFilters.TACZ_RECIPE_TYPE);
        assertEquals(Set.of(id("tacz:gun_smith_table_crafting")), TaczWorkbenchFilters.TACZ_RECIPE_TYPES);
    }

    /** 页签判定：tabs 空 = 不限；非空时 getTab() 必须非空且在集合里（getTab() 为空/别的页签都跳过）。 */
    @Test
    void tabAllowsTreatsEmptyTabsAsUnrestricted() {
        Set<ResourceLocation> attachments = Set.of(id("tacz:scope"), id("tacz:muzzle"));
        assertTrue(TaczWorkbenchFilters.tabAllows(Set.of(), null), "tabs 为空时不限页签");
        assertTrue(TaczWorkbenchFilters.tabAllows(Set.of(), id("tacz:ammo")));
        assertTrue(TaczWorkbenchFilters.tabAllows(attachments, id("tacz:scope")));
        assertFalse(TaczWorkbenchFilters.tabAllows(attachments, id("tacz:ammo")), "枪械页签不在配件台 tabs 里");
        assertFalse(TaczWorkbenchFilters.tabAllows(attachments, null), "getTab() 为空的配方按 TaCZ 界面同口径跳过");
    }

    /** RecipeFilter 守卫：filter/contains 缺失时放行；有 filter 时按 contains 返回值判。 */
    @Test
    void passesFilterHonoursContainsAndDefendsAgainstNulls() throws Exception {
        ResourceLocation allowed = id("tacz:attachments/scope_1");
        ResourceLocation blocked = id("tacz:test");
        assertTrue(TaczWorkbenchFilters.passesFilter(null, null, blocked), "filter == null 时不过滤");
        Method contains = FakeFilter.class.getMethod("contains", ResourceLocation.class);
        assertTrue(TaczWorkbenchFilters.passesFilter(null, contains, blocked), "filter == null 时不调用 contains");
        assertTrue(TaczWorkbenchFilters.passesFilter(new FakeFilter(blocked), null, blocked), "contains == null 时放行");
        assertTrue(TaczWorkbenchFilters.passesFilter(new FakeFilter(blocked), contains, allowed));
        assertFalse(TaczWorkbenchFilters.passesFilter(new FakeFilter(blocked), contains, blocked));
    }

    /**
     * 整段收集：只收「类型命中 + filter 放行 + 页签命中」的配方，按 {@code getInputs()/getIngredient()}
     * 展开并丢弃空 Ingredient。
     *
     * <p>伪配方用已注册的 {@code minecraft:smelting} 类型/序列化器 + 同名形状的 {@code getTab()} /
     * {@code getInputs()} 方法（反射按方法名查找，与生产读 TaCZ 配方的方式一致），所以不需要 TaCZ 运行期。</p>
     */
    @Test
    void collectRecipesFiltersByTypeFilterAndTabThenCollectsInputs() throws Exception {
        ResourceLocation scopeGood = id("tacz:attachments/scope_good");
        ResourceLocation blacklisted = id("tacz:attachments/scope_blacklisted");
        ResourceLocation wrongTab = id("tacz:attachments/gun_body");
        ResourceLocation noTab = id("tacz:attachments/no_tab");
        ResourceLocation scopeTabs = id("tacz:scope");

        Ingredient iron = Ingredient.of(Items.IRON_INGOT);
        Ingredient gold = Ingredient.of(Items.GOLD_INGOT);
        Ingredient diamond = Ingredient.of(Items.DIAMOND);

        List<RecipeHolder<?>> recipes = List.of(
                new RecipeHolder<>(scopeGood, new FakeGunTableRecipe(scopeTabs,
                        List.of(new FakeInput(iron), new FakeInput(Ingredient.EMPTY), new FakeInput(gold)))),
                new RecipeHolder<>(blacklisted, new FakeGunTableRecipe(scopeTabs,
                        List.of(new FakeInput(diamond)))),
                new RecipeHolder<>(wrongTab, new FakeGunTableRecipe(id("tacz:ammo"),
                        List.of(new FakeInput(diamond)))),
                new RecipeHolder<>(noTab, new FakeGunTableRecipe(null,
                        List.of(new FakeInput(diamond)))));

        Method contains = FakeFilter.class.getMethod("contains", ResourceLocation.class);
        Object filter = new FakeFilter(blacklisted);
        Set<ResourceLocation> tabs = Set.of(scopeTabs, id("tacz:muzzle"));

        List<Ingredient> collected = TaczWorkbenchFilters.collectRecipes(recipes,
                Set.of(id("minecraft:smelting")), filter, contains, tabs);
        assertEquals(2, collected.size(),
                "只应收到 scope_good 的 2 条非空材料（空 Ingredient 丢弃），实际 " + collected.size());
        assertTrue(collected.get(0).test(new ItemStack(Items.IRON_INGOT)), "第一条应为铁锭");
        assertTrue(collected.get(1).test(new ItemStack(Items.GOLD_INGOT)), "第二条应为金锭");
        for (Ingredient ingredient : collected) {
            assertFalse(ingredient.test(new ItemStack(Items.DIAMOND)), "被过滤配方的钻石不得混进结果");
        }

        // 同一批配方换成真实的 TaCZ 目标类型集合：smelting 类型一条都不命中 → 空表。
        assertTrue(TaczWorkbenchFilters.collectRecipes(recipes, TaczWorkbenchFilters.TACZ_RECIPE_TYPES,
                        filter, contains, tabs).isEmpty(),
                "目标类型为 tacz:gun_smith_table_crafting 时不得把原版 smelting 类型伪配方收进来");

        // tabs 为空集 = 不限页签：wrongTab 与 noTab 这两条（页签不在集合 / getTab() 为空）会进来，
// 但 filter 仍然生效 → 黑名单那条依旧被拦下：scope_good(2) + wrongTab(1) + noTab(1) = 4。
        List<Ingredient> unrestricted = TaczWorkbenchFilters.collectRecipes(recipes,
                Set.of(id("minecraft:smelting")), filter, contains, Set.of());
        assertEquals(4, unrestricted.size(),
                "不限页签时页签过滤放开，但 RecipeFilter 黑名单仍生效（2 + 1 + 1 = 4）");

        // filter == null：blacklisted 也放行 → 多出它的钻石。
        List<Ingredient> unfiltered = TaczWorkbenchFilters.collectRecipes(recipes,
                Set.of(id("minecraft:smelting")), null, null, Set.of(scopeTabs));
        assertEquals(3, unfiltered.size(), "filter 为 null 时 scope_good + scope_blacklisted 的材料都收（tab 仍过滤）");
    }

    /**
     * 真实注册的原版熔炉配方（类型与序列化器都是 {@code minecraft:smelting}）不在 TaCZ 目标集合里：
     * {@code collectRecipes} 走真实 {@code BuiltInRegistries} 查表后必须一条都不收。
     */
    @Test
    void vanillaSmeltingRecipeIsNotCollectedUnderTheTaczTypeSet() throws Exception {
        SmeltingRecipe smelting = new SmeltingRecipe("", CookingBookCategory.MISC,
                Ingredient.of(Items.RAW_IRON), new ItemStack(Items.IRON_INGOT), 0.7F, 200);
        List<RecipeHolder<?>> recipes = List.of(
                new RecipeHolder<>(id("minecraft:iron_ingot_from_smelting_raw_iron"), smelting));
        assertTrue(TaczWorkbenchFilters.collectRecipes(recipes, TaczWorkbenchFilters.TACZ_RECIPE_TYPES,
                        null, null, Set.of()).isEmpty(),
                "真实原版熔炉配方不属于 tacz:gun_smith_table_crafting，不得被收进配件台素材");
    }

    /** TaCZ 不在场（纯 JUnit 环境）：无世界路径优雅返回 null / 空标题键，不抛异常。 */
    @Test
    void noWorldPathDegradesGracefullyWithoutTacz() {
        assertTrue(TaczWorkbenchFilters.capture(id("tacz:workbench_c")) == null,
                "TaCZ 不在场时 capture(blockId) 必须返回 null（按不认识这个站点处理）");
        assertEquals("", TaczWorkbenchFilters.titleKey(id("tacz:workbench_c")),
                "TaCZ 不在场时标题键为空串，调用方回退到方块自己的名字");
        assertEquals("", RecipeFilterWorkstations.titleKey(id("tacz:workbench_c")));
    }

    /** 假 RecipeFilter：除黑名单 id 外一律放行（对齐 tacz:default 的 ^.*$ 白名单 + tacz:test 黑名单）。 */
    public static final class FakeFilter {
        private final ResourceLocation blocked;

        public FakeFilter(ResourceLocation blocked) {
            this.blocked = blocked;
        }

        public boolean contains(ResourceLocation recipeId) {
            return !this.blocked.equals(recipeId);
        }
    }

    /** 伪 GunSmithTableIngredient 形状：public {@code getIngredient()} 供反射调用。 */
    public static final class FakeInput {
        private final Ingredient ingredient;

        public FakeInput(Ingredient ingredient) {
            this.ingredient = ingredient;
        }

        public Ingredient getIngredient() {
            return this.ingredient;
        }
    }

    /**
     * 伪 GunSmithTableRecipe 形状：实现已注册的原版熔炉配方接口（给 matchesRecipe 查类型/序列化器），
     * 另带 public {@code getTab()} / {@code getInputs()} 供反射调用。
     */
    public static final class FakeGunTableRecipe implements Recipe<RecipeInput> {
        private final ResourceLocation tab;
        private final List<FakeInput> inputs;

        public FakeGunTableRecipe(ResourceLocation tab, List<FakeInput> inputs) {
            this.tab = tab;
            this.inputs = inputs;
        }

        public ResourceLocation getTab() {
            return this.tab;
        }

        public List<FakeInput> getInputs() {
            return this.inputs;
        }

        @Override
        public boolean matches(RecipeInput input, Level level) {
            return false;
        }

        @Override
        public ItemStack assemble(RecipeInput input, HolderLookup.Provider registries) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean canCraftInDimensions(int width, int height) {
            return false;
        }

        @Override
        public ItemStack getResultItem(HolderLookup.Provider registries) {
            return ItemStack.EMPTY;
        }

        @Override
        public NonNullList<Ingredient> getIngredients() {
            return NonNullList.create();
        }

        @Override
        public RecipeSerializer<?> getSerializer() {
            return RecipeSerializer.SMELTING_RECIPE;
        }

        @Override
        public RecipeType<?> getType() {
            return RecipeType.SMELTING;
        }
    }
}